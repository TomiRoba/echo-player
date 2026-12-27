package dev.echo.player.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sin

class LoudnessTest {
    private fun tone(db: Double, seconds: Int, rate: Int = 22_050, hz: Double = 997.0) =
        FloatArray(rate * seconds) { (10.0.pow(db / 20) * sin(2 * PI * hz * it / rate)).toFloat() }

    private fun measure(vararg parts: FloatArray, rate: Int = 22_050) =
        LoudnessMeter(rate).apply { parts.forEach { add(it) } }.loudness()

    @Test
    fun measuresAsTheStandardSays() {
        // The standard's own check: a 997 Hz tone at 0 dBFS in one channel is -3.01 LUFS; in both, 0.
        for (rate in listOf(22_050, 44_100, 48_000)) {
            assertEquals(-20f + 14f, measure(tone(-20.0, 5, rate), rate = rate)!!, 0.15f)
        }
        // Silence between the songs doesn't make it quieter.
        assertEquals(-6f, measure(tone(-20.0, 5), FloatArray(22_050 * 10), tone(-20.0, 5))!!, 0.4f)
        assertNull(measure(FloatArray(22_050 * 5)))
        assertNull(measure(FloatArray(100)))
        // Bass is felt less than it measures.
        assertTrue(measure(tone(-20.0, 5, hz = 40.0))!! < -9f)
    }

    @Test
    fun aLoudSongAfterACalmOneDoesNotJump() {
        fun heard(loudness: Float) = loudness + LoudnessLevel.cutDb(loudness)
        // A calm one, an ordinary one, a loud one: 11 dB apart before, 1 dB after.
        assertEquals(heard(7f), heard(1f), 0.01f)
        assertTrue(heard(7f) - heard(-4f) <= 1.01f)
        // Never turned up, and never silenced by a wrong value.
        assertEquals(0f, LoudnessLevel.cutDb(-20f), 0f)
        assertEquals(1f, LoudnessLevel.gain(-20f), 0f)
        assertEquals(-18f, LoudnessLevel.cutDb(30f), 0f)
        // Not known yet: quieter rather than a jump.
        assertTrue(LoudnessLevel.cutDb(null) < -5f)
    }

    @Test
    fun remembersValuesAcrossLaunches() {
        val file = File.createTempFile("loudness", ".txt")
        LoudnessStore(file).apply {
            put("a", 5.5f)
            put("file:b c", -3f)
            put("a", 5.52f) // the same, as far as the ear goes
            put("a", 2f)
            put("bad", Float.NaN)
            assertEquals(3, changes.value)
        }
        file.appendText("\ncut sho")
        val again = LoudnessStore(file)
        assertEquals(2f, again.of("a")!!, 0f)
        assertEquals(-3f, again.of("file:b c")!!, 0f)
        assertNull(again.of("bad"))
        // Only the newest are kept.
        val small = LoudnessStore(file, keep = 1)
        assertNull(small.of("file:b c"))
        assertEquals(2f, LoudnessStore(file).of("a")!!, 0f)
        assertTrue(abs(file.readLines().size - 2) <= 1)
    }
}
