package dev.echo.player.playback

import android.app.Notification
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Scheduler
import dev.echo.player.EchoApp
import dev.echo.player.R
import dev.echo.player.data.LocalTracks
import dev.echo.player.data.Track
import dev.echo.player.data.toJson
import dev.echo.player.data.toTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

data class DownloadEntry(val track: Track, val state: Int, val percent: Float) {
    val completed: Boolean get() = state == Download.STATE_COMPLETED
    val inProgress: Boolean
        get() = state == Download.STATE_QUEUED || state == Download.STATE_DOWNLOADING ||
            state == Download.STATE_RESTARTING
    val failed: Boolean get() = state == Download.STATE_FAILED
}

/**
 * Tracks saved for offline listening. They live in their own cache that is never evicted;
 * the player reads it before touching the network.
 */
@UnstableApi
class Downloads(private val app: EchoApp, upstream: DataSource.Factory) {

    val cache = SimpleCache(File(app.filesDir, "downloads"), NoOpCacheEvictor(), app.database)

    val manager = DownloadManager(app, app.database, cache, upstream, Executors.newFixedThreadPool(2)).apply {
        maxParallelDownloads = 2
        minRetryCount = 3
    }

    val notifications = DownloadNotificationHelper(app, CHANNEL_ID)

    private val _entries = MutableStateFlow<Map<String, DownloadEntry>>(emptyMap())
    /** By track id, newest first. */
    val entries: StateFlow<Map<String, DownloadEntry>> = _entries.asStateFlow()
    private val changed = Channel<Unit>(Channel.CONFLATED)

    init {
        manager.addListener(object : DownloadManager.Listener {
            override fun onDownloadChanged(manager: DownloadManager, download: Download, finalException: Exception?) = refresh()
            override fun onDownloadRemoved(manager: DownloadManager, download: Download) = refresh()
            override fun onInitialized(manager: DownloadManager) = refresh()
        })
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        // Two thousand songs put on at once change two thousand times: the list is read once for all of it.
        scope.launch {
            for (x in changed) {
                read()
                delay(300)
            }
        }
        // Progress isn't pushed, so poll while something is downloading.
        scope.launch {
            while (isActive) {
                delay(1000)
                if (manager.currentDownloads.any { it.state == Download.STATE_DOWNLOADING }) refresh()
            }
        }
    }

    private fun request(track: Track) = DownloadRequest.Builder(track.id, Media.uriFor(track.id, best = true))
        .setCustomCacheKey(track.id)
        .setData(track.toJson().toString().toByteArray())
        .build()

    /** Any number of tracks: the first wakes the service, the rest go straight to the manager. */
    fun download(tracks: List<Track>) {
        val wanted = tracks.filterNot { LocalTracks.isLocal(it.id) }
        download(wanted.firstOrNull() ?: return)
        wanted.drop(1).forEach { manager.addDownload(request(it)) }
    }

    fun download(track: Track) {
        // A file of this phone is here already.
        if (LocalTracks.isLocal(track.id)) return
        DownloadService.sendAddDownload(app, EchoDownloadService::class.java, request(track), false)
    }

    fun remove(id: String) {
        DownloadService.sendRemoveDownload(app, EchoDownloadService::class.java, id, false)
    }

    private fun refresh() {
        changed.trySend(Unit)
    }

    /** The song of each download, read from its record once. */
    private val tracks = java.util.concurrent.ConcurrentHashMap<String, Track>()

    private suspend fun read() {
        val current = manager.currentDownloads.associateBy { it.request.id }
        _entries.value = withContext(Dispatchers.IO) { runCatching { list(current) }.getOrNull() } ?: return
    }

    private fun list(current: Map<String, Download>): Map<String, DownloadEntry> {
        val downloads = mutableListOf<Download>()
        manager.downloadIndex.getDownloads().use { cursor ->
            while (cursor.moveToNext()) downloads += cursor.download
        }
        return downloads
            .map { current[it.request.id] ?: it }
            .filter { it.state != Download.STATE_REMOVING }
            .sortedByDescending { it.startTimeMs }
            .mapNotNull { d ->
                val track = tracks[d.request.id]
                    ?: runCatching { JSONObject(String(d.request.data)).toTrack() }.getOrNull()?.also { tracks[d.request.id] = it }
                track?.let { d.request.id to DownloadEntry(it, d.state, d.percentDownloaded) }
            }
            .toMap()
    }

    companion object {
        const val CHANNEL_ID = "downloads"
    }
}

/** Keeps downloads going in the background, with a progress notification. */
@UnstableApi
class EchoDownloadService : DownloadService(
    1,
    DEFAULT_FOREGROUND_NOTIFICATION_UPDATE_INTERVAL,
    Downloads.CHANNEL_ID,
    R.string.downloads_channel,
    0,
) {
    private val downloads get() = (application as EchoApp).downloads

    override fun getDownloadManager(): DownloadManager = downloads.manager

    override fun getScheduler(): Scheduler? = null

    override fun getForegroundNotification(downloads: MutableList<Download>, notMetRequirements: Int): Notification =
        this.downloads.notifications.buildProgressNotification(
            this, R.drawable.ic_download, null, null, downloads, notMetRequirements,
        )
}
