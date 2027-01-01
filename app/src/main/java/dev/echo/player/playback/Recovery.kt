package dev.echo.player.playback

/**
 * What to do when a track fails to play. A lost connection is waited out, however long it takes: the
 * next track wouldn't load either. Anything else is the track's own trouble: it gets a few tries, each
 * from a cleaner start, and is then passed over. After several such tracks in a row playback stops,
 * instead of racing through a long list without a sound.
 */
class Recovery {
    sealed interface Step {
        /** Play the same track again in [delayMs]; [forgetSaved]: what is saved of it may be broken. */
        data class Again(val delayMs: Long, val forgetSaved: Boolean) : Step
        data object Next : Step
        data object Stop : Step
    }

    private var id: String? = null
    private var tries = 0
    private var waits = 0
    private var passedOver = 0

    /** Music sounds: whatever was wrong is over. */
    fun playing() {
        id = null
        tries = 0
        waits = 0
        passedOver = 0
    }

    fun failed(track: String, offline: Boolean): Step {
        if (track != id) {
            id = track
            tries = 0
            waits = 0
        }
        if (offline) return Step.Again(WAITS_MS[minOf(waits++, WAITS_MS.lastIndex)], forgetSaved = false)
        if (tries < TRIES) return Step.Again(if (tries == 0) 0 else 1_000, forgetSaved = tries++ > 0)
        return if (++passedOver < PASS_OVER) Step.Next else Step.Stop.also { passedOver = 0; id = null }
    }

    companion object {
        private val WAITS_MS = longArrayOf(1_000, 2_000, 4_000, 8_000, 15_000)
        const val TRIES = 2
        /** Tracks in a row that may fail before playback stops. */
        const val PASS_OVER = 4

        /** Whether [error] means there was no connection, rather than an answer we didn't like. */
        fun offline(error: Throwable): Boolean = generateSequence(error) { it.cause }.take(10).any {
            it is java.net.UnknownHostException || it is java.net.SocketException ||
                it is java.net.SocketTimeoutException || it is javax.net.ssl.SSLException
        }
    }
}
