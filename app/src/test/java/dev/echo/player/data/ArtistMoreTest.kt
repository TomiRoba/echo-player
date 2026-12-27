package dev.echo.player.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ArtistMoreTest {
    private var label = "Mira Vale"
    private var down = ""
    private val asked = ArrayList<String>()

    private fun answer(url: String): String {
        asked += url
        if (down.isNotEmpty() && down in url) throw IOException("down")
        return when {
            "/related" in url -> """{"data":[{"name":"Otto Lind","picture_big":"https://x/artist/ab/500.jpg"},{"name":"Nova","picture_big":"https://x/artist//500.jpg"},{"name":"nova"}]}"""
            "list=search" in url -> """{"query":{"search":[{"title":"Q7"}]}}"""
            "wbgetentities" in url -> """{"entities":{"Q7":{"labels":{"en":{"value":"$label"}},"aliases":{},"sitelinks":{"enwiki":{"title":"$label (singer)"}}}}}"""
            "/page/summary/Mira_Vale" in url -> """{"extract":"Mira Vale is a singer."}"""
            "en.wikipedia" in url -> """{"query":{"pages":[{"extract":"Mira Vale ( ; ) is a singer.\n\nShe sings."}]}}"""
            else -> error(url)
        }
    }

    private fun clip(id: String, title: String, artist: String = "Mira Vale") = Track(id, title, artist, 200, null)
    private fun videos(name: String) = listOf(clip("1", "Lanterns"), clip("2", "lanterns"), clip("3", "Cover", "Somebody Else"), clip("4", "Tides"))
    private fun ArtistMores.page() = pages.value[ArtistMores.key("Mira Vale", "ru")] ?: ArtistMore()

    @Test
    fun fillsEachPart() = runBlocking {
        val more = ArtistMores(::answer, ::videos)
        more.load("Mira Vale", 5, "ru")
        val page = more.page()
        assertEquals(listOf("Otto Lind", "Nova"), page.similar!!.map { it.name })
        assertNull(page.similar!![1].picture)
        assertEquals(listOf("1", "4"), page.clips!!.map { it.id })
        // No article in Russian: the English one.
        assertEquals(ArtistAbout("Mira Vale is a singer.\nShe sings.", "https://en.wikipedia.org/wiki/Mira_Vale_%28singer%29"), page.about)
        // Opened again, nothing is asked twice.
        val before = asked.size
        more.load("Mira Vale", 5, "ru")
        assertEquals(before, asked.size)
    }

    @Test
    fun aNamesakeIsNotDescribed() = runBlocking {
        label = "Boris Quill"
        val more = ArtistMores(::answer, ::videos)
        more.load("Mira Vale", 5, "ru")
        assertNull(more.page().about)
        assertTrue(more.page().aboutAsked)
    }

    @Test
    fun whatDidNotAnswerIsAskedAgain() = runBlocking {
        down = "wikipedia"
        val more = ArtistMores(::answer, ::videos)
        more.load("Mira Vale", 5, "ru")
        assertFalse(more.page().aboutAsked)
        assertEquals(2, more.page().similar!!.size)
        down = ""
        more.load("Mira Vale", 5, "ru")
        assertTrue(more.page().about != null)
        assertEquals(1, asked.count { "/related" in it })
    }

    @Test
    fun aRefusedArticleIsReplacedByItsSummary() = runBlocking {
        down = "prop=extracts"
        val more = ArtistMores(::answer, ::videos)
        more.load("Mira Vale", 5, "ru")
        assertEquals("Mira Vale is a singer.", more.page().about?.text)
    }

    @Test
    fun unknownToTheCatalogHasClipsOnly() = runBlocking {
        val more = ArtistMores(::answer, ::videos)
        more.load("Mira Vale", null, "ru")
        assertEquals(2, more.page().clips!!.size)
        assertEquals(0, asked.size)
    }

    @Test
    fun aNameThatMeansSomethingElseIsHelpedByTheSongs() = runBlocking {
        val more = ArtistMores(::answer, clips = { q -> if (q == "Mira Vale") listOf(clip("0", "Film", "Cinema")) else listOf(clip(q, q.removePrefix("Mira Vale "))) })
        more.load("Mira Vale", null, "ru", listOf("Tides", "Lanterns"))
        assertEquals(listOf("Tides", "Lanterns"), more.page().clips!!.map { it.title })
    }

    @Test
    fun longTextsEndWithASentence() {
        val text = ArtistMores.tidy("One sentence of some length here. ".repeat(100))
        assertTrue(text.length <= 1_600 && text.endsWith("here."))
    }

    @Test
    fun yoursAreTheArtistsMostPlayedFirst() {
        val file = clip(LocalTracks.id("x"), "On disk")
        val other = clip("o", "Other", "Otto Lind")
        val yours = ArtistMores.yours(
            "Mira Vale",
            favorites = listOf(clip("a", "A"), other),
            onDevice = listOf(file, clip("a", "A")),
            playlists = listOf(Playlist("p", "P", listOf(clip("b", "B", "Mira Vale, Otto Lind")), createdAt = 1)),
            stats = mapOf("c" to PlayStat(clip("c", "C"), plays = 9), "d" to PlayStat(clip("d", "D"), skips = 1)),
        )
        assertEquals(listOf("C", "A", "On disk", "B"), yours.map { it.title })
    }
}
