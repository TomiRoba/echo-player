package dev.echo.player.playback

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import dev.echo.player.EchoApp
import dev.echo.player.Journal
import dev.echo.player.data.YouTube

/**
 * Picks which of a video's audio streams to play, by how fast the connection is right now.
 * YouTube offers each song at about 50, 70 and 130–160 kbit/s; on a weak connection the best one
 * arrives slower than it plays, so the song waits and stutters, while the lighter one starts at
 * once and still sounds fine on a phone.
 *
 * A song partly saved already keeps the stream it was saved from: bytes of two streams don't mix.
 */
@UnstableApi
object AudioQuality {

    /** Of the measured speed, how much a stream may take, leaving room for dips and covers. */
    private const val SHARE = 0.6

    /** Downloads ask for this (`?best=1` on the item's link): kept for good, so quality first. */
    const val BEST_PARAM = "best"

    /**
     * Picked moments ago. A song is asked for twice almost at once, by the player and by whoever
     * prepares it ahead, before a byte of it is saved: both must get the same stream, since their
     * bytes land in one place.
     */
    private val justPicked = java.util.concurrent.ConcurrentHashMap<String, Pair<Int, Long>>()
    private const val JUST_MS = 60_000L

    /** What was saved of [id] is thrown away, and so is the choice of its stream. */
    fun forget(app: EchoApp, id: String) {
        justPicked.remove(id)
        runCatching { app.audioCache.removeResource(id) }
    }

    /** [now]: the stream being read already, when its link stopped working halfway. */
    fun pick(app: EchoApp, id: String, best: Boolean, now: Int? = null): YouTube.AudioChoice {
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val saved = app.audioCache.getCachedSpans(id).isNotEmpty() ||
            app.downloads.cache.getCachedSpans(id).isNotEmpty()
        // Saved before streams were picked by speed: that was always the best one.
        val keep = now ?: if (saved) prefs.getInt(id, YouTube.BEST)
            else if (best) null
            else justPicked[id]?.takeIf { System.currentTimeMillis() - it.second < JUST_MS }?.first
        val speed = DefaultBandwidthMeter.getSingletonInstance(app).bitrateEstimate
        val budget = if (best) Int.MAX_VALUE else (speed * SHARE).toLong().coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
        val choice = YouTube.audio(id, budget, keep)
        if (now != null && now != choice.itag) throw java.io.IOException("YouTube no longer offers stream $now of $id")
        if (keep != null && keep != YouTube.BEST && keep != choice.itag) {
            // YouTube no longer offers what was saved; those bytes would be noise in the new stream.
            runCatching { app.audioCache.removeResource(id) }
        }
        if (!best) justPicked[id] = choice.itag to System.currentTimeMillis()
        if (keep != choice.itag) prefs.edit().putInt(id, choice.itag).apply()
        Journal.log("звук: $id itag=${choice.itag}, скорость ~${speed / 1000} кбит/с")
        return choice
    }

    private const val PREFS = "echo-streams"
}
