package dev.echo.player.playback

import dev.echo.player.playback.Recovery.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class RecoveryTest {
    @Test
    fun aLostConnectionIsWaitedOutAndNothingIsSkipped() {
        val r = Recovery()
        val steps = List(50) { r.failed("a", offline = true) }
        assertTrue(steps.all { it is Step.Again && !it.forgetSaved })
        assertEquals(1_000L, (steps.first() as Step.Again).delayMs)
        assertEquals(15_000L, (steps.last() as Step.Again).delayMs)
    }

    @Test
    fun aBrokenTrackGetsACleanTryAndIsThenPassedOver() {
        val r = Recovery()
        assertEquals(Step.Again(0, forgetSaved = false), r.failed("a", offline = false))
        assertEquals(Step.Again(1_000, forgetSaved = true), r.failed("a", offline = false))
        assertEquals(Step.Next, r.failed("a", offline = false))
        assertEquals(Step.Again(0, forgetSaved = false), r.failed("b", offline = false))
    }

    @Test
    fun aLongListIsNotRacedThrough() {
        val r = Recovery()
        val ends = (1..Recovery.PASS_OVER).map { n ->
            repeat(Recovery.TRIES) { r.failed("t$n", offline = false) }
            r.failed("t$n", offline = false)
        }
        assertEquals(List(Recovery.PASS_OVER - 1) { Step.Next } + Step.Stop, ends)
    }

    @Test
    fun aTrackThatSoundsStartsTheCountOver() {
        val r = Recovery()
        for (n in 1..20) {
            repeat(Recovery.TRIES) { r.failed("t$n", offline = false) }
            assertEquals(Step.Next, r.failed("t$n", offline = false))
            r.playing()
        }
    }

    @Test
    fun tellsNoConnectionFromARefusal() {
        assertTrue(Recovery.offline(IOException("x", java.net.UnknownHostException("youtube"))))
        assertTrue(Recovery.offline(RuntimeException(IOException(java.net.SocketTimeoutException()))))
        assertFalse(Recovery.offline(IOException("HTTP 403")))
    }
}
