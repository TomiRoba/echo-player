package dev.echo.player.playback

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import dev.echo.player.EchoApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Finds out how loud the playing track and the next one are when nobody has said so yet: from the
 * audio already on the phone, never from the network. Once per track, remembered for good.
 */
@UnstableApi
class LoudnessKeeper(
    private val app: EchoApp,
    private val scope: CoroutineScope,
    private val player: () -> Player,
) : Player.Listener {
    private var job: Job? = null
    private var looked: List<String> = emptyList()
    private val sounds by lazy { SoundReader(app) }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = update()
    override fun onTimelineChanged(timeline: Timeline, reason: Int) = update()

    private fun update() {
        val p = player()
        val now = p.currentMediaItem ?: return
        val next = p.nextMediaItemIndex.takeIf { it != C.INDEX_UNSET }?.let(p::getMediaItemAt)
        val tracks = listOfNotNull(now, next).map(Media::track).distinctBy { it.id }
        val key = tracks.map { it.id }
        if (key == looked) return
        looked = key
        job?.cancel()
        if (tracks.all { app.loudness.of(it.id) != null }) return
        job = scope.launch {
            // The player opens the track first; for a streamed one YouTube tells it by then.
            delay(SETTLE_MS)
            for (track in tracks) {
                if (app.loudness.of(track.id) != null) continue
                withContext(Dispatchers.IO) { sounds.loudness(track) { ensureActive() } }?.let { app.loudness.put(track.id, it) }
            }
        }
    }

    private companion object {
        const val SETTLE_MS = 1_500L
    }
}
