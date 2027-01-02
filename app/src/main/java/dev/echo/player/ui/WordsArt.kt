package dev.echo.player.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

// What happens behind the words of a song: each theme has its own, and every new line sets it in motion.
// Drawn over the theme's living background. The same file in both Echos, on the phone and on the
// computer; keep them alike. Who shows it and when is in Scenery.kt.

/** Follows the lines of the song, so the pictures only have to ask how far things have come. */
internal class WordsBeat {
    /** The line sung now, counted from 0; it picks where things happen. */
    var line = 0
        private set
    /** Seconds since that line began. */
    var since = LONG
        private set
    /** Goes up by about one with every line, smoothly: what turns and drifts is pushed on by the words. */
    var push = 0f
        private set
    private var last = Float.NaN

    /** 1 as a line begins, gone in a second and a half. */
    val hit: Float get() = exp(-since * 2.2f)

    fun step(t: Float, now: Int) {
        val dt = if (last.isNaN()) 0f else (t - last).coerceIn(0f, 0.1f)
        last = t
        if (now >= 0 && now != line) {
            line = now
            since = 0f
        } else {
            since = (since + dt).coerceAtMost(LONG)
        }
        push += dt * (0.12f + 1.9f * hit)
    }

    private companion object {
        const val LONG = 100f
    }
}

/** One picture behind the words. It keeps what it draws with. */
internal abstract class WordsArt(protected val p: Palette, protected val kit: SceneKit) {
    abstract fun DrawScope.paint(t: Float, beat: WordsBeat)
}

/** Every theme has one, the plain ones too. */
internal fun wordsArtOf(mode: ThemeMode, palette: Palette, kit: SceneKit): WordsArt = when (mode) {
    ThemeMode.Forest -> FireflyRibbon(palette, kit)
    ThemeMode.Night -> Constellations(palette, kit)
    ThemeMode.Aurora -> Pillars(palette, kit)
    ThemeMode.Ember -> Bursts(palette, kit)
    ThemeMode.Ocean -> Ripples(palette, kit)
    ThemeMode.Latte -> Stirring(palette, kit)
    ThemeMode.Sakura -> Wreath(palette, kit)
    ThemeMode.Dark, ThemeMode.Light, ThemeMode.System -> Grooves(palette, kit)
}

private const val TAU = (2 * PI).toFloat()

/** Forest: the fireflies gather into a ribbon that winds across, and every line runs along it as light. */
private class FireflyRibbon(p: Palette, kit: SceneKit) : WordsArt(p, kit) {
    private val glow = Light(p.accent, kit)
    private val body = lerp(p.accent, Color.White, 0.5f)
    private val flies = motes(44, 81)

    override fun DrawScope.paint(t: Float, beat: WordsBeat) {
        val front = beat.since * 0.75f
        for (i in flies.indices) {
            val f = flies[i]
            val u = wrap(f.x + 0.10f * beat.push * (0.8f + 0.4f * f.pace))
            val a = u * 5.5f + 0.5f * t + 0.25f * beat.push
            val x = (u * 1.1f - 0.05f) * size.width + 9f * density * sin(t * (0.8f + f.pace) + f.phase * TAU)
            val y = (0.5f + 0.24f * sin(a) + 0.07f * sin(a * 2.3f + 1f) + 0.09f * (f.y - 0.5f)) * size.height
            val wave = exp(-((u - front) * 7f).pow(2))
            val lit = (0.20f + 0.14f * sin(t * (1.4f + f.pace) + f.phase * TAU) + 0.75f * wave).coerceIn(0f, 1f) * breath(u, 0.1f)
            val r = (1.1f + 1.2f * f.size) * density
            glow(glow, x, y, r * (8f + 5f * wave), 0.34f * lit)
            drawCircle(body, r, Offset(x, y), alpha = 0.8f * lit)
        }
    }
}

/** Night: every line joins a few stars into a constellation, drawn star by star, and the last one melts away. */
private class Constellations(p: Palette, kit: SceneKit) : WordsArt(p, kit) {
    private val glow = Light(p.accent, kit)
    private val points = FloatArray(STARS * 2)

    override fun DrawScope.paint(t: Float, beat: WordsBeat) {
        figure(beat.line - 1, 1f, (1f - beat.since / 1.6f).coerceIn(0f, 1f), t)
        figure(beat.line, (beat.since / 2.2f).coerceIn(0f, 1f), 1f, t)
    }

    private fun DrawScope.figure(n: Int, drawn: Float, there: Float, t: Float) {
        if (n < 0 || there <= 0f) return
        val r = Random(n * 7919 + 13)
        val side = minOf(size.width, size.height) * 0.62f
        // From one side to the other, so two figures in a row don't lie over each other.
        val cx = (if (n % 2 == 0) 0.30f else 0.70f) + 0.1f * (r.nextFloat() - 0.5f)
        val cy = 0.24f + 0.5f * r.nextFloat()
        val tilt = (r.nextFloat() - 0.5f) * 0.8f
        for (i in 0 until STARS) {
            val along = i / (STARS - 1f) - 0.5f
            val off = (r.nextFloat() - 0.5f) * 0.55f
            points[2 * i] = cx * size.width + side * (along * cos(tilt) - off * sin(tilt)) + 2f * density * sin(t * 0.4f + i)
            points[2 * i + 1] = cy * size.height + side * (along * sin(tilt) + off * cos(tilt)) + 2f * density * cos(t * 0.35f + i)
        }
        val reached = drawn * (STARS - 1)
        for (i in 0 until STARS) {
            val at = Offset(points[2 * i], points[2 * i + 1])
            val on = (reached - i + 0.35f).coerceIn(0f, 1f) * there
            if (i < STARS - 1) {
                val k = (reached - i).coerceIn(0f, 1f)
                val to = Offset(points[2 * i + 2], points[2 * i + 3])
                if (k > 0f) drawLine(p.accent, at, at + (to - at) * k, 1.1f * density, StrokeCap.Round, alpha = 0.34f * there)
            }
            val twinkle = 0.75f + 0.25f * sin(t * 2f + i * 1.7f)
            glow(glow, at.x, at.y, 15f * density, 0.5f * on * twinkle)
            drawCircle(p.text, 1.9f * density, at, alpha = 0.8f * on * twinkle)
        }
    }

    private companion object {
        const val STARS = 7
    }
}

/** Aurora: pillars of light stand in a row, and every line passes through them like a hand over strings. */
private class Pillars(p: Palette, kit: SceneKit) : WordsArt(p, kit) {
    private val tones = listOf(Light(p.accent, kit), Light(Color(0xFF37C9D8), kit), Light(Color(0xFF7C6BFF), kit))

    override fun DrawScope.paint(t: Float, beat: WordsBeat) {
        val count = (size.width / (62f * density)).toInt().coerceIn(6, 16)
        // Every other line comes from the other side.
        val front = (beat.since * 1.1f).let { if (beat.line % 2 == 0) it else 1f - it }
        for (i in 0 until count) {
            val u = (i + 0.5f) / count
            val wave = exp(-((u - front) * 5f).pow(2)) * (1f - beat.since * 0.4f).coerceAtLeast(0f)
            val x = (u + 0.012f * sin(t * 0.5f + i * 1.3f)) * size.width
            val tall = size.height * (0.24f + 0.06f * sin(t * 0.7f + i * 2.1f) + 0.13f * wave)
            val wide = size.width / count * 0.72f
            val y = size.height * (0.60f + 0.05f * sin(t * 0.33f + i * 0.8f))
            glow(tones[i % tones.size], x, y, wide, 0.07f + 0.03f * sin(t * 0.9f + i * 1.9f) + 0.17f * wave, flat = tall / wide)
        }
    }
}

/** Amber: every line stirs the fire, and a sheaf of sparks flies up, arcs over and goes out. */
private class Bursts(p: Palette, kit: SceneKit) : WordsArt(p, kit) {
    private val fire = Light(Color(0xFFFF7A2E), kit)
    private val sparks = motes(40, 91)

    override fun DrawScope.paint(t: Float, beat: WordsBeat) {
        val from = 0.2f + 0.6f * wrap(beat.line * 0.618f + 0.1f)
        glow(fire, from * size.width, size.height * 1.04f, size.minDimension * 0.5f, 0.05f + 0.26f * beat.hit, flat = 0.7f)
        for (i in sparks.indices) {
            val s = sparks[i]
            val life = beat.since / (1.5f + 1.5f * s.pace)
            if (life >= 1f) continue
            // Thrown up fast, slowed by the air, falling a little at the end.
            val up = (1f - (1f - life).pow(2.4f)) * (0.35f + 0.6f * s.y) - 0.10f * life * life
            val x = (from + (wrap(s.x + beat.line * 0.37f) - 0.5f) * (0.10f + 0.62f * life)) * size.width + 7f * density * sin(t * 2.4f + s.phase * TAU)
            val y = size.height * (1.02f - up)
            val a = breath(life, 0.12f) * (1f - life * 0.5f) * (0.75f + 0.25f * sin(t * 9f + s.phase * TAU))
            val r = (0.9f + 1.5f * s.size) * density * (1f - 0.5f * life)
            glow(fire, x, y, r * 7f, 0.32f * a)
            drawCircle(lerp(Young, Old, life), r, Offset(x, y), alpha = 0.9f * a)
        }
    }

    private companion object {
        val Young = Color(0xFFFFE0B0)
        val Old = Color(0xFFFF7A2E)
    }
}

/** Ocean: every line falls into the water as a drop, its rings spread, and bubbles go up past them. */
private class Ripples(p: Palette, kit: SceneKit) : WordsArt(p, kit) {
    private val tone = lerp(p.accent, Color.White, 0.25f)
    private val bubbles = motes(26, 101)

    override fun DrawScope.paint(t: Float, beat: WordsBeat) {
        for (back in 0..1) {
            val n = beat.line - back
            // The one before is still spreading when the next one falls.
            val since = if (back == 0) beat.since else beat.since + 2.5f
            if (n < 0) continue
            val center = Offset((0.18f + 0.64f * wrap(n * 0.618f)) * size.width, (0.24f + 0.56f * wrap(n * 0.381f + 0.3f)) * size.height)
            for (k in 0 until 4) {
                val life = (since - 0.28f * k) / 4.2f
                if (life <= 0f || life >= 1f) continue
                val r = size.minDimension * 0.75f * (1f - (1f - life).pow(1.7f)) + 2f * density
                val a = (1f - life).pow(1.6f) * (life * 12f).coerceAtMost(1f) * 0.42f
                drawOval(tone, Offset(center.x - r, center.y - r * 0.42f), Size(2 * r, 0.84f * r), a, Stroke((2.4f - 1.4f * life) * density))
            }
        }
        for (b in bubbles) {
            val turns = 0.055f * t * (0.7f + 0.8f * b.pace) + 0.07f * beat.push + b.phase
            val life = wrap(turns)
            val x = b.x * size.width + 10f * density * sin(t * (0.7f + 0.6f * b.pace) + b.y * TAU)
            val r = (2f + 5.5f * b.size * b.size) * density * (0.7f + 0.4f * life)
            val at = Offset(x, (1.04f - 1.1f * life) * size.height)
            val a = breath(life, 0.15f)
            drawCircle(tone, r, at, alpha = 0.34f * a, style = Stroke(1.1f * density))
            drawCircle(Color.White, r * 0.22f, at + Offset(-r * 0.38f, -r * 0.38f), alpha = 0.8f * a)
        }
    }
}

/** Latte: cream in a cup seen from above; every line is one more turn of the spoon. */
private class Stirring(p: Palette, kit: SceneKit) : WordsArt(p, kit) {
    private val cream = Light(Color(0xFFFFFAF2), kit)
    private val coffee = Light(Color(0xFFC08A55), kit)

    override fun DrawScope.paint(t: Float, beat: WordsBeat) {
        val center = Offset(size.width * 0.5f, size.height * 0.52f)
        val reach = maxOf(size.width, size.height) * 0.52f
        val turn = beat.push * 0.55f + t * 0.04f
        for (arm in 0 until 4) {
            val light = if (arm % 2 == 0) cream else coffee
            for (i in 0 until PUFFS) {
                val u = (i + 0.6f) / PUFFS
                // Farther out it lags behind: that is what makes the swirl.
                val a = arm * TAU / 4 + turn * (1.5f - 0.7f * u) - u * 3.6f
                val r = reach * u
                val puff = reach * (0.06f + 0.10f * u) * (1f + 0.12f * sin(t * 0.8f + i + arm))
                glow(light, center.x + r * cos(a), center.y + r * 0.86f * sin(a), puff, (if (arm % 2 == 0) 0.34f else 0.13f) * breath(u, 0.3f) * (0.8f + 0.35f * beat.hit))
            }
        }
    }

    private companion object {
        const val PUFFS = 13
    }
}

/** Sakura: the petals around the words are caught by a breeze into a wreath, and every line blows it round. */
private class Wreath(p: Palette, kit: SceneKit) : WordsArt(p, kit) {
    private val blossom = Light(Color(0xFFFF9DBB), kit)
    private val petals = motes(34, 111)
    private val petal = sakuraPetal()

    override fun DrawScope.paint(t: Float, beat: WordsBeat) {
        val center = Offset(size.width * 0.5f, size.height * 0.5f)
        glow(blossom, center.x, center.y, size.minDimension * 0.6f, 0.05f + 0.13f * beat.hit)
        for (i in petals.indices) {
            val s = petals[i]
            val a = s.phase * TAU + beat.push * (0.55f + 0.35f * s.pace)
            // The gust opens the wreath, and it draws together again.
            val wide = 0.34f + 0.15f * s.size + 0.05f * sin(t * 0.6f + s.y * TAU) + 0.07f * beat.hit * s.pace
            val x = center.x + size.width * wide * 1.06f * cos(a)
            val y = center.y + size.height * wide * 0.92f * sin(a) + 8f * density * sin(t * 1.1f + s.x * TAU)
            val over = cos(t * (1.2f + s.pace) + beat.push * 2f + s.x * TAU)
            val side = (9f + 11f * s.size) * density
            withTransform({
                translate(x, y)
                rotate(a * 180f / PI.toFloat() + 90f + 30f * sin(t * 0.9f + s.y * TAU), Offset.Zero)
                scale(side * (0.3f + 0.7f * abs(over)), side, Offset.Zero)
            }) { drawPath(petal, if (over > 0) Front else Back, alpha = 0.36f + 0.24f * s.y) }
        }
    }

    private companion object {
        val Front = Color(0xFFFF9FBC)
        val Back = Color(0xFFF27DA2)
    }
}

/** The plain themes: the grooves of a record in thin light. A glint goes round them, and every line sends a ring outwards. */
private class Grooves(p: Palette, kit: SceneKit) : WordsArt(p, kit) {
    private val quiet = if (p.light) 0.07f else 0.075f

    override fun DrawScope.paint(t: Float, beat: WordsBeat) {
        val center = Offset(size.width * 0.5f, size.height * 0.5f)
        val reach = maxOf(size.width, size.height) * 0.62f
        val front = beat.since * 0.42f
        for (i in 1..RINGS) {
            val u = i / RINGS.toFloat()
            val r = reach * u
            val wave = exp(-((u - front) * 9f).pow(2)) * (1f - front * 0.7f).coerceAtLeast(0f)
            val fade = 1f - 0.6f * u
            val line = Stroke((1f + 0.8f * wave) * density, cap = StrokeCap.Round)
            val box = Size(2 * r, 2 * r)
            val corner = Offset(center.x - r, center.y - r)
            drawCircle(p.text, r, center, alpha = (quiet + 0.17f * wave) * fade, style = line)
            // Each groove's glint goes at its own pace.
            val turn = (beat.push * 26f + t * 5f) * (if (i % 2 == 0) 1f else -0.7f) + i * 47f
            drawArc(p.text, turn, 34f, false, corner, box, 0.20f * fade, line)
            drawArc(p.text, turn + 180f, 20f, false, corner, box, 0.13f * fade, line)
        }
    }

    private companion object {
        const val RINGS = 11
    }
}
