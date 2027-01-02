package dev.echo.player.ui

import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.echo.player.data.Track
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

// Who keeps you company when a track has no words: a cat that listens along, each kind of music in
// its own way. The same file in both Echos, on the phone and on the computer; keep them alike.

/** How the cat takes a track. */
enum class Mood {
    /** Curled up asleep. */
    Sleepy,
    /** In headphones, all ears. */
    Quiet,
    /** In headphones, swaying, with notes rising. */
    Chill,
    /** In dark glasses, nodding hard. */
    Loud,
    /** In a bow tie, conducting. */
    Grand;

    companion object {
        private val opened = ConcurrentHashMap<String, Category>()

        /** [tracks] were found under [category]: the surest sign of what they are. */
        fun learn(category: Category, tracks: List<Track>) = tracks.forEach { opened[it.id] = category }

        fun of(category: Category): Mood = when (category) {
            Category.Sleep -> Sleepy
            Category.Asmr -> Quiet
            Category.Rap, Category.Phonk, Category.Rock, Category.Dance, Category.Workout, Category.Kpop -> Loud
            Category.Classical, Category.Jazz, Category.Screen -> Grand
            else -> Chill
        }

        /** By the category it was opened from, else by what its title says. */
        fun of(track: Track): Mood {
            opened[track.id]?.let { return of(it) }
            val name = "${track.title} ${track.artist}".lowercase()
            return SIGNS.firstOrNull { it.second.containsMatchIn(name) }?.first ?: Chill
        }

        private fun words(list: String) = Regex("(?<!\\p{L})($list)(?!\\p{L})")

        private val SIGNS = listOf(
            Quiet to words("asmr|асмр|whisper(ing|s)?|tapping|triggers?|шёпот|шепот"),
            Sleepy to words("sleep(ing|y)?|lullaby|rain|white noise|insomnia|для сна|сон|дождь|дождя|колыбельная"),
            Loud to words("phonk|фонк|montagem|rap|рэп|drill|trap|rock|рок|metal|punk|techno|hardstyle|hardcore|dubstep|dnb|drum and bass|bass boosted|workout|gym|funk"),
            Grand to words("chopin|mozart|beethoven|bach|vivaldi|debussy|tchaikovsky|nocturne|sonata|symphony|orchestra|concerto|piano|jazz|джаз|soundtrack|ost|score|theme|пианино|фортепиано|саундтрек"),
        )
    }
}

private val Lines = mapOf(
    "en" to "Shh… no words needed here|No words. Just listen closely|No lyrics found, so let's just listen|No words, but what a beat|The music speaks for itself",
    "ru" to "Тсс… здесь слова не нужны|Слов нет, просто прислушайся|Слов не нашлось, просто слушаем|Слов нет, зато как качает|Здесь говорит сама музыка",
    "uk" to "Тсс… тут слова не потрібні|Слів немає, просто прислухайся|Слів не знайшлося, просто слухаємо|Слів немає, зате як качає|Тут говорить сама музика",
    "de" to "Psst… hier braucht es keine Worte|Keine Worte, hör einfach genau hin|Kein Text gefunden, wir hören einfach zu|Kein Text, aber was für ein Beat|Hier spricht die Musik",
    "fr" to "Chut… pas besoin de mots ici|Pas de mots, écoute simplement|Pas de paroles, on écoute, tout simplement|Pas de paroles, mais quel rythme|Ici, c'est la musique qui parle",
    "es" to "Shh… aquí sobran las palabras|Sin palabras, solo escucha|No hay letra, así que solo escuchamos|Sin letra, pero qué ritmo|Aquí habla la música",
    "pt" to "Shh… aqui não é preciso palavras|Sem palavras, apenas escute|Sem letra, então vamos só ouvir|Sem letra, mas que batida|Aqui quem fala é a música",
    "it" to "Shh… qui non servono parole|Niente parole, ascolta e basta|Nessun testo, allora ascoltiamo e basta|Niente testo, ma che ritmo|Qui parla la musica",
    "pl" to "Ciii… tu słowa są zbędne|Bez słów, po prostu się wsłuchaj|Nie ma tekstu, więc po prostu słuchamy|Nie ma słów, ale jaki bit|Tu mówi sama muzyka",
    "tr" to "Şşş… burada söze gerek yok|Söz yok, sadece dinle|Söz bulunamadı, öylece dinliyoruz|Söz yok ama ritim harika|Burada müzik konuşuyor",
    "ja" to "しーっ…ここに言葉はいらない|言葉はなし。耳をすませて|歌詞は見つからず。ただ聴こう|歌詞はなくても、ビートは最高|ここでは音楽が語る",
    "ko" to "쉿… 여기엔 말이 필요 없어요|가사 없이, 귀 기울여 보세요|가사를 찾지 못했어요. 그냥 들어요|가사는 없어도 비트는 최고|여기선 음악이 말해요",
    "zh" to "嘘……这里不需要歌词|没有歌词，静静聆听|没找到歌词，那就安静地听吧|没有歌词，但节奏真带感|这里由音乐来说话",
).mapValues { it.value.split("|") }

internal fun companionLines(language: String): List<String> = Lines[language] ?: Lines.getValue("en")

/** In place of words that weren't found. [note]: something else to say under the cat; [moving]: the music plays and may be seen to. */
@Composable
internal fun Companion(track: Track, moving: Boolean, note: String? = null, modifier: Modifier = Modifier) {
    val mood = remember(track) { Mood.of(track) }
    val clock = remember { CatClock() }
    LaunchedEffect(moving) {
        // With animations removed in the system's settings it only sits there.
        if (currentCoroutineContext()[MotionDurationScale]?.scaleFactor == 0f) return@LaunchedEffect
        var last = 0L
        while (moving || clock.energy > 0f) {
            val now = withInfiniteAnimationFrameNanos { it }
            if (last != 0L) clock.step(((now - last) / 1e9f).coerceIn(0f, 0.05f), moving)
            last = now
            // Small and soft: it does with fewer pictures than the record beside it.
            delay(20)
        }
    }
    val p = Ink.palette
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val side = minOf(maxHeight - 52.dp, maxWidth * 0.6f, 168.dp)
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            if (side >= 56.dp) Spacer(Modifier.size(side).drawBehind { cat(mood, clock.time, clock.energy, CatColors(p)) }.testTag("cat-${mood.name}"))
            Text(
                note ?: companionLines(Lang.current.code)[mood.ordinal],
                color = p.text.copy(alpha = 0.72f),
                fontSize = 17.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 8.dp, start = 16.dp, end = 16.dp).testTag("lyrics-note"),
            )
        }
    }
}

/** Time for the cat; it settles down softly when the music stops. */
private class CatClock {
    var time by mutableFloatStateOf(0.3f)
    var energy by mutableFloatStateOf(0f)
    fun step(dt: Float, moving: Boolean) {
        energy += ((if (moving) 1f else 0f) - energy) * (1 - exp(-dt * 5f))
        if (!moving && energy < 0.01f) energy = 0f
        time += dt * energy
    }
}

/** A cat of the theme: its fur is the text's colour, so it is seen on any page, and its things are the accent's. */
internal class CatColors(p: Palette) {
    val fur = if (p.colored) lerp(p.text, p.accent, 0.14f) else p.text
    val ink = p.background.copy(alpha = 1f)
    val gear = if (p.colored) lerp(p.accent, ink, 0.12f) else lerp(p.text, ink, 0.55f)
    val blush = if (p.colored) lerp(fur, p.accent, 0.55f) else lerp(fur, ink, 0.22f)
}

/** Draws it into the whole size. [energy] 0: sits still; 1: moves with the music. */
internal fun DrawScope.cat(mood: Mood, t: Float, energy: Float, c: CatColors) {
    val a = size.minDimension
    fun at(x: Float, y: Float) = Offset(x * a, y * a)
    fun line(x0: Float, y0: Float, x1: Float, y1: Float, wide: Float, color: Color, alpha: Float = 1f) =
        drawLine(color, at(x0, y0), at(x1, y1), wide * a, StrokeCap.Round, alpha = alpha)
    fun oval(x: Float, y: Float, rx: Float, ry: Float, color: Color, alpha: Float = 1f) =
        drawOval(color, at(x - rx, y - ry), Size(2 * rx * a, 2 * ry * a), alpha)
    fun arc(x: Float, y: Float, r: Float, from: Float, sweep: Float, wide: Float, color: Color, alpha: Float = 1f) =
        drawArc(color, from, sweep, false, at(x - r, y - r), Size(2 * r * a, 2 * r * a), alpha, Stroke(wide * a, cap = StrokeCap.Round))
    fun shape(color: Color, round: Float, build: Path.() -> Unit) {
        val path = Path().apply(build)
        drawPath(path, color, style = Fill)
        if (round > 0f) drawPath(path, color, style = Stroke(round * a, join = StrokeJoin.Round))
    }
    fun wave(period: Float, shift: Float = 0f) = sin((t / period + shift) * 2 * PI.toFloat())
    fun ear(x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float) {
        shape(c.fur, 0.04f) { moveTo(x0 * a, y0 * a); lineTo(x1 * a, y1 * a); lineTo(x2 * a, y2 * a); close() }
        val mx = (x0 + x1 + x2) / 3
        val my = (y0 + y1 + y2) / 3
        fun inX(x: Float) = (mx + (x - mx) * 0.5f) * a
        fun inY(y: Float) = (my + (y - my) * 0.5f) * a
        shape(c.blush, 0.015f) { moveTo(inX(x0), inY(y0)); lineTo(inX(x1), inY(y1)); lineTo(inX(x2), inY(y2)); close() }
    }
    fun mouth(x: Float, y: Float) {
        shape(c.ink, 0.012f) { moveTo((x - 0.014f) * a, (y - 0.012f) * a); lineTo((x + 0.014f) * a, (y - 0.012f) * a); lineTo(x * a, (y + 0.004f) * a); close() }
        arc(x - 0.022f, y + 0.012f, 0.022f, 10f, 150f, 0.011f, c.ink)
        arc(x + 0.022f, y + 0.012f, 0.022f, 20f, 150f, 0.011f, c.ink)
    }
    /** Small things that rise from ([x], [y]) one after another and fade. */
    fun rising(x: Float, y: Float, count: Int, seconds: Float, draw: (Float, Float, Float, Float) -> Unit) {
        for (n in 0 until count) {
            val way = (t / seconds + n.toFloat() / count) % 1f
            val seen = sin(way * PI.toFloat()).pow(0.8f) * (0.35f + 0.65f * energy)
            draw(x + 0.05f * sin(way * 7f + n * 2f) + way * 0.06f, y - 0.30f * way, 0.7f + 0.5f * way, seen)
        }
    }

    if (mood == Mood.Sleepy) {
        val breath = wave(3.6f) * (0.3f + 0.7f * energy)
        oval(0.52f, 0.76f - 0.008f * breath, 0.35f, 0.18f + 0.008f * breath, c.fur)
        withTransform({ translate(0f, 0.006f * a * breath) }) {
            ear(0.16f, 0.60f, 0.14f, 0.42f, 0.28f, 0.52f)
            ear(0.38f, 0.52f, 0.51f, 0.42f, 0.50f, 0.60f)
            oval(0.33f, 0.66f, 0.21f, 0.165f, c.ink, 0.16f)
            oval(0.33f, 0.655f, 0.205f, 0.16f, c.fur)
            arc(0.25f, 0.645f, 0.032f, 15f, 150f, 0.014f, c.ink)
            arc(0.41f, 0.645f, 0.032f, 15f, 150f, 0.014f, c.ink)
            oval(0.195f, 0.705f, 0.028f, 0.018f, c.blush)
            oval(0.465f, 0.705f, 0.028f, 0.018f, c.blush)
            mouth(0.33f, 0.70f)
        }
        // The tail lies round the paws, and its tip stirs in a dream.
        val stir = 0.02f * wave(2.4f) * energy
        val tail = Path().apply {
            moveTo(0.84f * a, 0.80f * a)
            cubicTo(0.90f * a, 0.96f * a, 0.62f * a, 0.95f * a, 0.46f * a, (0.90f - stir) * a)
        }
        drawPath(tail, c.ink, 0.16f, Stroke(0.098f * a, cap = StrokeCap.Round))
        drawPath(tail, c.fur, style = Stroke(0.075f * a, cap = StrokeCap.Round))
        rising(0.56f, 0.44f, 3, 4.2f) { x, y, big, seen ->
            val s = 0.032f * big
            line(x - s, y - s, x + s, y - s, 0.014f, c.gear, seen)
            line(x + s, y - s, x - s, y + s, 0.014f, c.gear, seen)
            line(x - s, y + s, x + s, y + s, 0.014f, c.gear, seen)
        }
        return
    }

    val pace = when (mood) { Mood.Loud -> 0.48f; Mood.Chill -> 1.9f; Mood.Grand -> 2.6f; else -> 3.4f }
    // Down hard on the beat and up again, or a slow sway from side to side.
    val hit = if (mood == Mood.Loud) (1 - (t / pace) % 1f).pow(2) else 0f
    val nod = (if (mood == Mood.Loud) 0.045f * hit else 0.008f * wave(pace / 2)) * energy
    val tilt = when (mood) { Mood.Loud -> 2.5f * wave(pace * 4); Mood.Chill -> 6f * wave(pace); Mood.Grand -> 4f * wave(pace, 0.1f); else -> 3f * wave(pace * 1.6f) } * energy

    val sway = 0.05f * wave(if (mood == Mood.Loud) pace * 2 else pace * 1.3f) * energy
    drawPath(
        Path().apply {
            moveTo(0.64f * a, 0.88f * a)
            cubicTo(0.96f * a, 0.94f * a, (0.94f + sway) * a, 0.70f * a, (0.84f + sway * 1.6f) * a, 0.60f * a)
        },
        c.fur, style = Stroke(0.07f * a, cap = StrokeCap.Round),
    )
    shape(c.fur, 0f) {
        moveTo(0.29f * a, 0.90f * a)
        cubicTo(0.25f * a, 0.68f * a, 0.36f * a, 0.50f * a, 0.50f * a, 0.50f * a)
        cubicTo(0.64f * a, 0.50f * a, 0.75f * a, 0.68f * a, 0.71f * a, 0.90f * a)
        cubicTo(0.70f * a, 0.97f * a, 0.30f * a, 0.97f * a, 0.29f * a, 0.90f * a)
        close()
    }
    line(0.44f, 0.90f, 0.44f, 0.935f, 0.011f, c.ink, 0.45f)
    line(0.56f, 0.90f, 0.56f, 0.935f, 0.011f, c.ink, 0.45f)

    if (mood == Mood.Grand) {
        val lift = wave(pace / 2) * energy
        val x = 0.20f + 0.03f * wave(pace) * energy
        val y = 0.60f + 0.05f * lift
        line(x, y, x - 0.07f, y - 0.20f, 0.014f, c.gear)
        line(0.36f, 0.70f, x, y, 0.085f, c.fur)
    }

    withTransform({
        translate(0f, nod * a)
        rotate(tilt, at(0.5f, 0.54f))
    }) {
        val twitch = if (mood == Mood.Quiet && (t % 2.9f) < 0.22f) 0.02f * energy else 0f
        ear(0.28f, 0.30f, 0.27f - twitch, 0.09f + twitch, 0.44f, 0.20f)
        ear(0.56f, 0.20f, 0.73f, 0.09f, 0.72f, 0.30f)
        // A thin shade parts the head from the body, both being of one colour.
        oval(0.5f, 0.377f, 0.25f, 0.20f, c.ink, 0.16f)
        oval(0.5f, 0.365f, 0.25f, 0.195f, c.fur)
        for (side in listOf(-1, 1)) for (k in 0..1) {
            line(0.5f + side * 0.235f, 0.405f + k * 0.03f, 0.5f + side * 0.315f, 0.395f + k * 0.045f, 0.008f, c.fur, 0.7f)
        }
        oval(0.345f, 0.43f, 0.032f, 0.02f, c.blush)
        oval(0.655f, 0.43f, 0.032f, 0.02f, c.blush)
        mouth(0.5f, 0.425f)
        when (mood) {
            Mood.Loud -> {
                for (x in listOf(0.315f, 0.515f)) drawRoundRect(c.ink, at(x, 0.315f), Size(0.17f * a, 0.085f * a), CornerRadius(0.03f * a))
                line(0.32f, 0.325f, 0.68f, 0.325f, 0.018f, c.ink)
                line(0.35f, 0.365f, 0.375f, 0.34f, 0.011f, c.fur, 0.6f)
                line(0.55f, 0.365f, 0.575f, 0.34f, 0.011f, c.fur, 0.6f)
            }
            Mood.Quiet -> {
                val look = 0.012f * wave(5.2f) * energy
                if ((t % 3.7f) < 0.15f) {
                    line(0.37f, 0.36f, 0.43f, 0.36f, 0.014f, c.ink)
                    line(0.57f, 0.36f, 0.63f, 0.36f, 0.014f, c.ink)
                } else for (x in listOf(0.40f, 0.60f)) {
                    oval(x, 0.355f, 0.033f, 0.039f, c.ink)
                    oval(x + 0.010f + look, 0.342f, 0.011f, 0.011f, c.fur)
                }
            }
            // Eyes closed with pleasure.
            else -> for (x in listOf(0.40f, 0.60f)) arc(x, 0.372f, 0.034f, 200f, 140f, 0.015f, c.ink)
        }
        if (mood == Mood.Quiet || mood == Mood.Chill) {
            drawArc(c.gear, 192f, 156f, false, at(0.245f, 0.125f), Size(0.51f * a, 0.50f * a), style = Stroke(0.03f * a, cap = StrokeCap.Round))
            for (x in listOf(0.205f, 0.715f)) drawRoundRect(c.gear, at(x, 0.30f), Size(0.08f * a, 0.15f * a), CornerRadius(0.035f * a))
        }
    }

    when (mood) {
        Mood.Grand -> for (side in listOf(-1, 1)) shape(c.gear, 0.018f) {
            moveTo(0.5f * a, 0.60f * a); lineTo((0.5f + side * 0.075f) * a, 0.568f * a); lineTo((0.5f + side * 0.075f) * a, 0.632f * a); close()
        }
        Mood.Chill -> rising(0.84f, 0.44f, 3, 3.8f) { x, y, big, seen ->
            oval(x, y, 0.022f * big, 0.017f * big, c.gear, seen)
            line(x + 0.019f * big, y, x + 0.019f * big, y - 0.075f * big, 0.010f, c.gear, seen)
            line(x + 0.019f * big, y - 0.075f * big, x + 0.05f * big, y - 0.055f * big, 0.013f, c.gear, seen)
        }
        // It hears the faintest sound: rings close in on its ears.
        Mood.Quiet -> for (n in 0..2) {
            val way = 1 - (t / 2.7f + n / 3f) % 1f
            val seen = sin(way * PI.toFloat()) * 0.7f * (0.35f + 0.65f * energy)
            arc(0.22f, 0.37f, 0.06f + 0.14f * way, 150f, 60f, 0.011f, c.gear, seen)
            arc(0.78f, 0.37f, 0.06f + 0.14f * way, -30f, 60f, 0.011f, c.gear, seen)
        }
        Mood.Loud -> for (side in listOf(-1, 1)) for (k in -1..1) {
            val x = 0.5f + side * (0.36f + 0.03f * (1 - hit))
            line(x, 0.36f + k * 0.08f, x + side * 0.06f, 0.36f + k * 0.11f, 0.016f, c.gear, hit * energy)
        }
        else -> Unit
    }
}
