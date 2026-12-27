package dev.echo.player.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import java.util.Locale

/** Real artists from Deezer's catalog, their songs found on YouTube. Run with: gradlew :app:testDebugUnitTest */
class ArtistsLiveTest {

    companion object {
        @BeforeClass
        @JvmStatic
        fun setUp() {
            YouTube.init(OkHttpDownloader(LiveNet.http), Locale.forLanguageTag("ru-RU"))
        }
    }

    @get:Rule
    val live = LiveNet("deezer.com", *LiveNet.YOUTUBE)

    private val artists = Artists(CoroutineScope(Dispatchers.Default), Catalog(LiveNet.http), { YouTube.search(it).tracks })

    /** Similar artists, clips and a biography, each from its real source. */
    @Test
    fun moreAboutARealArtist() = runBlocking {
        val mores = ArtistMores(LiveNet.http, YouTube::clips)
        for (name in listOf("Queen", "Кино")) {
            val catalog = Catalog(LiveNet.http)
            val artist = catalog.artist(name)!!
            mores.load(name, artist.id, "ru", catalog.popular(artist).map { it.song.title })
            val more = mores.pages.value.getValue(ArtistMores.key(name, "ru"))
            println("MORE $name: ${more.similar?.map { it.name }}; clips ${more.clips?.map { it.title }}; ${more.about?.url} ${more.about?.text?.length}")
            assertTrue(more.similar!!.size >= 5)
            assertTrue(more.clips!!.isNotEmpty())
            assertTrue(more.about!!.url.startsWith("https://ru.wikipedia.org/"))
        }
    }

    private fun opens(name: String) = runBlocking {
        artists.loadArtist(name)
        val page = artists.artistPages.value.getValue(Artists.key(name))
        println("ARTIST ${page.name}: ${page.popular.map { it.song.title }}, albums ${page.albums.size}")
        assertEquals(name, page.name)
        assertTrue(page.complete)
        assertNotNull(page.picture)
        assertTrue(page.popular.size >= 5)

        val song = page.popular.first().song
        val track = artists.look(song)
        println("  $song → $track")
        assertNotNull(track)

        val album = page.albums.first { !it.single }
        artists.loadAlbum(album)
        val songs = artists.albumPages.value.getValue(album.id).songs
        println("  ${album.title} (${album.year}): ${songs.map { it.song.title }}")
        assertTrue(songs.isNotEmpty())
    }

    @Test
    fun opensAnArtist() = opens("Daft Punk")

    @Test
    fun opensARussianArtist() = opens("Кино")
}
