package dev.echo.player.data

import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import java.util.Locale

/** Hits real YouTube Music. Run with: gradlew :app:testDebugUnitTest */
class YouTubeLiveTest {

    companion object {
        @BeforeClass
        @JvmStatic
        fun setUp() {
            YouTube.init(OkHttpDownloader(LiveNet.http), Locale.forLanguageTag("ru-RU"))
        }
    }

    @get:Rule
    val live = LiveNet(*LiveNet.YOUTUBE)

    @Test
    fun suggestsAsYouType() {
        val one = YouTube.suggestions("b")
        val more = YouTube.suggestions("blinding l")
        println("b → $one")
        println("blinding l → $more")
        assertTrue(one.size >= 3)
        assertTrue(more.any { it.contains("blinding lights", ignoreCase = true) })
        // YouTube Music knows little of a rare word; YouTube's general list still answers.
        println("фенибут → ${YouTube.suggestions("фенибут")}")
        assertTrue(YouTube.suggestions("  ").isEmpty())
    }

    /** YouTube puts a "may be inappropriate" warning over some searches; the results are still there. */
    @Test
    fun searchesPastYouTubesContentWarning() {
        val page = YouTube.search("SUA CAVALONA")
        println("found ${page.tracks.size}")
        page.tracks.take(5).forEach { println("  $it") }
        assertTrue(page.tracks.isNotEmpty())
        // And what it finds plays.
        assertTrue(YouTube.audioUrl(page.tracks.first().id).startsWith("http"))
    }

    /** Hour-long videos (soundtracks played whole, streams) show up for a game's name: they are left out. */
    @Test
    fun searchLeavesOutWhatIsTooLongToBeASong() {
        val page = YouTube.search("expedition 33 ost full soundtrack")
        assertTrue(page.tracks.isNotEmpty())
        assertTrue(page.tracks.joinToString { "${it.title} ${it.durationSec}" }, page.tracks.all { it.durationSec in 1..YouTube.MAX_TRACK_SEC })
    }

    @Test
    fun searchesResolvesAndDownloadsAudio() {
        val page = YouTube.search("Кино Группа крови")
        println("found ${page.tracks.size}, more=${page.hasMore}")
        page.tracks.take(5).forEach { println("  $it") }
        assertTrue(page.tracks.isNotEmpty())

        val next = YouTube.more(page)
        println("page 2: ${next.tracks.size}")

        val mix = YouTube.mix(page.tracks.first().id)
        println("mix: ${mix.size} tracks")
        assertTrue(mix.size > 10)

        // As the player does: an outdated link is replaced once. One song may be refused for
        // reasons of its own, so three get a chance.
        assertTrue("no audio could be downloaded", page.tracks.take(3).any { track -> downloads(track.id) || run { YouTube.invalidate(track.id); downloads(track.id) } })
    }

    /**
     * About three visitor ids in ten get links that refuse the player's first two megabytes, and
     * then no song plays at all: whoever YouTube takes us for, such an id must not be kept.
     */
    @Test
    fun everyVisitorGetsLinksThatServeTheWholeSong() {
        val id = "xKpzH5bxYsk"
        val codes = List(12) {
            YouTube.invalidate(id) // and the visitor with it
            val url = YouTube.audioUrl(id)
            assertTrue("a link that stops early was kept", !YouTube.stopsEarly(url))
            LiveNet.http.newCall(Request.Builder().url(url).header("User-Agent", OkHttpDownloader.USER_AGENT).header("Range", "bytes=0-2097151").build())
                .execute().use { it.code }
        }
        assertEquals(List(12) { 206 }, codes)
    }

    @Test
    fun knowsALinkThatStopsEarly() {
        val base = "https://rr1.googlevideo.com/videoplayback?clen=1"
        assertTrue(YouTube.stopsEarly("$base&fexp=51565116%2C52227522&c=VISIONOS"))
        assertTrue(!YouTube.stopsEarly("$base&fexp=522275221"))
        assertTrue(!YouTube.stopsEarly(base))
    }

    /** Whether the first megabyte of the song comes as the app asks for it: in a ranged chunk. */
    private fun downloads(id: String): Boolean {
        val request = Request.Builder().url(YouTube.audioUrl(id))
            .header("User-Agent", OkHttpDownloader.USER_AGENT)
            .header("Range", "bytes=0-1048575")
            .build()
        return LiveNet.http.newCall(request).execute().use { response ->
            println("audio of $id: http ${response.code}, ${response.header("Content-Type")}, ${response.header("Content-Range")}")
            if (!response.isSuccessful) return false
            val whole = response.header("Content-Range")!!.substringAfter('/').toLong()
            assertEquals(minOf(whole, 1_048_576L), response.body.bytes().size.toLong())
            true
        }
    }
}
