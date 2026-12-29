package dev.echo.player.ui

import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/*
 * The pictures of the "My wave" card. Each is calm at rest, answers the press of "Listen", and then
 * moves with the sound: the bass is a beat, the other bands are its rays, dots or threads.
 * The same file is in both Echos, on the phone and on the computer; keep them alike.
 */

/** What burns on the "My wave" card (a setting). */
enum class WaveLook {
    Nova, Eclipse, Galaxy, Silk;

    companion object {
        /** The look saved under [name]; the star until one was picked. */
        fun of(name: String?): WaveLook = entries.find { it.name == name } ?: Nova
    }
}

/** The look picked for the "My wave" card. */
object WaveStyle {
    var look by mutableStateOf(WaveLook.Nova)
}

internal const val WAVE_BANDS = 20

/**
 * Where the picture is in its movement. Fed every frame with the levels of the sound being heard,
 * it knows how far the change from rest to music has come, and when the bass hits.
 * [sounding]: how things stand when the card appears. Music already playing is no reason to burst.
 */
internal class WaveMotion(sounding: Boolean) {
    /** Seconds the picture has been moving, at rest too. */
    var idle = 0.0
        private set
    /** Seconds of music, a little faster while it's loud. */
    var clock = 0.0
        private set
    var spin = 0.0
        private set
    /** Seconds since the music was started: the burst. */
    var since = LONG_AGO
        private set
    private var change = if (sounding) 1f else 0f
    /** 0 at rest, 1 with music. */
    val music get() = change * change * (3 - 2 * change)
    private var beat = 0f
    private var usual = 0f
    /** The bass hitting: 1 on the beat, falling until the next one. */
    val kick get() = beat * music
    private val shown = FloatArray(WAVE_BANDS)
    private var was = sounding

    /** The level of the band at [x], from 0 for the bass to 1 for the treble. */
    fun level(x: Float): Float {
        val at = x.coerceIn(0f, 1f) * (WAVE_BANDS - 1)
        val i = at.toInt().coerceAtMost(WAVE_BANDS - 2)
        return shown[i] + (shown[i + 1] - shown[i]) * (at - i)
    }

    /** One frame of [dt] seconds. [levels] are null until the sound is heard. */
    fun step(dt: Float, sounding: Boolean, levels: ((Int) -> Float)?) {
        // A short wait for the network is not a new start.
        if (sounding && !was && change < BURST_BELOW) since = 0f
        was = sounding
        since = (since + dt).coerceAtMost(LONG_AGO)
        change = (change + if (sounding) dt / TO_MUSIC_S else -dt / TO_REST_S).coerceIn(0f, 1f)
        idle += dt
        var loud = 0f
        for (b in shown.indices) {
            // Until the sound is heard, a low, slow sway says "listening".
            val target = if (levels != null) levels(b).coerceIn(0f, 1f) else 0.12f + 0.08f * sin(idle * 2.2 + b * 0.7).toFloat()
            // Up at once (a beat), down gently (a release).
            shown[b] += (target - shown[b]) * (dt * if (target > shown[b]) 40f else 10f).coerceAtMost(1f)
            loud += shown[b] / shown.size
        }
        // A beat is the bass standing out of its own usual level, so an even hum doesn't count.
        val bass = if (levels != null) (levels(0) + levels(1) + levels(2) + levels(3)) / 4 else 0f
        val hit = ((bass - usual) * 2.8f).coerceIn(0f, 1f)
        usual += (bass - usual) * (dt * 2.5f).coerceAtMost(1f)
        beat = if (hit > beat) beat + (hit - beat) * (dt * 45f).coerceAtMost(1f) else beat * exp(-5f * dt)
        clock += dt * music * (0.6f + 0.9f * loud)
        spin += dt * (0.012f + 0.048f * music)
    }

    companion object {
        const val LONG_AGO = 60f
        private const val TO_MUSIC_S = 0.7f
        private const val TO_REST_S = 1.1f
        private const val BURST_BELOW = 0.35f
    }
}

/** Draws the looks. Keeps its brushes and shapes, so a frame makes almost nothing new. */
internal class WaveArt(private val lite: Boolean = false) {
    private var accent = Color.Unspecified
    private var hot = Color.Unspecified
    private var light = false
    private var width = 0f
    private var blend = BlendMode.SrcOver
    private var glowBrush: Brush = Brush.radialGradient(listOf(Color.White, Color.Transparent))
    private var rayBrush: Brush = glowBrush
    private var threadBrush: Brush = glowBrush

    // One ray lying along x, 1 long and 1 to each side: stretched to whatever a ray should be.
    private val rayShape = Path().apply {
        moveTo(0f, -1f)
        quadraticTo(0.16f, -0.18f, 1f, 0f)
        quadraticTo(0.16f, 0.18f, 0f, 1f)
        close()
    }
    private val thread = Path()

    /** [disc] is the colour of the card, which the eclipse is cut from. */
    fun DrawScope.draw(look: WaveLook, m: WaveMotion, accent: Color, light: Boolean, disc: Color) {
        prepare(accent, light, size.width)
        val radius = min(size.height * 0.4f, size.width * 0.27f)
        when (look) {
            WaveLook.Nova -> nova(m, radius)
            WaveLook.Eclipse -> eclipse(m, radius, disc)
            WaveLook.Galaxy -> galaxy(m, radius)
            WaveLook.Silk -> silk(m, radius)
        }
    }

    private fun prepare(accent: Color, light: Boolean, width: Float) {
        if (accent == this.accent && light == this.light && width == this.width) return
        this.accent = accent
        this.light = light
        this.width = width
        // Light adds up on a dark card; on a light one the colour is laid over it.
        blend = if (light) BlendMode.SrcOver else BlendMode.Plus
        hot = if (light) accent else lerp(accent, Color.White, 0.75f)
        glowBrush = Brush.radialGradient(
            0f to accent, 0.25f to accent.copy(alpha = 0.42f), 0.6f to accent.copy(alpha = 0.1f), 1f to accent.copy(alpha = 0f),
            center = Offset.Zero, radius = 1f,
        )
        rayBrush = Brush.linearGradient(
            0f to hot, 0.35f to accent.copy(alpha = 0.7f), 1f to accent.copy(alpha = 0f),
            start = Offset.Zero, end = Offset(1f, 0f),
        )
        threadBrush = Brush.linearGradient(
            0f to accent.copy(alpha = 0f), 0.25f to accent.copy(alpha = 0.66f), 0.5f to hot, 0.75f to accent.copy(alpha = 0.66f), 1f to accent.copy(alpha = 0f),
            start = Offset.Zero, end = Offset(width, 0f),
        )
    }

    private fun DrawScope.glow(x: Float, y: Float, reach: Float, alpha: Float) {
        // Never past the card, where its edge would cut the light off.
        val r = min(reach, size.height / 2)
        if (alpha <= 0.004f || r < 0.5f) return
        withTransform({ translate(x, y); scale(r, r, Offset.Zero) }) {
            drawCircle(glowBrush, 1f, Offset.Zero, alpha.coerceAtMost(1f), blendMode = blend)
        }
    }

    /** A ray from [from] outside the middle, pointing at [angle]. */
    private fun DrawScope.ray(angle: Float, from: Float, length: Float, half: Float, alpha: Float) {
        if (alpha <= 0.004f || length < 0.5f) return
        withTransform({
            translate(center.x, center.y)
            rotate(angle * DEG, Offset.Zero)
            translate(from, 0f)
            scale(length, half, Offset.Zero)
        }) { drawPath(rayShape, rayBrush, alpha.coerceAtMost(1f), blendMode = blend) }
    }

    /** The burst when the music starts: a flash and a ring running out of it. */
    private fun DrawScope.burst(m: WaveMotion, radius: Float) {
        val p = (m.since - DIP_S) / 1.1f
        if (p <= 0f || p >= 1f) return
        val left = 1 - p
        drawCircle(accent.copy(alpha = 0.8f * left * left), size.height / 2 * out(p), center, style = Stroke((0.5f + 4 * left).dp.toPx()), blendMode = blend)
        glow(center.x, center.y, radius * 2 * out(p * 2), 0.8f * left * left * left)
    }

    /** Pressed, the light draws in for a moment before it bursts. */
    private fun dip(m: WaveMotion): Float =
        if (m.since < DIP_S) 1 - 0.75f * sin(PI.toFloat() / 2 * m.since / DIP_S) else 0.25f + 0.75f * out((m.since - DIP_S) / 0.45f)

    // ---- A star among stars: four long rays on the bass, thin ones between them for the other bands ----

    private fun DrawScope.nova(m: WaveMotion, radius: Float) {
        val on = m.music
        val kick = m.kick
        val x = center.x
        val y = center.y
        for (i in 0 until SKY) {
            val twinkle = 0.5f + 0.5f * sin(m.idle * sky[i * 4 + 3] + sky[i * 4 + 2] * 6).toFloat()
            val push = 1 + 0.12f * kick
            drawCircle(
                accent.copy(alpha = (0.35f * twinkle * (1 - 0.4f * on) + 0.25f * kick).coerceAtMost(1f)),
                (0.5f + 0.6f * sky[i * 4 + 3] * twinkle).dp.toPx(),
                Offset(x + (sky[i * 4] - 0.5f) * size.width * push, y + (sky[i * 4 + 1] - 0.5f) * size.height * push),
                blendMode = blend,
            )
        }
        val breath = 0.5f + 0.5f * sin(m.idle * 1.3).toFloat()
        val draw = dip(m)
        burst(m, radius)
        glow(x, y, radius * mix(0.5f + 0.1f * breath, 0.85f + 0.7f * kick, on) * draw, mix(0.35f + 0.1f * breath, 0.35f + 0.5f * kick, on))
        val turn = m.spin.toFloat()
        if (on > 0f) {
            val rays = if (lite) 32 else 64
            val side = rays / 4 // from one long ray to the next
            for (i in 0 until rays) {
                val q = i % side
                if (q == 0) continue
                // Bass next to the long rays, treble halfway between them; each quarter a little its own way.
                val across = min(q, side - q) / (side / 2f)
                val level = m.level(across * 0.92f + i / side * 0.026f)
                ray(
                    i * 2 * PI.toFloat() / rays + turn, 0f,
                    radius * (0.28f + 0.55f * level) * (1 - 0.18f * across) * on * draw,
                    radius * 0.03f, (0.4f + 0.6f * level) * on,
                )
            }
        }
        for (i in 0 until 4) {
            ray(
                i * PI.toFloat() / 2 + turn, 0f,
                radius * mix(0.3f + 0.06f * breath, 0.76f + 0.34f * kick, on) * (if (i % 2 == 0) 1.2f else 1f) * draw,
                radius * mix(0.06f, 0.12f * (1 + 0.3f * kick), on), 0.95f,
            )
        }
        glow(x, y, radius * (0.2f + 0.16f * kick) * draw, 1f)
        drawCircle(hot, mix(3.5f, 6f, on).dp.toPx() * draw + radius * 0.045f * kick, center, blendMode = blend)
    }

    // ---- An eclipse: a dark disc, a spark on its rim; with music the corona breaks out from behind it ----

    private fun DrawScope.eclipse(m: WaveMotion, radius: Float, disc: Color) {
        val on = m.music
        val kick = m.kick
        val r = radius * 0.52f * (1 + 0.035f * kick)
        glow(center.x, center.y, r * mix(1.7f, 2.5f + 0.7f * kick, on), mix(0.3f, 0.75f + 0.25f * kick, on))
        if (on > 0f) {
            val rays = if (lite) 56 else 96
            val half = rays / 2
            for (i in 0 until rays) {
                val n = if (i < half) i else rays - 1 - i
                val across = n / half.toFloat()
                val level = m.level(across)
                ray(
                    i * 2 * PI.toFloat() / rays - PI.toFloat() / 2 + m.spin.toFloat(), r * 0.96f,
                    radius * (0.1f + 0.95f * level * (0.7f + 0.3f * sin(i * 2.7f))) * on * out((m.since - 0.1f - across * 0.38f) / 0.5f),
                    radius * 0.05f, (0.3f + 0.7f * level) * on,
                )
            }
        }
        burst(m, radius)
        drawCircle(disc.copy(alpha = 1f), r, center)
        drawCircle(accent.copy(alpha = mix(0.35f, 0.95f, on)), r, center, style = Stroke(mix(1f, 2f + 1.3f * kick, on).dp.toPx()))
        // The spark creeps along the rim, and runs once around it when the music starts.
        val at = -PI.toFloat() / 3 + (m.idle * 0.25).rem(2 * PI).toFloat() + if (m.since < 1.2f) out(m.since / 1.2f) * 2 * PI.toFloat() else 0f
        val corner = Offset(center.x - r, center.y - r)
        for (i in 0 until 14) {
            val spread = 1.1f * (1 - i / 14f)
            drawArc(
                hot.copy(alpha = 0.26f * (1 - 0.5f * on)), (at - spread) * DEG, 2 * spread * DEG, false, corner, Size(2 * r, 2 * r),
                style = Stroke((0.8f + 2.6f * (i / 14f) * (i / 14f)).dp.toPx(), cap = StrokeCap.Round), blendMode = blend,
            )
        }
        glow(center.x + r * cos(at), center.y + r * sin(at), radius * (0.16f + 0.12f * kick), 1f)
    }

    // ---- A galaxy: three arms of dots, every ring of them a band ----

    /** Dots that share a ring and a brightness, drawn in one go. */
    private class Dots(val ring: Float, val size: Float, val phase: Float, count: Int) {
        val r = FloatArray(count)
        val angle = FloatArray(count)
        val points = FloatArray(count * 2)
    }

    private val galaxy: List<Dots> by lazy {
        val random = java.util.Random(11)
        val each = if (lite) 14 else 26
        List(RINGS * 3) { g ->
            val ring = g / 3
            Dots(ring / (RINGS - 1f), listOf(0.8f, 1.2f, 1.8f)[g % 3], g * 1.7f, each).apply {
                for (i in 0 until each) {
                    // Closer together towards the middle.
                    val far = ((ring + random.nextFloat()) / RINGS).pow(1.15f)
                    r[i] = far
                    angle[i] = i % 3 * 2 * PI.toFloat() / 3 + far * 4.2f + (random.nextFloat() - 0.5f) * (0.95f - 0.4f * far)
                }
            }
        }
    }
    private val dotPaint = Paint().apply { strokeCap = StrokeCap.Round; isAntiAlias = true }

    private fun DrawScope.galaxy(m: WaveMotion, radius: Float) {
        val on = m.music
        val kick = m.kick
        val draw = dip(m)
        val reach = min(size.width * 0.44f, radius * 2.5f)
        glow(center.x, center.y, radius * mix(0.6f, 0.9f + 0.5f * kick, on) * draw, mix(0.4f, 0.6f + 0.4f * kick, on))
        burst(m, radius)
        val turn = (m.spin * 4).rem(2 * PI).toFloat() - if (m.since < 1.5f) 2.2f * (1 - out(m.since / 1.5f)) else 0f
        dotPaint.blendMode = blend
        drawIntoCanvas { canvas ->
            for (dots in galaxy) {
                val level = m.level(dots.ring)
                val stretch = reach * mix(0.86f, 0.8f + 0.26f * level, on) * draw
                for (i in dots.r.indices) {
                    val r = dots.r[i] * stretch
                    val a = dots.angle[i] + turn
                    val along = r * cos(a)
                    dots.points[2 * i] = center.x + along
                    dots.points[2 * i + 1] = center.y + r * sin(a) * 0.4f - along * 0.14f
                }
                val twinkle = 0.7f + 0.3f * sin(m.idle * 2 + dots.phase).toFloat()
                val alpha = mix(0.42f, 0.3f + 0.75f * level, on) * twinkle * (1.15f - 0.6f * dots.ring)
                dotPaint.color = (if (dots.ring < 0.2f) hot else accent).copy(alpha = (if (dots.ring < 0.2f) 0.85f * twinkle else alpha).coerceIn(0f, 1f))
                dotPaint.strokeWidth = (dots.size * mix(1.5f, 1.3f + 1.5f * level, on)).dp.toPx()
                canvas.drawRawPoints(PointMode.Points, dots.points, dotPaint)
            }
        }
        glow(center.x, center.y, radius * (0.22f + 0.14f * kick) * draw, 1f)
    }

    // ---- Silk: fine threads, nearly still at rest, a wide ribbon with music ----

    private fun DrawScope.silk(m: WaveMotion, radius: Float) {
        val on = m.music
        val kick = m.kick
        glow(center.x, center.y, radius * 1.4f, mix(0.1f, 0.18f + 0.35f * kick, on))
        val threads = if (lite) 14 else 26
        val steps = if (lite) 40 else 72
        val stroke = Stroke(1.dp.toPx())
        val t = m.clock.toFloat()
        val calmly = m.idle.toFloat()
        val wave = m.since < 1.6f
        for (j in 0 until threads) {
            val u = j / (threads - 1f)
            val v = 2 * u - 1
            thread.rewind()
            for (q in 0..steps) {
                val f = q / steps.toFloat()
                val held = sin(PI.toFloat() * f).coerceAtLeast(0f).pow(1.6f) // both ends are tied
                val out = abs(f - 0.5f)
                val rest = radius * (0.07f * sin(f * 7 + calmly * 0.9f + u * 1.5f) + 0.06f * v)
                val live = if (on == 0f) 0f else radius * (
                    (0.24f + 0.5f * kick) * sin(f * 6.5f + t * 1.7f + u * 2.6f) +
                        0.42f * m.level(out * 1.8f) * sin(f * 13 - t * 2.6f + u * 4) * v +
                        0.28f * v * (0.5f + kick)
                    )
                // The start runs along the threads from the middle to both ends.
                val start = if (wave) exp(-((out - m.since * 0.5f) / 0.06f).pow(2)) * radius * 0.5f * (1 - m.since / 1.6f) * v else 0f
                val y = center.y + held * (mix(rest, live, on) + start)
                if (q == 0) thread.moveTo(0f, y) else thread.lineTo(f * size.width, y)
            }
            val alpha = mix(0.24f, 0.4f + 0.3f * kick, on) * (1.1f - abs(v) * 0.6f)
            drawPath(thread, threadBrush, alpha.coerceAtMost(1f), stroke, blendMode = blend)
        }
    }

    private companion object {
        const val DEG = 180f / PI.toFloat()
        /** How long the light draws in before the burst. */
        const val DIP_S = 0.18f
        const val RINGS = 8
        const val SKY = 46
        /** The small stars around the big one: x, y, phase, pace. */
        val sky = java.util.Random(5).let { r -> FloatArray(SKY * 4) { if (it % 4 == 3) 0.4f + r.nextFloat() else r.nextFloat() } }

        fun out(p: Float) = (1 - p.coerceIn(0f, 1f)).let { 1 - it * it * it }
        fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
    }
}

// ---- The star beside the track that plays ----

private val starShape = Path().apply {
    val near = 0.13f // how far the sides between the points are drawn in
    moveTo(0f, -1f)
    quadraticTo(near, -near, 1f, 0f)
    quadraticTo(near, near, 0f, 1f)
    quadraticTo(-near, near, -1f, 0f)
    quadraticTo(-near, -near, 0f, -1f)
    close()
}

/** The small star: [long] and [short] are how far its two sets of rays reach, 0..1. */
internal fun DrawScope.smallStar(color: Color, long: Float, short: Float) {
    val r = size.minDimension / 2
    drawCircle(color.copy(alpha = color.alpha * 0.22f * long), r * 0.62f * long, center)
    fun star(reach: Float, turned: Float) = withTransform({
        translate(center.x, center.y)
        rotate(turned, Offset.Zero)
        scale(r * reach, r * reach, Offset.Zero)
    }) { drawPath(starShape, color) }
    star(0.6f + 0.4f * long, 0f)
    star(0.3f + 0.3f * short, 45f)
}

// ---- The looks in settings ----

/** Made-up music for the pictures in settings: a beat, and the rest rolling over it. */
internal fun demoLevel(t: Double, band: Int): Float {
    val x = band / (WAVE_BANDS - 1f)
    val beat = (t / 0.62) % 1.0
    val off = (beat + 0.5) % 1.0
    val roll = 0.5 + 0.5 * sin(t * (2.1 + band * 0.37) + band * 1.9)
    return (0.1 + (1 - x) * 0.75 * exp(-5 * beat) + x * 0.55 * exp(-8 * off) + 0.34 * roll).toFloat().coerceIn(0f, 1f)
}

/** A [look] shown with made-up music: it plays, rests for a moment and starts again. Still unless [live]. */
@Composable
internal fun WaveDemo(look: WaveLook, live: Boolean, accent: Color, light: Boolean, disc: Color, lite: Boolean, modifier: Modifier = Modifier) {
    val art = remember(lite) { WaveArt(lite) }
    var t by remember(look) { mutableStateOf(0.0) }
    val motion = remember(look) {
        // The picture stands in the middle of a beat from the first frame.
        WaveMotion(false).also { m -> repeat(150) { t += 1 / 60.0; m.step(1 / 60f, true) { demoLevel(t, it) } } }
    }
    var frame by remember { mutableLongStateOf(0L) }
    LaunchedEffect(look, live) {
        var last = 0L
        while (live) withInfiniteAnimationFrameNanos { now ->
            val dt = if (last == 0L) 0f else ((now - last) / 1e9f).coerceAtMost(0.1f)
            last = now
            t += dt.toDouble()
            motion.step(dt, t % DEMO_LOOP_S < DEMO_PLAYS_S) { demoLevel(t, it) }
            frame = now
        }
    }
    Canvas(modifier.clipToBounds()) {
        @Suppress("UNUSED_EXPRESSION") frame // redraw every frame
        with(art) { draw(look, motion, accent, light, disc) }
    }
}

private const val DEMO_LOOP_S = 10.0
private const val DEMO_PLAYS_S = 7.5
