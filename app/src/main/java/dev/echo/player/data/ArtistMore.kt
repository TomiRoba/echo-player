package dev.echo.player.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.schabi.newpipe.extractor.search.SearchExtractor
import java.io.IOException
import java.net.URLEncoder

data class SimilarArtist(val name: String, val picture: String?)

/** The start of the artist's Wikipedia article; [url] is the article itself. */
data class ArtistAbout(val text: String, val url: String)

/** What an artist's page shows below the music; null: not known yet. */
data class ArtistMore(
    val similar: List<SimilarArtist>? = null,
    val clips: List<Track>? = null,
    val about: ArtistAbout? = null,
    /** Wikipedia has answered, if only that it has no such article. */
    val aboutAsked: Boolean = false,
)

/**
 * Similar artists (Deezer's catalog), clips (YouTube) and a few words about the artist (Wikipedia,
 * found by the artist's number in the catalog, so a namesake isn't described instead). Each comes
 * on its own, and one that didn't answer is asked again when the page is next opened.
 */
class ArtistMores(
    private val get: (String) -> String,
    /** Blocks on the network. */
    private val clips: (query: String) -> List<Track>,
) {
    constructor(client: OkHttpClient, clips: (String) -> List<Track>) : this({ url ->
        // Wikipedia turns away programs that don't introduce themselves.
        client.newCall(Request.Builder().url(url).header("User-Agent", "MusicPlayer/1.0").build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            r.body.string()
        }
    }, clips)

    private val _pages = MutableStateFlow<Map<String, ArtistMore>>(emptyMap())
    /** By [key]. */
    val pages: StateFlow<Map<String, ArtistMore>> = _pages.asStateFlow()

    /**
     * [id]: the artist's number in the catalog, null if it doesn't know them. [songs]: titles of
     * their popular songs, to find the clips of someone whose name alone means something else.
     */
    suspend fun load(name: String, id: Long?, language: String, songs: List<String> = emptyList()) = coroutineScope {
        val key = key(name, language)
        val known = _pages.value[key] ?: ArtistMore()
        fun set(change: ArtistMore.() -> ArtistMore) = _pages.update { it + (key to (it[key] ?: ArtistMore()).change()) }
        if (known.clips == null) launch {
            ask {
                val found = pickClips(name, search(name))
                if (found.size >= FEW_CLIPS) found
                else pickClips(name, found + songs.take(SONG_SEARCHES).flatMap { search("$name $it") })
            }?.let { set { copy(clips = it) } }
        }
        if (id != null) {
            if (known.similar == null) launch {
                ask { parseSimilar(get("https://api.deezer.com/artist/$id/related?limit=20")) }?.let { set { copy(similar = it) } }
            }
            if (!known.aboutAsked) launch {
                ask { listOfNotNull(about(name, id, language)) }?.let { set { copy(about = it.firstOrNull(), aboutAsked = true) } }
            }
        }
    }

    private fun search(query: String): List<Track> = try {
        clips(query)
    } catch (_: SearchExtractor.NothingFoundException) {
        emptyList()
    }

    private fun about(name: String, id: Long, language: String): ArtistAbout? {
        val found = JSONObject(get("$WIKIDATA?action=query&format=json&formatversion=2&list=search&srlimit=1&srsearch=${enc("haswbstatement:P2722=$id")}"))
            .optJSONObject("query")?.optJSONArray("search")?.optJSONObject(0)?.optString("title").orEmpty().ifEmpty { return null }
        val languages = listOf(language, "en").distinct()
        val entity = JSONObject(
            get(
                "$WIKIDATA?action=wbgetentities&format=json&formatversion=2&ids=${enc(found)}&props=${enc("labels|aliases|sitelinks")}" +
                    "&languages=${enc((languages + "mul").joinToString("|"))}&sitefilter=${enc(languages.joinToString("|") { "${it}wiki" })}",
            ),
        ).optJSONObject("entities")?.optJSONObject(found) ?: return null
        if (names(entity).none { TrackMatch.similarity(TrackMatch.normalize(name), TrackMatch.normalize(it)) >= 0.8 }) return null
        for (l in languages) {
            val title = entity.optJSONObject("sitelinks")?.optJSONObject("${l}wiki")?.optString("title").orEmpty().ifEmpty { continue }
            val page = enc(title.replace(' ', '_'))
            val text = tidy(
                try {
                    JSONObject(
                        get("https://$l.wikipedia.org/w/api.php?action=query&format=json&formatversion=2&prop=extracts&exintro=1&explaintext=1&redirects=1&titles=${enc(title)}"),
                    ).optJSONObject("query")?.optJSONArray("pages")?.optJSONObject(0)?.optString("extract").orEmpty()
                } catch (_: java.io.InterruptedIOException) {
                    throw IOException("Left the page")
                } catch (_: IOException) {
                    // Asked too often, it refuses to put the text together; the short one lies ready.
                    JSONObject(get("https://$l.wikipedia.org/api/rest_v1/page/summary/$page")).optString("extract")
                },
            )
            if (text.isNotEmpty()) return ArtistAbout(text, "https://$l.wikipedia.org/wiki/$page")
        }
        return null
    }

    /** [block]'s answer, or null if there was none; leaving the page interrupts it. */
    private suspend fun <T> ask(block: () -> T): T? = try {
        runInterruptible(Dispatchers.IO) { block() }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        currentCoroutineContext().ensureActive()
        null
    }

    companion object {
        private const val WIKIDATA = "https://www.wikidata.org/w/api.php"
        private const val MAX_TEXT = 1_600
        private const val MAX_CLIPS = 12
        /** Fewer than this by the name alone: the popular songs are looked for too. */
        private const val FEW_CLIPS = 4
        private const val SONG_SEARCHES = 4

        fun key(name: String, language: String) = "$language|${name.trim().lowercase()}"

        private fun enc(text: String) = URLEncoder.encode(text, "UTF-8").replace("+", "%20")

        /** What Wikidata calls them, in the languages asked for. */
        private fun names(entity: JSONObject): List<String> {
            val out = ArrayList<String>()
            entity.optJSONObject("labels")?.let { o -> for (k in o.keys()) o.optJSONObject(k)?.optString("value")?.let(out::add) }
            entity.optJSONObject("aliases")?.let { o ->
                for (k in o.keys()) o.optJSONArray(k)?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.optString("value")?.let(out::add) }
            }
            return out
        }

        internal fun parseSimilar(json: String): List<SimilarArtist> {
            val root = JSONObject(json)
            root.optJSONObject("error")?.let { throw IOException("Deezer: ${it.optString("message")}") }
            val list = root.optJSONArray("data") ?: return emptyList()
            return (0 until list.length()).mapNotNull(list::optJSONObject).mapNotNull { o ->
                val name = o.optString("name").trim().ifEmpty { return@mapNotNull null }
                // Without a photo the address has no picture id in it.
                SimilarArtist(name, o.optString("picture_big").takeIf { it.isNotEmpty() && "/artist//" !in it })
            }.distinctBy { it.name.lowercase() }
        }

        /** The artist's own videos, each song once. */
        internal fun pickClips(name: String, found: List<Track>): List<Track> =
            found.filter { TrackMatch.artistSimilarity(listOf(name), it) >= 0.8 }
                .distinctBy { TrackMatch.normalize(it.title) }
                .take(MAX_CLIPS)

        /** Without the empty brackets left where a pronunciation was, and no longer than anyone reads here. */
        internal fun tidy(text: String): String {
            val clean = text.replace(Regex("\\s*\\([\\s;,:]*\\)"), "").replace(Regex("[ \\t]+"), " ").replace(Regex("\\s*\\n\\s*"), "\n").trim()
            if (clean.length <= MAX_TEXT) return clean
            val cut = clean.take(MAX_TEXT)
            val end = maxOf(cut.lastIndexOf(". "), cut.lastIndexOf(".\n"), cut.lastIndexOf('\u3002'))
            return if (end > MAX_TEXT / 2) cut.take(end + 1) else cut.substringBeforeLast(' ') + "\u2026"
        }

        /**
         * The listener's own songs by [name]: what they like, have on the device, keep in playlists
         * or have played, the most played first.
         */
        fun yours(
            name: String,
            favorites: List<Track>,
            onDevice: List<Track>,
            playlists: List<Playlist>,
            stats: Map<String, PlayStat>,
        ): List<Track> {
            // Libraries name the same artist over and over: each spelling is compared once.
            val same = HashMap<String, Boolean>()
            fun theirs(t: Track) = same.getOrPut(t.artist) { t.artist.isNotBlank() && TrackMatch.artistSimilarity(listOf(name), t.copy(title = "")) >= 0.9 }
            val liked = favorites.mapTo(HashSet()) { it.id }
            return (favorites.asSequence() + onDevice + playlists.asSequence().flatMap { it.tracks } + stats.values.asSequence().filter { it.plays > 0 && !LocalTracks.isLocal(it.track.id) }.map { it.track })
                .distinctBy { it.id }
                .filter(::theirs)
                .sortedWith(compareByDescending<Track> { stats[it.id]?.plays ?: 0 }.thenByDescending { it.id in liked })
                .toList()
        }
    }
}
