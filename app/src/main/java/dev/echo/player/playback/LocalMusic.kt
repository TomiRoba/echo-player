package dev.echo.player.playback

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import dev.echo.player.Journal
import dev.echo.player.data.LocalTracks
import dev.echo.player.data.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The music files on this phone, as Android's own index of them knows them: nothing is searched or
 * copied, and nothing is read until the listener lets Echo see their music. New and deleted files
 * are noticed by themselves.
 */
class LocalMusic(private val context: Context, private val scope: CoroutineScope) {
    private class Found(val track: Track, val uri: Uri)

    @Volatile private var files: Map<String, Found> = emptyMap()
    private val _tracks = MutableStateFlow<List<Track>?>(null)
    /** By artist, then title; null until Echo may look and has looked. */
    val tracks: StateFlow<List<Track>?> = _tracks.asStateFlow()

    private var job: Job? = null
    private var watching = false

    val allowed: Boolean get() = context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** Where the player reads the track [id] from; null if it isn't (or is no longer) on this phone. */
    fun uri(id: String): Uri? {
        files[id]?.let { return it.uri }
        // Started from the lock screen, say, before anything was looked up: look now. Not on the main thread.
        if (Looper.myLooper() != Looper.getMainLooper() && _tracks.value == null && allowed) load()
        return files[id]?.uri
    }

    fun track(id: String): Track? = files[id]?.track

    /** Looks again, off the main thread; [soon]: after the changes that keep coming have settled. */
    @Synchronized
    fun refresh(soon: Boolean = false) {
        if (!allowed) return
        watch()
        job?.cancel()
        job = scope.launch(Dispatchers.IO) {
            if (soon) delay(1_500)
            load()
        }
    }

    private fun watch() {
        if (watching) return
        watching = true
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = refresh(soon = true)
        }
        runCatching { context.contentResolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, observer) }
    }

    private fun load() {
        val found = try {
            query()
        } catch (e: Exception) {
            // The card was taken out, the permission taken back: what was known stays until the next look.
            Journal.log("музыка с телефона: ${e.javaClass.simpleName}: ${e.message}")
            return
        }
        files = found.associateBy { it.track.id }
        _tracks.value = files.values.map { it.track }
    }

    private fun query(): List<Found> {
        val newer = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        @Suppress("DEPRECATION")
        val place = if (newer) MediaStore.Audio.Media.RELATIVE_PATH else MediaStore.Audio.Media.DATA
        val columns = arrayOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.ALBUM_ID, MediaStore.Audio.Media.DISPLAY_NAME, place,
        )
        // Songs only: no ringtones, alarms or voice messages.
        val songs = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= $MIN_MS"
        val out = ArrayList<Found>()
        context.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, columns, songs, null, null)?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(5) ?: continue
                val path = c.getString(6).orEmpty()
                if (NOT_SONGS.any { path.contains(it, ignoreCase = true) }) continue
                val (title, artist) = LocalTracks.name(name, c.getString(1), c.getString(2))
                val track = Track(
                    // By its place, not Android's number, which changes when the index is rebuilt.
                    id = LocalTracks.id(if (newer) path + name else path),
                    title = title,
                    artist = artist,
                    durationSec = c.getLong(3) / 1000,
                    thumbnail = c.getLong(4).takeIf { it > 0 }?.let { ContentUris.withAppendedId(COVERS, it).toString() },
                )
                out += Found(track, ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, c.getLong(0)))
            }
        }
        return out.sortedWith(
            compareBy(String.CASE_INSENSITIVE_ORDER) { f: Found -> f.track.artist.ifEmpty { "\uFFFF" } }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.track.title },
        )
    }

    companion object {
        val PERMISSION: String =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.READ_MEDIA_AUDIO
            else Manifest.permission.READ_EXTERNAL_STORAGE
        /** Shorter is a sound, not a song. */
        private const val MIN_MS = 30_000L
        private val NOT_SONGS = listOf("WhatsApp Voice Notes", "Recordings/", "Voice Recorder", "Call Recordings")
        private val COVERS = Uri.parse("content://media/external/audio/albumart")
    }
}
