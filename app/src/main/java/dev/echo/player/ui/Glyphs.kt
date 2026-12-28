package dev.echo.player.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * Pictures that turn into one another instead of being swapped: play and pause, the heart, the
 * cover of the next track. Echo for Windows has the same ones in its Glyphs.kt.
 */

/** The corners of the triangle's two halves and of the two bars, x and y in a 24-point square. */
private val PlayHalves = arrayOf(
    floatArrayOf(8f, 5f, 13.5f, 8.5f, 13.5f, 15.5f, 8f, 19f),
    floatArrayOf(13.5f, 8.5f, 19f, 12f, 19f, 12f, 13.5f, 15.5f),
)
private val PauseBars = arrayOf(
    floatArrayOf(6f, 5f, 10f, 5f, 10f, 19f, 6f, 19f),
    floatArrayOf(14f, 5f, 18f, 5f, 18f, 19f, 14f, 19f),
)

/** Corner [i] of half [half] on the way from play (0) to pause (1). */
internal fun playPauseCorner(half: Int, i: Int, pause: Float): Float =
    PlayHalves[half][i] + (PauseBars[half][i] - PlayHalves[half][i]) * pause

/** The play triangle parts into the two bars of pause, and closes again. */
@Composable
fun PlayPauseIcon(playing: Boolean, description: String?, size: Dp, tint: Color, modifier: Modifier = Modifier) {
    val pause = animateFloatAsState(if (playing) 1f else 0f, Motion.smooth(), label = "playPause")
    val path = remember { Path() }
    val spoken = if (description == null) {
        Modifier
    } else {
        Modifier.semantics {
            contentDescription = description
            role = Role.Image
        }
    }
    Canvas(modifier.then(spoken).size(size)) {
        val unit = this.size.minDimension / 24f
        path.rewind()
        for (half in 0..1) {
            path.moveTo(playPauseCorner(half, 0, pause.value) * unit, playPauseCorner(half, 1, pause.value) * unit)
            for (i in 2..6 step 2) path.lineTo(playPauseCorner(half, i, pause.value) * unit, playPauseCorner(half, i + 1, pause.value) * unit)
            path.close()
        }
        drawPath(path, tint)
    }
}

/** The beat of a heart: it gathers, springs out, and a thin ring leaves it. */
class HeartBeat(private val scope: CoroutineScope) {
    internal val scale = Animatable(1f)
    internal val ring = Animatable(1f)

    fun beat() {
        scope.launch {
            scale.animateTo(0.76f, Motion.press())
            launch {
                ring.snapTo(0f)
                ring.animateTo(1f, tween(480, easing = LinearOutSlowInEasing))
            }
            scale.animateTo(1f, Motion.lively(), initialVelocity = 7f)
        }
    }
}

/** The outline fills from the middle when a track is liked, and empties when it isn't any more. */
@Composable
fun HeartIcon(filled: Boolean, description: String?, size: Dp, on: Color, off: Color, beat: HeartBeat? = null) {
    val fill = animateFloatAsState(if (filled) 1f else 0f, Motion.smooth(), label = "heartFill")
    val outline by animateColorAsState(if (filled) on else off, Motion.quick(), label = "heartOutline")
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        if (beat != null) {
            Canvas(Modifier.fillMaxSize()) {
                val t = beat.ring.value
                if (t < 1f) {
                    val r = this.size.minDimension
                    drawCircle(on.copy(alpha = 0.55f * (1f - t)), r * (0.35f + 0.5f * t), style = Stroke(r * 0.09f * (1f - t)))
                }
            }
        }
        Box(
            Modifier.graphicsLayer {
                val s = beat?.scale?.value ?: 1f
                scaleX = s
                scaleY = s
            },
        ) {
            Icon(AppIcons.HeartOutline, description, Modifier.size(size), tint = outline)
            Icon(
                AppIcons.Heart, null,
                Modifier.size(size).graphicsLayer {
                    scaleX = fill.value
                    scaleY = fill.value
                    alpha = (fill.value * 3f).coerceIn(0f, 1f)
                },
                tint = on,
            )
        }
    }
}

/**
 * The next track's cover comes up over the last one, once it has loaded: no grey square in between.
 * [cover] draws the cover of a url and calls ready when it can be seen.
 */
@Composable
fun CoverSwap(url: Any?, modifier: Modifier = Modifier, cover: @Composable BoxScope.(url: Any?, ready: () -> Unit) -> Unit) {
    var settled by remember { mutableStateOf(url) }
    var ready by remember(url) { mutableStateOf(url == null) }
    val arrive = remember(url) { Animatable(if (url == settled) 1f else 0f) }
    LaunchedEffect(url, ready) {
        if (url == settled) return@LaunchedEffect
        // A cover that never comes must not leave the last track's in its place.
        if (!ready) delay(COVER_PATIENCE_MS)
        arrive.animateTo(1f, Motion.smooth())
        settled = url
    }
    Box(modifier) {
        if (settled != url) key(settled) { Box(Modifier.fillMaxSize()) { cover(settled) {} } }
        key(url) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = arrive.value }) { cover(url) { ready = true } }
        }
    }
}

private const val COVER_PATIENCE_MS = 2500L

/** A button's colour that changes softly when it's switched on or off. */
@Composable
internal fun easedTint(color: Color): Color = animateColorAsState(color, Motion.quick(), label = "tint").value

/** Counts as loading only when it takes a while, so a quick start doesn't flash a spinner. */
@Composable
internal fun takingLong(loading: Boolean): Boolean {
    var long by remember { mutableStateOf(false) }
    LaunchedEffect(loading) {
        if (loading) delay(SPINNER_AFTER_MS)
        long = loading
    }
    return loading && long
}

private const val SPINNER_AFTER_MS = 250L
