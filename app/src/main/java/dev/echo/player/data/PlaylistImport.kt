package dev.echo.player.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.util.concurrent.atomic.AtomicInteger

/** A link to a playlist or album on another service that Echo can copy. */
sealed interface ImportLink {
    data class Spotify(val kind: Kind, val id: String) : ImportLink {
        enum class Kind(val path: String) { Playlist("playlist"), Album("album") }
    }
    data class YandexUserPlaylist(val owner: String, val kind: String) : ImportLink
    /** The newer share links: music.yandex.ru/playlists/lk.… */
    data class YandexPlaylist(val uuid: String) : ImportLink
    data class YandexAlbum(val id: String) : ImportLink

    companion object {
        private val yandexHost = Regex("^(www\\.|next\\.)?music\\.yandex\\.(ru|com|by|kz|uz|com\\.tr|com\\.am|com\\.ge|az|co\\.il|ee|lt|lv|md|tj|tm|fr)$")
        private val spotifyId = Regex("^[A-Za-z0-9]{10,40}$")

        /**
         * What [text] links to, or null when it is not a playlist or album of Spotify or
         * Yandex Music. Takes links as people copy them: with or without https://, with
         * "?si=…", a language part (/intl-ru/), any of Yandex's country domains.
         */
        fun parse(text: String): ImportLink? {
            val raw = text.trim().split(Regex("\\s+")).firstOrNull { "spotify" in it || "yandex" in it } ?: return null
            Regex("^spotify:(playlist|album):([A-Za-z0-9]+)$").find(raw)?.let { m ->
                return spotify(m.groupValues[1], m.groupValues[2])
            }
            val uri = runCatching { URI(if ("://" in raw) raw else "https://$raw") }.getOrNull() ?: return null
            val host = uri.host?.lowercase() ?: return null
            // The String charset overloads: the Charset ones need Android 13.
            val path = (uri.rawPath ?: "").split('/').filter { it.isNotEmpty() }.map { URLDecoder.decode(it, "UTF-8") }
            return when {
                host == "open.spotify.com" || host == "play.spotify.com" -> {
                    val p = path.dropWhile { it.startsWith("intl-") || it == "embed" }
                    if (p.size >= 2) spotify(p[0], p[1]) else null
                }
                yandexHost.matches(host) -> yandex(path)
                else -> null
            }
        }

        private fun spotify(kind: String, id: String): ImportLink? {
            val k = ImportLink.Spotify.Kind.entries.find { it.path == kind } ?: return null
            return if (spotifyId.matches(id)) Spotify(k, id) else null
        }

        private fun yandex(path: List<String>): ImportLink? = when {
            path.size >= 4 && path[0] == "users" && path[2] == "playlists" && path[3].all(Char::isDigit) ->
                YandexUserPlaylist(path[1], path[3])
            path.size >= 2 && path[0] == "playlists" && Regex("^([a-z]{2}\\.)?[0-9a-fA-F-]{16,}$").matches(path[1]) ->
                YandexPlaylist(path[1])
            path.size >= 2 && path[0] == "album" && path[1].all(Char::isDigit) -> YandexAlbum(path[1])
            else -> null
        }
    }
}

/** A playlist as the other service gave it. [total] is how many it has: more than [tracks] when it gave only part. */
data class SourcePlaylist(val name: String, val tracks: List<SourceTrack>, val total: Int)

class ImportException(val reason: Reason, cause: Throwable? = null) : Exception(reason.name, cause) {
    enum class Reason {
        /** Deleted, private or never existed. */
        NotFound,
        /** No answer, or one we can't read. */
        Unavailable,
        /** It is there, but has no songs. */
        Empty,
    }
}

/** Reads Spotify's embed page and Yandex Music's public API: both answer without signing in. */
object ImportSources {
    /** Spotify's embed shows no more than this many tracks of a playlist. */
    const val SPOTIFY_EMBED_LIMIT = 100
    /** Podcast episodes are left out of an embed's hundred: a little under it may be a cut list too. */
    private const val NEARLY_FULL = 50
    private const val YANDEX_API = "https://api.music.yandex.net"
    private const val USER_AGENT = "Echo/1.0 (+https://github.com/TomiRoba/echo-player)"

    /** Blocks on the network: call off the main thread. */
    fun load(link: ImportLink, client: OkHttpClient): SourcePlaylist = when (link) {
        is ImportLink.Spotify -> {
            val embed = get(client, "https://open.spotify.com/embed/${link.kind.path}/${link.id}")
            val list = parseSpotifyEmbed(embed)
            if (link.kind == ImportLink.Spotify.Kind.Playlist && list.tracks.size >= NEARLY_FULL) {
                runCatching { wholeSpotifyList(client, link.id, embed) }.getOrNull()
                    ?.takeIf { it.size >= list.tracks.size }?.let { return list.copy(tracks = it, total = it.size) }
            }
            // Not given: the embed stops at 100; the full page knows how many there really are.
            val total = if (link.kind == ImportLink.Spotify.Kind.Playlist && list.tracks.size >= SPOTIFY_EMBED_LIMIT) {
                runCatching { parseSpotifySongCount(get(client, "https://open.spotify.com/playlist/${link.id}")) }.getOrNull()
            } else null
            list.copy(total = maxOf(list.total, total ?: 0))
        }
        is ImportLink.YandexUserPlaylist -> yandexPlaylist(client, get(client, "$YANDEX_API/users/${enc(link.owner)}/playlists/${link.kind}"))
        is ImportLink.YandexPlaylist -> yandexPlaylist(client, get(client, "$YANDEX_API/playlist/${enc(link.uuid)}"))
        is ImportLink.YandexAlbum -> parseYandexAlbum(get(client, "$YANDEX_API/albums/${link.id}/with-tracks"))
    }.also { if (it.tracks.isEmpty()) throw ImportException(ImportException.Reason.Empty) }

    /**
     * The whole of a public playlist, however long: Spotify's own list, asked for the way its embed
     * page does, as the guest every visitor of that page is. It names songs by id only; those the
     * embed showed come with their names, the rest are read one by one with [spotifyTrack].
     */
    private fun wholeSpotifyList(client: OkHttpClient, id: String, embed: String): List<SourceTrack> {
        val guest = Regex("\"accessToken\":\"([^\"]+)\"").find(embed)?.groupValues?.get(1) ?: return emptyList()
        val json = send(
            client,
            Request.Builder().url("https://spclient.wg.spotify.com/playlist/v2/playlist/$id?format=json")
                .header("Authorization", "Bearer $guest").header("Accept", "application/json"),
        )
        return parseSpotifyList(json, parseSpotifyIds(embed))
    }

    /** Title, artists and length of one song, from its public page. Blocks on the network. */
    fun spotifyTrack(id: String, client: OkHttpClient): SourceTrack {
        val page = send(client, Request.Builder().url("https://open.spotify.com/embed/track/$id"), refused = ImportException.Reason.Unavailable)
        val t = spotifyEntity(page)
        val artists = t.optJSONArray("artists") ?: JSONArray()
        return SourceTrack(
            title = t.optString("name").trim().ifEmpty { throw ImportException(ImportException.Reason.NotFound) },
            artists = (0 until artists.length()).mapNotNull { artists.optJSONObject(it)?.optString("name")?.trim()?.ifEmpty { null } },
            durationSec = t.optLong("duration") / 1000,
            spotifyId = id,
        )
    }

    private fun yandexPlaylist(client: OkHttpClient, json: String): SourcePlaylist {
        val (list, missing) = parseYandexPlaylist(json)
        if (missing.isEmpty()) return list
        // Long playlists may list some entries by id only: ask for those tracks in batches.
        val more = missing.chunked(100).flatMap { ids ->
            fun ask(): List<Pair<String, SourceTrack>> {
                val body = FormBody.Builder().add("track-ids", ids.joinToString(",")).build()
                return parseYandexTracks(send(client, Request.Builder().url("$YANDEX_API/tracks").post(body)))
            }
            // A hundred songs of a long list shouldn't be lost to one hiccup.
            runCatching { ask() }.recoverCatching { ask() }.getOrDefault(emptyList())
        }
        val byId = more.toMap()
        val (parsedTracks, order) = parseYandexOrder(json)
        val tracks = order.mapNotNull { id -> parsedTracks[id] ?: byId[id] }
        return list.copy(tracks = tracks)
    }

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    private fun get(client: OkHttpClient, url: String): String = send(client, Request.Builder().url(url))

    private fun send(
        client: OkHttpClient,
        request: Request.Builder,
        refused: ImportException.Reason = ImportException.Reason.NotFound,
    ): String {
        val call = client.newCall(request.header("User-Agent", USER_AGENT).build())
        try {
            call.execute().use { response ->
                if (response.code == 404) throw ImportException(ImportException.Reason.NotFound)
                if (response.code == 403) throw ImportException(refused)
                if (!response.isSuccessful) throw ImportException(ImportException.Reason.Unavailable)
                return response.body.string()
            }
        } catch (e: java.io.IOException) {
            throw ImportException(ImportException.Reason.Unavailable, e)
        }
    }

    /** The playlist or album in the `__NEXT_DATA__` of Spotify's embed page. */
    fun parseSpotifyEmbed(html: String): SourcePlaylist {
        val entity = spotifyEntity(html)
        val tracks = spotifyTracks(entity).map { it.second }
        val name = entity.optString("name").ifBlank { entity.optString("title") }.trim()
        return SourcePlaylist(name, tracks, tracks.size)
    }

    private fun parseSpotifyIds(html: String): Map<String, SourceTrack> =
        spotifyTracks(spotifyEntity(html)).filter { it.first.isNotEmpty() }.toMap()

    /** Songs of a whole list as Spotify keeps it: ids, or a file of the owner's with its name in the address. */
    internal fun parseSpotifyList(json: String, known: Map<String, SourceTrack>): List<SourceTrack> {
        val items = JSONObject(json).optJSONObject("contents")?.optJSONArray("items") ?: return emptyList()
        return (0 until items.length()).mapNotNull { i ->
            val uri = items.optJSONObject(i)?.optString("uri").orEmpty()
            val parts = uri.split(':')
            when {
                parts.getOrNull(1) == "track" && parts.size == 3 -> known[uri] ?: SourceTrack("", emptyList(), 0, parts[2])
                // spotify:local:artist:album:title:seconds
                parts.getOrNull(1) == "local" && parts.size == 6 -> {
                    fun text(n: Int) = runCatching { URLDecoder.decode(parts[n], "UTF-8") }.getOrDefault("").trim()
                    text(4).ifEmpty { null }?.let { SourceTrack(it, listOf(text(2)).filter(String::isNotEmpty), parts[5].toLongOrNull() ?: 0) }
                }
                else -> null // podcast episodes
            }
        }
    }

    private fun spotifyEntity(html: String): JSONObject {
        val json = Regex("<script id=\"__NEXT_DATA__\"[^>]*>(.*?)</script>", RegexOption.DOT_MATCHES_ALL).find(html)
            ?.groupValues?.get(1) ?: throw ImportException(ImportException.Reason.Unavailable)
        val props = runCatching { JSONObject(json).getJSONObject("props").getJSONObject("pageProps") }
            .getOrElse { throw ImportException(ImportException.Reason.Unavailable, it) }
        // A missing playlist still gets a page: a "not found" one without the entity.
        return props.optJSONObject("state")?.optJSONObject("data")?.optJSONObject("entity")
            ?: throw ImportException(ImportException.Reason.NotFound)
    }

    /** The songs an embed page shows, each with its address. */
    private fun spotifyTracks(entity: JSONObject): List<Pair<String, SourceTrack>> {
        val list = entity.optJSONArray("trackList") ?: JSONArray()
        return (0 until list.length()).mapNotNull { i ->
            val t = list.optJSONObject(i) ?: return@mapNotNull null
            if (t.optString("entityType", "track") != "track") return@mapNotNull null // podcast episodes
            val title = t.optString("title").trim().ifEmpty { return@mapNotNull null }
            t.optString("uri") to SourceTrack(
                title = title,
                artists = t.optString("subtitle").split(',').map { it.replace('\u00a0', ' ').trim() }.filter { it.isNotEmpty() },
                durationSec = t.optLong("duration") / 1000,
            )
        }
    }

    /** How many songs the full Spotify page says the playlist has (`music:song_count`). */
    fun parseSpotifySongCount(html: String): Int? =
        Regex("<meta\\s+name=\"music:song_count\"\\s+content=\"(\\d+)\"").find(html)?.groupValues?.get(1)?.toIntOrNull()

    /** The playlist, and the ids of entries that came without their track. */
    fun parseYandexPlaylist(json: String): Pair<SourcePlaylist, List<String>> {
        val result = yandexResult(json)
        val (tracks, order) = parseYandexOrder(json)
        val missing = order.filter { it !in tracks }
        val name = result.optString("title").trim()
        val total = maxOf(result.optInt("trackCount", 0), order.size)
        return SourcePlaylist(name, order.mapNotNull { tracks[it] }, total) to missing
    }

    /** Tracks given in full by id, and the playlist's order of ids. */
    private fun parseYandexOrder(json: String): Pair<Map<String, SourceTrack>, List<String>> {
        val entries = yandexResult(json).optJSONArray("tracks") ?: JSONArray()
        val tracks = LinkedHashMap<String, SourceTrack>()
        val order = mutableListOf<String>()
        for (i in 0 until entries.length()) {
            val entry = entries.optJSONObject(i) ?: continue
            val track = entry.optJSONObject("track")
            val id = track?.optString("id")?.ifEmpty { null } ?: entry.opt("id")?.toString() ?: continue
            order += id
            track?.let(::yandexTrack)?.let { tracks[id] = it }
        }
        return tracks to order
    }

    fun parseYandexAlbum(json: String): SourcePlaylist {
        val result = yandexResult(json)
        val volumes = result.optJSONArray("volumes") ?: JSONArray()
        val tracks = (0 until volumes.length()).flatMap { v ->
            val disc = volumes.optJSONArray(v) ?: JSONArray()
            (0 until disc.length()).mapNotNull { disc.optJSONObject(it)?.let(::yandexTrack) }
        }
        return SourcePlaylist(result.optString("title").trim(), tracks, maxOf(result.optInt("trackCount", 0), tracks.size))
    }

    /** The answer of `POST /tracks`: id to track. */
    fun parseYandexTracks(json: String): List<Pair<String, SourceTrack>> {
        val list = runCatching { JSONObject(json).optJSONArray("result") }.getOrNull() ?: return emptyList()
        return (0 until list.length()).mapNotNull { i ->
            val t = list.optJSONObject(i) ?: return@mapNotNull null
            yandexTrack(t)?.let { t.optString("id") to it }
        }
    }

    private fun yandexResult(json: String): JSONObject {
        val root = runCatching { JSONObject(json) }.getOrElse { throw ImportException(ImportException.Reason.Unavailable, it) }
        if (root.has("error")) throw ImportException(ImportException.Reason.NotFound)
        return root.optJSONObject("result") ?: throw ImportException(ImportException.Reason.Unavailable)
    }

    /** "Price Tag" with version "Acoustic Version" becomes "Price Tag (Acoustic Version)". */
    private fun yandexTrack(t: JSONObject): SourceTrack? {
        val title = t.optString("title").trim().ifEmpty { return null }
        // Android reads a JSON null as the word "null".
        val version = if (t.isNull("version")) "" else t.optString("version").trim()
        val artists = t.optJSONArray("artists") ?: JSONArray()
        return SourceTrack(
            title = if (version.isEmpty()) title else "$title ($version)",
            artists = (0 until artists.length()).mapNotNull { artists.optJSONObject(it)?.optString("name")?.trim()?.ifEmpty { null } },
            durationSec = t.optLong("durationMs") / 1000,
        )
    }
}

/**
 * Finds each of [source] on YouTube Music: [search] answers a query, [TrackMatch] picks the
 * right answer. No more than [parallel] searches at once, so YouTube doesn't take us for a
 * robot. The result lines up with [source]: null where nothing fit. [onProgress] hears
 * (done, found) after every track, from any thread. Cancelling stops the searches.
 *
 * A long list takes minutes, and YouTube may ask to slow down or the connection drop on the way: the
 * searches then wait ([pausesMs], one after another) and go on, so the rest of the list isn't lost.
 * Not before anything was answered at all: then there is nothing to wait for. A song whose own search
 * goes wrong counts as not found.
 *
 * [details] fills in a song known by id only ([SourceTrack.bare]). It asks another service than the
 * search, so it runs ahead of it, as patiently and no more than [parallel] at once.
 *
 * Throws the search's error when every search failed, or when the waiting was in vain: that is the
 * connection, not the songs.
 */
suspend fun matchTracks(
    source: List<SourceTrack>,
    search: (String) -> List<Track>,
    parallel: Int = 4,
    pausesMs: List<Long> = listOf(3_000, 10_000, 30_000, 60_000),
    details: (SourceTrack) -> SourceTrack = { it },
    onProgress: (done: Int, found: Int) -> Unit = { _, _ -> },
): List<Track?> = coroutineScope {
    val gate = Semaphore(parallel)
    val done = AtomicInteger()
    val found = AtomicInteger()
    val failed = AtomicInteger()
    val searches = Service(AtomicInteger())
    // The list itself came from there: it does answer.
    val reading = Service(AtomicInteger(1))
    val detailsGate = Semaphore(parallel)
    var firstError: Throwable? = null

    /** What [service] says to [question]; null when it failed. */
    suspend fun <T> ask(service: Service, question: () -> T): T? {
        var pause = 0
        while (true) {
            try {
                return runInterruptible { question() }.also {
                    service.answered.incrementAndGet()
                    service.inVain.set(0)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                synchronized(done) { if (firstError == null) firstError = e }
                // Anything but a lost connection or a limit is about this song alone: no use waiting.
                val passes = generateSequence<Throwable>(e) { it.cause }.take(10)
                    .any { it is java.io.IOException || (it is ImportException && it.reason == ImportException.Reason.Unavailable) || it is org.schabi.newpipe.extractor.exceptions.ReCaptchaException }
                if (service.answered.get() == 0 || !passes) return null
                if (pause == pausesMs.size) {
                    if (service.inVain.incrementAndGet() > 1) throw e
                    return null
                }
            }
            delay(pausesMs[pause++])
        }
    }

    val results = source.map { track ->
        async(Dispatchers.IO) {
            val full = if (!track.bare) track else detailsGate.withPermit {
                this@coroutineScope.ensureActive()
                ask(reading) { details(track) }
            }
            gate.withPermit {
                // Cancelling reaches the searches one by one, and each frees its place for the next: without
                // asking the whole import, a few more would start only to be stopped.
                this@coroutineScope.ensureActive()
                val candidates = if (full == null || full.bare) null else ask(searches) { searchWithRetry(search, TrackMatch.query(full)) }
                if (candidates == null) failed.incrementAndGet()
                val match = if (full == null) null else TrackMatch.best(full, candidates.orEmpty())
                val f = if (match != null) found.incrementAndGet() else found.get()
                onProgress(done.incrementAndGet(), f)
                match
            }
        }
    }.awaitAll()
    if (source.isNotEmpty() && failed.get() == source.size) firstError?.let { throw it }
    results
}

/** How a service has been answering: [inVain] counts the songs that waited through every pause in a row. */
private class Service(val answered: AtomicInteger, val inVain: AtomicInteger = AtomicInteger())

/** One more try after a hiccup; "nothing found" is an answer, and a captcha won't pass on a retry. */
private fun searchWithRetry(search: (String) -> List<Track>, query: String): List<Track> =
    try {
        search(query)
    } catch (e: org.schabi.newpipe.extractor.search.SearchExtractor.NothingFoundException) {
        emptyList()
    } catch (e: InterruptedException) {
        throw e
    } catch (e: org.schabi.newpipe.extractor.exceptions.ReCaptchaException) {
        throw e
    } catch (e: Exception) {
        try {
            search(query)
        } catch (_: org.schabi.newpipe.extractor.search.SearchExtractor.NothingFoundException) {
            emptyList()
        }
    }
