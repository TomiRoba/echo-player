package dev.echo.player.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalTracksTest {
    private fun song(id: String) = Track(id, "Song $id", "Artist", 200, null)
    private fun file(name: String) = Track(LocalTracks.id("/music/$name.mp3"), name, "Artist", 200, null)
    private fun ids(doc: LibraryDoc) = doc.favorites.map { it.title }

    @Test
    fun aFileIsNeverTakenForAVideo() {
        val id = LocalTracks.id("C:/Music/a.mp3")
        assertTrue(LocalTracks.isLocal(id))
        assertEquals(id, LocalTracks.id("C:/Music/a.mp3"))
        assertFalse(LocalTracks.isLocal("dQw4w9WgXcQ"))
        assertFalse(LocalTracks.isLocal("file-abcdef"))
    }

    @Test
    fun namesAFileByItsTagsOrItsName() {
        assertEquals("Lanterns" to "Mira Vale", LocalTracks.name("x.mp3", "Lanterns", "Mira Vale"))
        assertEquals("Lanterns" to "Mira Vale", LocalTracks.name("Mira Vale - Lanterns.mp3", null, null))
        assertEquals("Lanterns" to "Mira Vale", LocalTracks.name("01. Mira Vale - Lanterns.flac", "", " "))
        assertEquals("Lanterns" to "", LocalTracks.name("Lanterns.mp3", "Lanterns", "<unknown>"))
        assertEquals("Track one" to "Mira", LocalTracks.name("Track_one.mp3", null, "Mira"))
        assertEquals("99 nights" to "", LocalTracks.name("99 nights.mp3", null, null))
    }

    @Test
    fun filesStayHereAndKeepTheirPlaceThroughASync() {
        val a = song("a"); val b = song("b"); val c = song("c")
        val f = file("f"); val g = file("g")
        val mine = LibraryDoc(
            favorites = listOf(f, a, g, b),
            playlists = listOf(Playlist("p", "P", listOf(a, f, b), createdAt = 1)),
            marks = SyncMarks(favoriteAddedAt = mapOf(f.id to 4, a.id to 3, g.id to 2, b.id to 1), removedFavorites = mapOf(file("old").id to 5)),
        )
        val sent = mine.withoutLocal()
        assertFalse(sent.toJson().toString().contains("file-"))
        assertEquals(sent, mine.withoutLocal().withoutLocal())
        // Nothing new there: exactly what was here.
        assertEquals(mine, merge(sent, sent).withLocalOf(mine))
        // Another device added c and emptied most of the playlist.
        val theirs = sent.copy(
            favorites = listOf(c) + sent.favorites,
            playlists = listOf(Playlist("p", "P", listOf(b), createdAt = 1, tracksUpdatedAt = 9)),
            marks = sent.marks.copy(favoriteAddedAt = sent.marks.favoriteAddedAt + (c.id to 9)),
        )
        val merged = merge(sent, theirs).withLocalOf(mine)
        assertEquals(setOf(f.title, c.title, a.title, g.title, b.title), ids(merged).toSet())
        assertEquals(ids(merged).indexOf(a.title) + 1, ids(merged).indexOf(g.title))
        assertEquals(listOf(f, b), merged.playlists.single().tracks)
        // And what it would send now is what the merge says, without the files.
        assertEquals(merge(sent, theirs), merged.withoutLocal())
    }

    @Test
    fun musicLikeAFileIsMusicLikeTheSameSongOnYouTube() {
        val f = Track(LocalTracks.id("f"), "Lanterns", "Mira Vale", 200, null)
        var searches = 0
        val mixes = MixesOfAnyTrack(
            local = { if (it == f.id) f else null },
            search = { searches++; listOf(Track("wrong", "Another", "Mira Vale", 1, null), Track("right", "Lanterns (Live)", "Mira Vale", 1, null)) },
            mix = { listOf(song("like-$it")) },
        )
        assertEquals("like-right", mixes(f.id).single().id)
        assertEquals("like-right", mixes(f.id).single().id)
        assertEquals(1, searches)
        assertEquals("like-video", mixes("video").single().id)
        assertEquals(emptyList<Track>(), mixes(LocalTracks.id("gone")))
    }
}
