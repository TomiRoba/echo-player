package dev.echo.player.ui

import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordTurnTest {
    /** To the right (clockwise) is forward, and back by as much is back where it was. */
    @Test
    fun aTurnIsThirtySecondsEitherWay() {
        assertEquals(30f, RecordTurn.seconds(360f, 100f), 0.01f)
        assertEquals(-30f, RecordTurn.seconds(-360f, -100f), 0.01f)
    }

    @Test
    fun aFastTurnGoesFartherButNotWithoutEnd() {
        assertTrue(RecordTurn.seconds(90f, 500f) > 1.5f * RecordTurn.seconds(90f, 100f))
        assertEquals(RecordTurn.seconds(90f, 2000f), RecordTurn.seconds(90f, 9000f), 0.01f)
    }

    /** Across the left-hand side, where the angle jumps from 180 to -180. */
    @Test
    fun theShorterWayAround() {
        assertEquals(20f, RecordTurn.between(170f, -170f), 0.01f)
        assertEquals(-20f, RecordTurn.between(-170f, 170f), 0.01f)
        assertEquals(15f, RecordTurn.between(0f, 15f), 0.01f)
    }

    /** Held, the record goes only where the finger takes it; let go, it comes back to its own speed. */
    @Test
    fun theRecordFollowsTheFingerAndThenTurnsOn() {
        val spin = Spin()
        spin.held = true
        spin.turn(-30f, 0.1f)
        repeat(10) { spin.step(0.016f, turning = true) }
        assertEquals(-30f, spin.angle, 0.01f)
        assertTrue(spin.speed < 0f)
        spin.held = false
        repeat(300) { spin.step(0.016f, turning = true) }
        assertEquals(24f, spin.speed, 0.5f)
        repeat(600) { spin.step(0.016f, turning = false) }
        assertEquals(0f, spin.speed, 0f)
    }

    /** A track that is still loading is paused by the press, not started. */
    @Test
    fun pressedWhileLoadingItPauses() {
        assertTrue(Pressed.pauses(true, Player.STATE_BUFFERING))
        assertTrue(Pressed.pauses(true, Player.STATE_READY))
        assertFalse(Pressed.pauses(false, Player.STATE_READY))
        assertFalse(Pressed.pauses(true, Player.STATE_IDLE))
        assertFalse(Pressed.pauses(true, Player.STATE_ENDED))
    }

    @Test
    fun everyLanguageNamesTheCategories() {
        for (language in Language.entries) {
            val names = categoryNames(language.code)
            assertEquals(language.code, Category.entries.size + 1, names.size)
            assertTrue(names.all { it.isNotBlank() })
        }
    }
}
