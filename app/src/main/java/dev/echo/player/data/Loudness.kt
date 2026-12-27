package dev.echo.player.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.tan

/**
 * "Equal loudness": a calm song followed by a loud one must not jump. How loud a track is comes
 * from YouTube with its stream (in dB against YouTube's own level, about -14 LUFS), or is measured
 * here ([LoudnessMeter]) for tracks YouTube says nothing of.
 */
object LoudnessLevel {
    /** YouTube's level, in LUFS: a track this loud has a loudness of 0. */
    const val YOUTUBE_LUFS = -14f
    /**
     * Every track is brought to this, against YouTube's level. Lower than 0 on purpose: tracks are
     * only ever turned down (turned up, their peaks would clip), so calm ones, quieter than
     * YouTube's level, are matched only if the loud ones come down to them.
     */
    const val TARGET = -3f
    /** Taken for a track nothing is known of yet: most of today's songs. Too quiet at first beats a jump. */
    const val TYPICAL = 4f
    /** No track is turned down more than this: a wrong value mustn't silence it. */
    const val MAX_CUT = 18f

    /** How much to turn a track of [loudness] down, in dB: 0 or less. */
    fun cutDb(loudness: Float?): Float = (TARGET - (loudness ?: TYPICAL)).coerceIn(-MAX_CUT, 0f)

    /** The same as a factor of the volume, 0..1. */
    fun gain(loudness: Float?): Float = 10f.pow(cutDb(loudness) / 20f)
}

/**
 * How loud each track is, by its id, remembered in [file] (so downloaded tracks have it offline).
 * Every new value is a line added at the end; the file is written anew when it has grown.
 */
class LoudnessStore(private val file: File, private val keep: Int = 5_000) {
    private val values = LinkedHashMap<String, Float>()
    private val _changes = MutableStateFlow(0)
    /** Ticks with every new value. */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    init {
        val lines = runCatching { file.readLines() }.getOrDefault(emptyList())
        for (line in lines) {
            val tab = line.lastIndexOf('\t')
            if (tab <= 0) continue
            val value = line.substring(tab + 1).toFloatOrNull()?.takeIf(::sane) ?: continue
            val id = line.substring(0, tab)
            values.remove(id) // so the newest are last
            values[id] = value
        }
        if (values.size > keep || lines.size > 2 * values.size + 100) {
            while (values.size > keep) values.remove(values.keys.first())
            runCatching {
                val fresh = File(file.path + ".new")
                fresh.writeText(values.entries.joinToString("") { "\n${it.key}\t${it.value}" })
                if (!fresh.renameTo(file)) {
                    fresh.copyTo(file, overwrite = true)
                    fresh.delete()
                }
            }
        }
    }

    fun of(id: String): Float? = synchronized(values) { values[id] }

    fun put(id: String, loudness: Float) {
        if (!sane(loudness) || '\n' in id) return
        synchronized(values) {
            val old = values[id]
            if (old != null && abs(old - loudness) < 0.1f) return
            values[id] = loudness
            // Not saved (a full disk): known until the app closes, then found out again.
            runCatching {
                file.parentFile?.mkdirs()
                file.appendText("\n$id\t$loudness")
            }
        }
        _changes.value++
    }

    private fun sane(v: Float) = v.isFinite() && v in -60f..30f
}

/**
 * Loudness of mono samples as broadcasters measure it (ITU-R BS.1770): the ear's own weighting,
 * then the mean over the parts that aren't silence. The two channels were mixed into one, which
 * [loudness] counts as both playing it.
 */
class LoudnessMeter(private val rate: Int) {
    private val shelf = highShelf(rate)
    private val pass = highPass(rate)
    private val step = rate / 10
    private var filled = 0
    private var energy = 0.0
    /** Energy of each tenth of a second; a block is four of them. */
    private var tenths = DoubleArray(4_096)
    private var count = 0

    fun add(samples: FloatArray, n: Int = samples.size) {
        for (i in 0 until n) sample(samples[i].toDouble())
    }

    fun add(samples: ShortArray) {
        for (s in samples) sample(s / 32768.0)
    }

    private fun sample(x: Double) {
        val y = pass.next(shelf.next(x))
        energy += y * y
        if (++filled < step) return
        if (count == tenths.size) tenths = tenths.copyOf(count * 2)
        tenths[count++] = energy / step
        filled = 0
        energy = 0.0
    }

    /** Against YouTube's level, like its own values; null for silence or less than a second. */
    fun loudness(): Float? {
        if (count < 10) return null
        val blocks = DoubleArray(count - 3) { 2 * (tenths[it] + tenths[it + 1] + tenths[it + 2] + tenths[it + 3]) / 4 }
        val heard = blocks.filter { lufs(it) > -70 }
        if (heard.isEmpty()) return null
        val gate = lufs(heard.average()) - 10
        val loud = heard.filter { lufs(it) > gate }
        return (lufs(loud.average()) - LoudnessLevel.YOUTUBE_LUFS).toFloat()
    }

    private fun lufs(power: Double) = -0.691 + 10 * log10(power + 1e-20)

    private class Biquad(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double) {
        private var z1 = 0.0
        private var z2 = 0.0
        fun next(x: Double): Double {
            val y = b0 * x + z1
            z1 = b1 * x - a1 * y + z2
            z2 = b2 * x - a2 * y
            return y
        }
    }

    private companion object {
        // The standard gives its two filters for 48 kHz only; these are the same curves at any rate.
        fun highShelf(rate: Int): Biquad {
            val k = tan(PI * 1681.974450955533 / rate)
            val q = 0.7071752369554196
            val vh = 10.0.pow(3.999843853973347 / 20)
            val vb = vh.pow(0.4996667741545416)
            val a0 = 1 + k / q + k * k
            return Biquad(
                (vh + vb * k / q + k * k) / a0, 2 * (k * k - vh) / a0, (vh - vb * k / q + k * k) / a0,
                2 * (k * k - 1) / a0, (1 - k / q + k * k) / a0,
            )
        }

        fun highPass(rate: Int): Biquad {
            val k = tan(PI * 38.13547087602444 / rate)
            val q = 0.5003270373238773
            val a0 = 1 + k / q + k * k
            return Biquad(1.0, -2.0, 1.0, 2 * (k * k - 1) / a0, (1 - k / q + k * k) / a0)
        }
    }
}
