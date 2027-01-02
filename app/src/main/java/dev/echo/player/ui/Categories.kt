package dev.echo.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// What search offers before anything is typed. The same file in both Echos, on the phone and on the
// computer; keep them alike.

/** A card on the search page: [color] is the card's, [queries] are looked up together when it's opened (see [CategoryFeed]). */
enum class Category(color: Long, vararg queries: String) {
    Hits(0xFFE0482F, "The Weeknd Blinding Lights", "Billie Eilish official video", "Bruno Mars official video", "Dua Lipa official video", "Ed Sheeran official video"),
    New(0xFF2F7BE0, "new song 2026 official video", "new music video 2026", "official music video 2026 premiere", "new single 2026 official audio"),
    Pop(0xFFD83A8C, "Sabrina Carpenter official video", "Ariana Grande official video", "Taylor Swift official video", "Harry Styles official video", "pop hits official video"),
    Rap(0xFF5B4BD6, "Kendrick Lamar official video", "Drake official video", "Travis Scott official audio", "Eminem official video", "rap hits official video"),
    Phonk(0xFF7A1FA8, "brazilian phonk", "drift phonk", "phonk slowed", "montagem phonk", "KORDHELL phonk"),
    Slowed(0xFF3C5A9A, "slowed reverb", "ultra slowed reverb", "super slowed", "slowed to perfection"),
    Asmr(0xFF2F8F83, "asmr 10 minutes", "asmr 5 minutes", "fast asmr", "asmr tapping short", "асмр 10 минут"),
    Lofi(0xFFB0693A, "jinsang lofi", "lofi hip hop beat instrumental", "idealism lofi", "Kudasai lofi", "tomppabeats lofi"),
    Dance(0xFF0F8FB0, "Avicii official video", "Calvin Harris official video", "David Guetta official video", "Swedish House Mafia official video", "Alan Walker official video"),
    Rock(0xFFA83232, "Queen official video", "Linkin Park official video", "Nirvana official video", "AC/DC official video", "Imagine Dragons official video"),
    Indie(0xFF6E8B2C, "Arctic Monkeys official video", "Tame Impala official audio", "The Neighbourhood official video", "Cigarettes After Sex", "Wallows official video"),
    Acoustic(0xFF9A6B2F, "acoustic version official", "acoustic session live", "Passenger acoustic", "Bon Iver official video", "unplugged acoustic song"),
    Workout(0xFFD0560F, "NEFFEX official", "workout motivation song", "gym phonk", "Skillet official video", "Eminem Till I Collapse"),
    Sleep(0xFF35408F, "sleep music 10 minutes", "rain sounds 10 minutes", "Brian Eno ambient", "calm piano for sleep short", "deep sleep ambient track"),
    Kpop(0xFFC2479F, "BTS official mv", "BLACKPINK mv", "Stray Kids mv", "NewJeans official mv", "aespa mv"),
    Jazz(0xFF8A5A1E, "Louis Armstrong", "Frank Sinatra", "Ella Fitzgerald", "Chet Baker", "Dave Brubeck"),
    Classical(0xFF4F6470, "Chopin nocturne", "Mozart piano", "Debussy", "Vivaldi four seasons", "Bach prelude"),
    Screen(0xFF1F8A5B, "Hans Zimmer soundtrack", "original game soundtrack", "C418 Minecraft", "movie theme song soundtrack", "Undertale ost");

    internal val color = Color(color)
    internal val queries = queries.toList()
    /** Recordings rather than songs: shown whatever they are called. */
    internal val recordings: Boolean get() = this == Asmr || this == Sleep
}

private val CategoryNames = mapOf(
    "en" to "Categories|Top hits|New music|Pop|Rap & hip-hop|Phonk|Slowed + reverb|ASMR|Lo-fi|Dance & electronic|Rock|Indie|Acoustic|Workout|Sleep|K-pop|Jazz|Classical|Films & games",
    "ru" to "Категории|Хиты|Новинки|Поп|Рэп и хип-хоп|Фонк|Slowed + reverb|АСМР|Лоу-фай|Танцевальная|Рок|Инди|Акустика|Тренировка|Для сна|K-pop|Джаз|Классика|Кино и игры",
    "uk" to "Категорії|Хіти|Новинки|Поп|Реп і хіп-хоп|Фонк|Slowed + reverb|АСМР|Лоу-фай|Танцювальна|Рок|Інді|Акустика|Тренування|Для сну|K-pop|Джаз|Класика|Кіно та ігри",
    "de" to "Kategorien|Top-Hits|Neue Musik|Pop|Rap & Hip-Hop|Phonk|Slowed + Reverb|ASMR|Lo-Fi|Dance & Elektro|Rock|Indie|Akustik|Training|Einschlafen|K-Pop|Jazz|Klassik|Filme & Spiele",
    "fr" to "Catégories|Hits|Nouveautés|Pop|Rap & hip-hop|Phonk|Slowed + reverb|ASMR|Lo-fi|Dance & électro|Rock|Indé|Acoustique|Sport|Sommeil|K-pop|Jazz|Classique|Films & jeux",
    "es" to "Categorías|Éxitos|Novedades|Pop|Rap y hip-hop|Phonk|Slowed + reverb|ASMR|Lo-fi|Dance y electrónica|Rock|Indie|Acústica|Entrenamiento|Para dormir|K-pop|Jazz|Clásica|Cine y juegos",
    "pt" to "Categorias|Sucessos|Novidades|Pop|Rap e hip-hop|Phonk|Slowed + reverb|ASMR|Lo-fi|Dance e eletrônica|Rock|Indie|Acústica|Treino|Para dormir|K-pop|Jazz|Clássica|Filmes e jogos",
    "it" to "Categorie|Successi|Novità|Pop|Rap e hip-hop|Phonk|Slowed + reverb|ASMR|Lo-fi|Dance ed elettronica|Rock|Indie|Acustica|Allenamento|Per dormire|K-pop|Jazz|Classica|Film e giochi",
    "pl" to "Kategorie|Hity|Nowości|Pop|Rap i hip-hop|Phonk|Slowed + reverb|ASMR|Lo-fi|Dance i elektronika|Rock|Indie|Akustyczna|Trening|Do snu|K-pop|Jazz|Klasyczna|Filmy i gry",
    "tr" to "Kategoriler|Hitler|Yeni müzik|Pop|Rap ve hip-hop|Phonk|Slowed + reverb|ASMR|Lo-fi|Dans ve elektronik|Rock|Indie|Akustik|Antrenman|Uyku|K-pop|Caz|Klasik|Film ve oyun",
    "ja" to "カテゴリ|ヒット|新着|ポップ|ラップ・ヒップホップ|フォンク|Slowed + reverb|ASMR|ローファイ|ダンス・エレクトロ|ロック|インディー|アコースティック|ワークアウト|睡眠|K-POP|ジャズ|クラシック|映画・ゲーム",
    "ko" to "카테고리|인기곡|신곡|팝|랩·힙합|퐁크|Slowed + reverb|ASMR|로파이|댄스·일렉트로닉|록|인디|어쿠스틱|운동|수면|K-pop|재즈|클래식|영화·게임",
    "zh" to "分类|热门歌曲|新歌|流行|说唱与嘻哈|Phonk|Slowed + reverb|ASMR|低保真|舞曲与电子|摇滚|独立音乐|原声|健身|助眠|K-pop|爵士|古典|影视与游戏",
).mapValues { it.value.split("|") }

/** The heading and then the names, in the order of [Category]; English for a language without its own. */
internal fun categoryNames(language: String): List<String> = CategoryNames[language] ?: CategoryNames.getValue("en")

fun categoriesTitle(): String = categoryNames(Lang.current.code).first()

fun categoryName(category: Category): String = categoryNames(Lang.current.code)[category.ordinal + 1]

/** A card of the category's colour: its name, and a small sleeve leaning out of the corner. Drawn, not fetched: it's there at once. */
@Composable
internal fun CategoryCard(category: Category, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .fillMaxWidth()
            .height(CardHeight)
            .tappable(pressed = 0.97f, onClick = onClick)
            .clip(RoundedCornerShape(16.dp))
            .background(Brush.linearGradient(listOf(lerp(category.color, Color.White, 0.08f), lerp(category.color, Color.Black, 0.28f))))
            .sleeveOf(category, 74f)
            .testTag("category-${category.name}"),
    ) {
        Text(
            categoryName(category),
            // The name keeps clear of the sleeve below it.
            Modifier.align(Alignment.TopStart).padding(start = 14.dp, top = 12.dp, end = 14.dp),
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

internal val CardHeight = 104.dp

/** The sleeve that looks out of the corner of a card, [wide] dp. */
private fun Modifier.sleeveOf(category: Category, wide: Float): Modifier = drawWithCache {
    val side = wide.dp.toPx()
    val corner = CornerRadius(wide.dp.toPx() * 0.12f)
    val shape = Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, Size(side, side)), corner)) }
    onDrawBehind {
        withTransform({
            translate(size.width - side * 0.86f, size.height - side * 0.80f)
            rotate(20f, Offset(side / 2, side / 2))
        }) {
            drawRoundRect(Color.Black.copy(alpha = 0.22f), Offset(-side * 0.05f, side * 0.04f), Size(side, side), corner)
            clipPath(shape) { sleeve(category, side) }
        }
    }
}

/** The top of a category's own page: its card grown to the whole width, with the way back. */
@Composable
internal fun CategoryHeader(category: Category, modifier: Modifier = Modifier, onBack: () -> Unit) {
    Box(
        modifier
            .fillMaxWidth()
            .height(132.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(listOf(lerp(category.color, Color.White, 0.08f), lerp(category.color, Color.Black, 0.28f))))
            .sleeveOf(category, 124f)
            .testTag("category-header"),
    ) {
        Box(
            Modifier
                .padding(6.dp)
                .size(48.dp)
                .tappable(pressed = 0.88f, onClick = onBack)
                .testTag("category-back"),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.24f)), contentAlignment = Alignment.Center) {
                Icon(AppIcons.Back, S.back, Modifier.size(22.dp), tint = Color.White)
            }
        }
        Text(
            categoryName(category),
            Modifier.align(Alignment.BottomStart).padding(start = 18.dp, end = 118.dp, bottom = 14.dp),
            color = Color.White,
            fontSize = 25.sp,
            lineHeight = 29.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The picture on the sleeve, [a] wide and tall: a few shapes that say what is inside. */
private fun DrawScope.sleeve(category: Category, a: Float) {
    val paper = lerp(category.color, Color.White, 0.78f)
    val ink = lerp(category.color, Color.Black, 0.55f)
    val mid = lerp(category.color, Color.White, 0.30f)
    fun at(x: Float, y: Float) = Offset(x * a, y * a)
    fun line(x0: Float, y0: Float, x1: Float, y1: Float, width: Float, color: Color = ink) =
        drawLine(color, at(x0, y0), at(x1, y1), width * a, StrokeCap.Round)
    fun disc(x: Float, y: Float, r: Float, color: Color = ink) = drawCircle(color, r * a, at(x, y))
    fun ring(x: Float, y: Float, r: Float, width: Float, color: Color = ink) = drawCircle(color, r * a, at(x, y), style = Stroke(width * a))
    fun shape(color: Color, vararg p: Float) = drawPath(
        Path().apply {
            moveTo(p[0] * a, p[1] * a)
            for (i in 2 until p.size step 2) lineTo(p[i] * a, p[i + 1] * a)
            close()
        },
        color,
    )
    fun wave(y: Float, high: Float, turns: Float, width: Float, color: Color = ink) = drawPath(
        Path().apply {
            for (i in 0..40) {
                val x = i / 40f
                val v = (y + high * sin(x * turns * 2 * PI.toFloat())) * a
                if (i == 0) moveTo(0f, v) else lineTo(x * a, v)
            }
        },
        color, style = Stroke(width * a),
    )
    fun rays(x: Float, y: Float, from: Float, to: Float, count: Int, width: Float, color: Color = ink) {
        for (i in 0 until count) {
            val t = i * 2 * PI.toFloat() / count
            line(x + from * cos(t), y + from * sin(t), x + to * cos(t), y + to * sin(t), width, color)
        }
    }
    drawRect(paper, size = Size(a, a))
    when (category) {
        Category.Hits -> { // a star on the charts
            disc(0.5f, 0.5f, 0.36f, mid)
            val star = FloatArray(20) { i ->
                val r = if (i / 2 % 2 == 0) 0.30f else 0.13f
                val t = (i / 2) * PI.toFloat() / 5 - PI.toFloat() / 2
                0.5f + r * if (i % 2 == 0) cos(t) else sin(t)
            }
            shape(ink, *star)
        }
        Category.New -> { rays(0.5f, 0.5f, 0.22f, 0.42f, 12, 0.045f); disc(0.5f, 0.5f, 0.15f, mid) }
        Category.Pop -> { disc(0.36f, 0.40f, 0.26f, mid); disc(0.64f, 0.60f, 0.26f); disc(0.70f, 0.26f, 0.09f) }
        Category.Rap -> { // a microphone
            line(0.34f, 0.72f, 0.56f, 0.44f, 0.15f)
            disc(0.64f, 0.34f, 0.19f, mid)
            ring(0.64f, 0.34f, 0.19f, 0.04f)
        }
        Category.Phonk -> { // a car's lights at night
            drawRect(ink, size = Size(a, a))
            for (x in listOf(0.26f, 0.74f)) { disc(x, 0.52f, 0.17f, category.color); disc(x, 0.52f, 0.09f, paper) }
            line(0.1f, 0.78f, 0.9f, 0.78f, 0.03f, category.color)
        }
        Category.Slowed -> for (i in 0 until 5) wave(0.22f + 0.14f * i, 0.055f, 1.1f, 0.035f, if (i % 2 == 0) ink else mid)
        Category.Asmr -> { // a whisper: small, soft rings
            disc(0.30f, 0.62f, 0.10f)
            for (i in 1..4) ring(0.30f, 0.62f, 0.10f + 0.12f * i, 0.028f, ink.copy(alpha = 1f - 0.2f * i))
        }
        Category.Lofi -> { // a window with the evening sun
            drawRect(mid, size = Size(a, a))
            disc(0.5f, 0.62f, 0.27f, paper)
            drawRect(ink, at(0f, 0.68f), Size(a, a))
            line(0.5f, 0f, 0.5f, 1f, 0.035f); line(0f, 0.36f, 1f, 0.36f, 0.035f)
        }
        Category.Dance -> for (i in 0 until 7) { // an equalizer
            val h = listOf(0.22f, 0.46f, 0.70f, 0.40f, 0.62f, 0.34f, 0.18f)[i]
            line(0.14f + 0.12f * i, 0.5f - h / 2, 0.14f + 0.12f * i, 0.5f + h / 2, 0.065f, if (i % 2 == 0) ink else mid)
        }
        Category.Rock -> shape(ink, 0.60f, 0.08f, 0.24f, 0.56f, 0.46f, 0.56f, 0.38f, 0.92f, 0.76f, 0.40f, 0.53f, 0.40f)
        Category.Indie -> { shape(mid, 0.08f, 0.82f, 0.40f, 0.26f, 0.72f, 0.82f); shape(ink, 0.36f, 0.82f, 0.64f, 0.42f, 0.94f, 0.82f); disc(0.76f, 0.24f, 0.09f) }
        Category.Acoustic -> { // the sound hole and the strings
            disc(0.5f, 0.5f, 0.34f, mid); disc(0.5f, 0.5f, 0.25f)
            for (i in 0 until 5) line(0.34f + 0.08f * i, 0f, 0.34f + 0.08f * i, 1f, 0.014f, paper)
        }
        Category.Workout -> { // a dumbbell
            line(0.2f, 0.5f, 0.8f, 0.5f, 0.07f)
            for (x in listOf(0.24f, 0.76f)) line(x, 0.32f, x, 0.68f, 0.11f)
            for (x in listOf(0.12f, 0.88f)) line(x, 0.40f, x, 0.60f, 0.08f, mid)
        }
        Category.Sleep -> {
            drawRect(ink, size = Size(a, a))
            disc(0.48f, 0.50f, 0.28f, paper); disc(0.60f, 0.42f, 0.25f, ink)
            disc(0.78f, 0.24f, 0.03f, paper); disc(0.84f, 0.62f, 0.022f, paper); disc(0.2f, 0.2f, 0.022f, paper)
        }
        Category.Kpop -> { // a heart
            val heart = Path().apply {
                moveTo(0.5f * a, 0.82f * a)
                cubicTo(-0.06f * a, 0.46f * a, 0.22f * a, 0.06f * a, 0.5f * a, 0.34f * a)
                cubicTo(0.78f * a, 0.06f * a, 1.06f * a, 0.46f * a, 0.5f * a, 0.82f * a)
            }
            drawPath(heart, ink)
            disc(0.34f, 0.38f, 0.05f, paper)
        }
        Category.Jazz -> { // piano keys
            for (i in 1 until 5) line(0.2f * i, 0f, 0.2f * i, 1f, 0.016f)
            for (i in listOf(1, 2, 4)) drawRect(ink, at(0.2f * i - 0.065f, 0f), Size(0.13f * a, 0.6f * a))
        }
        Category.Classical -> { // the staff
            for (i in 0 until 5) line(0f, 0.28f + 0.11f * i, 1f, 0.28f + 0.11f * i, 0.014f)
            line(0.43f, 0.66f, 0.43f, 0.24f, 0.03f); line(0.75f, 0.58f, 0.75f, 0.16f, 0.03f); line(0.43f, 0.24f, 0.75f, 0.16f, 0.07f)
            disc(0.36f, 0.67f, 0.08f); disc(0.68f, 0.59f, 0.08f)
        }
        Category.Screen -> { // a frame of a film
            drawRect(ink, size = Size(a, a))
            drawRect(mid, at(0f, 0.2f), Size(a, 0.6f * a))
            for (i in 0 until 6) for (y in listOf(0.06f, 0.86f)) drawRect(paper, at(0.04f + 0.17f * i, y), Size(0.08f * a, 0.08f * a))
            shape(paper, 0.40f, 0.34f, 0.40f, 0.66f, 0.66f, 0.50f)
        }
    }
}
