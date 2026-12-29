package dev.echo.player.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pictures of the "My wave" card: how they follow the sound. */
class WaveArtTest {
    private fun WaveMotion.run(seconds: Float, sounding: Boolean, levels: ((Int) -> Float)?) =
        repeat((seconds * 60).toInt()) { step(1 / 60f, sounding, levels) }

    @Test
    fun `a beat stands out, an even hum does not`() {
        val m = WaveMotion(true)
        m.run(3f, true) { 0.8f }
        assertTrue("hum ${m.kick}", m.kick < 0.05f)
        m.run(0.4f, true) { 0.2f }
        m.run(0.07f, true) { 0.9f }
        assertTrue("beat ${m.kick}", m.kick > 0.6f)
        m.run(0.6f, true) { 0.2f }
        assertTrue("after ${m.kick}", m.kick < 0.1f)
    }

    @Test
    fun `it bursts on a start, not on opening the page or a short wait for the network`() {
        val m = WaveMotion(true)
        m.run(1f, true) { 0.5f }
        assertEquals(1f, m.music, 0f)
        assertTrue(m.since >= WaveMotion.LONG_AGO)
        m.run(0.4f, false, null)
        m.run(0.2f, true) { 0.5f }
        assertTrue(m.since >= WaveMotion.LONG_AGO)
        m.run(2f, false, null)
        assertEquals(0f, m.music, 0f)
        m.run(0.5f, true) { 0.5f }
        assertEquals(0.5f, m.since, 0.05f)
    }

    @Test
    fun `a saved look comes back, an unknown one is the star`() {
        for (look in WaveLook.entries) assertEquals(look, WaveLook.of(look.name))
        assertEquals(WaveLook.Nova, WaveLook.of(null))
        assertEquals(WaveLook.Nova, WaveLook.of("Equalizer"))
    }
}
