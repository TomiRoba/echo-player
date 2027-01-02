package dev.echo.player.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

// The time bar is a string. The same file in both Echos, on the phone and on the computer; keep them alike.

/**
 * The track's time as a string stretched between its start and its end. The finger pulls it aside and
 * it leans after the hand; let go, it rings and comes to rest. Left alone it is straight, and while
 * the music plays comets race along what was played and burst where the song is.
 *
 * Read only while drawing: a frame redraws the string and nothing recomposes.
 */
internal class BarString {
    private var frame by mutableIntStateOf(0)
    /** 0 at rest, 1 pulled all the way. */
    private var pull = 0f
    /** Which way the hand goes: -1 back, 1 forward. */
    private var lean = 0f
    /** Where it is held, 0..1 along. */
    private var at = 0.5f
    /** How much of the comets there is. */
    private var flow = 0f
    /** Where the comets are in their turn, 0..1. */
    private var turn = 0f
    /** How long the played part is, in dp. */
    private var span = 0f
    private var loud = 0f
    private var plucked = 0.5f
    private var since = 0f
    private var drawn: Float? = null

    /** Nothing in it moves: no frames are needed until something happens. */
    val still: Boolean get() = pull < STILL && loud < STILL && flow < STILL

    /** Strikes it at [place]; [force] 1 is a full pull let go. */
    fun pluck(place: Float, force: Float) {
        // Struck at its very end a string wouldn't sound.
        plucked = place.coerceIn(0.12f, 0.88f)
        loud = force
        since = 0f
    }

    /** One step of [dt] seconds. [held]: where the finger holds it; [flowing]: whether the comets fly. */
    fun step(dt: Float, held: Float?, flowing: Boolean) {
        if (held != null) {
            if (pull < STILL) at = held
            val speed = if (dt > 0f) (held - at) / dt else 0f
            lean += ((speed * 2.2f).coerceIn(-1f, 1f) - lean) * ease(dt, 9f)
            at = held
            loud = 0f
        } else {
            lean -= lean * ease(dt, 9f)
        }
        pull += ((if (held != null) 1f else 0f) - pull) * ease(dt, if (held != null) 16f else 24f)
        flow += ((if (flowing) 1f else 0f) - flow) * ease(dt, 3f)
        if (held == null && pull < STILL) pull = 0f
        if (!flowing && flow < STILL) flow = 0f
        since += dt
        if (loud * exp(-since * DAMPING) < STILL) loud = 0f
        // A long way takes a little longer, but not as much as it is longer.
        turn = (turn + dt / (TURN + span / 700f)) % 1f
        // Held without moving it is drawn already.
        if (held == null || flow > 0f || held != drawn || pull < 0.99f || abs(lean) > STILL) frame++
        drawn = held
    }

    /** How far comet [n] is on its way to where the song is, speeding up; 1 once it is there. */
    fun flight(n: Int): Float {
        val u = ((turn + n.toFloat() / COMETS) % 1f / FLIGHT).coerceAtMost(1f)
        return u * (0.45f + 0.55f * u)
    }

    /** How far its burst is, 0..1. */
    private fun burst(n: Int) = (((turn + n.toFloat() / COMETS) % 1f - FLIGHT) / (1f - FLIGHT)).coerceIn(0f, 1f)

    /** How far from the straight line it is at [x] (0..1), in dp; [length] is the whole string's. */
    fun offset(x: Float, length: Float, lift: Float): Float {
        // The ends are tied.
        val tied = (minOf(x, 1 - x) * length / END).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
        if (tied == 0f) return 0f
        var y = 0f
        if (pull > 0f) {
            val far = (x - at) * length
            // Steeper in front of the hand, trailing behind it.
            val wide = WIDTH * (1f - 0.6f * lean * (if (far > 0) 1f else -1f)).coerceAtLeast(0.35f)
            // Near its tied end a string gives less.
            val give = (minOf(at, 1 - at) * length / (WIDTH * 1.7f)).coerceIn(0.2f, 1f)
            y += lift * give * pull * exp(-(far / wide) * (far / wide))
        }
        if (loud > 0f) {
            for (n in 1..3) {
                val turn = n * PI.toFloat()
                y -= lift * loud * 1.1f * exp(-since * (DAMPING + 1.1f * (n - 1))) * sin(turn * plucked) * sin(turn * x) / (n * sqrtOf(n)) * sin(since * PITCH * n)
            }
        }
        return y * tied
    }

    /**
     * Draws it. [point] gives the place on the screen: along the string (0..1) and aside from it (px).
     * [from]: where the song was when the finger took the string, left as a mark to come back to.
     */
    fun DrawScope.string(
        head: Float,
        length: Float,
        lift: Float,
        thickness: Float,
        bead: Float,
        rest: Color,
        played: Color,
        from: Float?,
        path: Path,
        point: (Float, Float) -> Offset,
    ) {
        frame // redrawn with every step
        val long = length / density
        val stroke = Stroke(thickness * density, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val glow = Stroke(thickness * 2.4f * density, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun stretch(a: Float, b: Float, paint: Brush, stroke: Stroke) {
            if (b <= a) return
            val steps = ((b - a) * long / STEP).roundToInt().coerceIn(2, 220)
            path.rewind()
            for (i in 0..steps) {
                val x = a + (b - a) * i / steps
                val p = point(x, offset(x, long, lift) * density)
                if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
            }
            drawPath(path, paint, style = stroke)
        }
        fun comet(back: Float, front: Float, strength: Float, glows: Boolean) {
            if ((front - back) * long < 2f) return
            val light = played.copy(alpha = played.alpha * strength)
            val none = played.copy(alpha = 0f)
            val start = point(back, 0f)
            val end = point(front, 0f)
            if (glows) stretch(back, front, Brush.linearGradient(listOf(none, light.copy(alpha = light.alpha * 0.3f)), start, end), glow)
            stretch(back, front, Brush.linearGradient(listOf(none, light), start, end), stroke)
        }
        fun stretch(a: Float, b: Float, color: Color) = stretch(a, b, SolidColor(color), stroke)
        stretch(0f, 1f, rest)
        span = head * long
        // What was played is a shade quieter: the comets bring its full light with them.
        stretch(0f, head, played.copy(alpha = played.alpha * (1f - QUIET * flow)))
        if (flow > 0f) for (n in 0 until COMETS) {
            val flight = flight(n)
            if (flight < 1f) {
                // The faster it goes, the longer its tail.
                val tail = TAIL * (0.3f + 0.7f * flight) / long
                val front = head * flight
                comet((front - tail).coerceAtLeast(0f), front, flow * (flight * 5f).coerceAtMost(1f), true)
                // What the last burst sent on runs out towards the end: there is movement from the first second.
                val on = head + (1 - head) * flight
                comet((on - tail * 0.7f).coerceAtLeast(head), on, 0.5f * flow * (1 - flight), false)
            } else {
                // It strikes the place where the song is: a ring opens, and sparks fly on ahead.
                val burst = burst(n)
                val fade = (1 - burst) * (1 - burst) * flow
                val out = 1 - (1 - burst) * (1 - burst)
                val middle = point(head, offset(head, long, lift) * density)
                drawCircle(played, (thickness * 0.5f + bead * 0.5f + 9f * out) * density, middle, alpha = 0.34f * fade)
                for (s in SPARKS.indices) {
                    val x = head + SPARKS[s] * out / long
                    if (x < 1f) drawCircle(played, 1.3f * density, point(x, (if (s % 2 == 0) 1 else -1) * (1.5f + s) * out * density), alpha = 0.9f * fade)
                }
            }
        }
        if (from != null && abs(from - head) * long > 6f) {
            drawCircle(played, (thickness * 0.5f + 1.6f) * density, point(from, offset(from, long, lift) * density), alpha = 0.55f)
        }
        if (bead > 0f) drawCircle(played, bead * density, point(head, offset(head, long, lift) * density))
    }

    private fun sqrtOf(n: Int) = kotlin.math.sqrt(n.toFloat())

    private fun ease(dt: Float, rate: Float) = 1f - exp(-dt * rate)

    companion object {
        const val COMETS = 2
        private const val STILL = 0.004f
        private const val DAMPING = 4.2f
        /** Radians a second of the lowest tone. */
        private const val PITCH = 24f
        /** In dp: the pulled part to each side, a comet's tail, the tied ends, one step of the line. */
        private const val WIDTH = 54f
        private const val TAIL = 120f
        private const val END = 22f
        private const val STEP = 3.5f
        /** Seconds of one turn, the part of it that is flight, and how much quieter the line is without the light. */
        private const val TURN = 1.15f
        private const val FLIGHT = 0.68f
        private const val QUIET = 0.42f
        /** How far ahead the sparks fly, in dp. */
        private val SPARKS = floatArrayOf(13f, 22f, 31f, 18f)
    }
}
