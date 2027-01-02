package dev.echo.player.ui

import dev.echo.player.data.SearchPage
import dev.echo.player.data.Track
import dev.echo.player.data.YouTube
import dev.echo.player.data.toJson
import dev.echo.player.data.toTrack
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors

// The songs of a category. The same file in both Echos, on the phone and on the computer; keep them alike.

/** Some tracks, and whether more may follow. */
class Batch(val tracks: List<Track>, val hasMore: Boolean)

/**
 * A category's songs, a batch at a time. Asked for "jazz", YouTube answers with hour-long mixes, which
 * aren't songs; so each category is several narrower searches, run at once and dealt out in turn.
 * With [recordings] they are not songs at all, and lists and mixes are in place.
 */
class CategoryFeed(
    private val queries: List<String>,
    private val recordings: Boolean = false,
    // Straight among the videos: where YouTube Music isn't available, asking it first takes seconds.
    private val find: (String) -> SearchPage = { YouTube.recordings(it, YouTube.MAX_CATEGORY_SEC) },
    private val more: (SearchPage) -> SearchPage = { YouTube.more(it) },
) {
    constructor(category: Category) : this(category.queries, category.recordings)

    private var pages: List<SearchPage?>? = null

    /**
     * The next batch. Blocks; throws what went wrong only if no search at all was answered. The
     * slowest search needn't be waited for: [part] gets what there is as each of them is answered,
     * and the batch then starts with just that, in that order.
     */
    fun next(part: (List<Track>) -> Unit = {}): Batch {
        val last = pages
        val asked: List<(() -> SearchPage)?> =
            if (last == null) queries.map { q -> { find(q) } }
            else last.map { page -> page?.takeIf { it.hasMore }?.let { p -> { more(p) } } }
        val pool = Executors.newFixedThreadPool(queries.size)
        val done = ExecutorCompletionService<Pair<Int, Result<SearchPage>>>(pool)
        val answers = arrayOfNulls<Result<SearchPage>>(asked.size)
        val shown = ArrayList<Track>()
        val rest = ArrayList<List<Track>>()
        try {
            asked.forEachIndexed { i, ask -> if (ask != null) done.submit { i to runCatching(ask) } }
            repeat(asked.count { it != null }) {
                val (i, answer) = done.take().get()
                answers[i] = answer
                val songs = answer.getOrNull()?.tracks.orEmpty().filter { recordings || isSong(it) }
                // A few of each first, so the top of the page shows what the category is like.
                shown += songs.take(HEAD)
                rest += songs.drop(HEAD)
                if (songs.isNotEmpty()) part(shown.toList())
            }
        } finally {
            pool.shutdownNow()
        }
        val got = answers.filterNotNull()
        if (got.isNotEmpty() && got.all { it.isFailure }) throw got.first().exceptionOrNull()!!
        // One that failed is asked for again from where it was.
        val now = answers.mapIndexed { i, answer -> answer?.getOrNull() ?: last?.get(i) }
        pages = now
        return Batch(shown + deal(rest), now.any { it?.hasMore == true })
    }

    companion object {
        private const val HEAD = 4

        /** One from each in turn. */
        fun <T> deal(lists: List<List<T>>): List<T> =
            (0 until (lists.maxOfOrNull { it.size } ?: 0)).flatMap { i -> lists.mapNotNull { it.getOrNull(i) } }

        private val collection = Regex(
            "\\b(top\\s*\\d+|best of|greatest|most viewed|mix(es)?|playlist|compilation|type beat|\\d+\\s*(hours?|hrs?)|full album|reaction|tutorial|cover by|bloopers)\\b",
            RegexOption.IGNORE_CASE,
        )

        /** Lists of songs in one video, beats for sale and talk about music aren't what the card promises. */
        fun isSong(track: Track): Boolean = track.durationSec >= 60 && !collection.containsMatchIn(track.title)
    }
}

/** What the categories had when last opened, in [dir]: opened again within a day they are there at once. */
class CategoryShelf(private val dir: File?, private val clock: () -> Long = System::currentTimeMillis) {
    private val memory = ConcurrentHashMap<Category, Pair<Long, List<Track>>>()

    /** Fetches [category] page after page, the first one from the shelf if it is fresh, or if there is no network. */
    fun opened(category: Category, feed: CategoryFeed): (part: (List<Track>) -> Unit) -> Batch {
        val pages = pages(category, feed)
        // What a track is, is known from here on, also once it plays (see [Mood]).
        return { part -> pages { Mood.learn(category, it); part(it) }.also { Mood.learn(category, it.tracks) } }
    }

    private fun pages(category: Category, feed: CategoryFeed): (part: (List<Track>) -> Unit) -> Batch {
        var known: Set<String>? = null
        return fetch@{ part ->
            val seen = known
            if (seen == null) {
                val kept = read(category)
                if (kept != null && clock() - kept.first < FRESH_MS) {
                    known = kept.second.map { it.id }.toSet()
                    return@fetch Batch(kept.second, hasMore = true)
                }
                val first = try {
                    feed.next(part)
                } catch (e: IOException) {
                    Batch(kept?.second ?: throw e, hasMore = false)
                }
                known = emptySet()
                if (first.hasMore && first.tracks.isNotEmpty()) write(category, first.tracks)
                return@fetch first
            }
            // After a page from the shelf the first one that comes is mostly the same.
            var batch = feed.next()
            var turns = 0
            while (batch.hasMore && batch.tracks.all { it.id in seen } && turns++ < 2) batch = feed.next()
            batch
        }
    }

    private fun read(category: Category): Pair<Long, List<Track>>? = memory[category] ?: runCatching {
        val o = JSONObject(File(dir ?: return null, category.name).readText())
        // Another version of Echo may look for other things under the same name.
        if (o.getString("of") != category.queries.toString()) return null
        val list = o.getJSONArray("tracks")
        o.getLong("at") to (0 until list.length()).map { list.getJSONObject(it).toTrack() }
    }.getOrNull()?.takeIf { it.second.isNotEmpty() }?.also { memory[category] = it }

    private fun write(category: Category, tracks: List<Track>) {
        val some = tracks.distinctBy { it.id }.take(KEPT)
        memory[category] = clock() to some
        // A full or read-only disk only costs asking again next time.
        runCatching {
            val folder = dir ?: return
            folder.mkdirs()
            val o = JSONObject().put("at", clock()).put("of", category.queries.toString()).put("tracks", JSONArray(some.map { it.toJson() }))
            File(folder, category.name).writeText(o.toString())
        }
    }

    private companion object {
        const val FRESH_MS = 24 * 60 * 60 * 1000L
        const val KEPT = 120
    }
}
