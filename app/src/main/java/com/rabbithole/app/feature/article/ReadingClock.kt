package com.rabbithole.app.feature.article

/**
 * The engaged-reading clock for one article screen, kept free of Android so it can be tested.
 *
 * Two rules keep phantom time out:
 * - Only a screen that is in front can start the clock. A touch or scroll that arrives just
 *   after the app went to the background (it happens: the WebView reports a last scroll) used
 *   to restart it, and then the phone froze the app, so the idle timer could not stop it. That
 *   logged 331 minutes on Vukovar massacre and 154 on Aurelian for a few minutes of reading.
 * - A stretch never counts past the last sign of life plus the idle limit, however late the
 *   pause arrives.
 */
class ReadingClock(private val now: () -> Long = System::currentTimeMillis) {
    var idleTimeoutMs: Long = 60_000L

    private var inFront = false
    private var lastActivityAt = 0L

    /** Start of the running stretch, or null while the clock is stopped. */
    var startedAt: Long? = null
        private set

    /** The screen came to the front. Returns true if this started the clock. */
    fun toFront(): Boolean {
        inFront = true
        lastActivityAt = now()
        return start()
    }

    /** A touch or scroll. Ignored while the screen is not in front. Returns true if this started the clock. */
    fun activity(): Boolean {
        if (!inFront) return false
        lastActivityAt = now()
        return start()
    }

    /** The screen left the front (background, screen off, navigated away). */
    fun toBack(): Stretch? {
        inFront = false
        return stop()
    }

    /** No activity for the idle limit. */
    fun idle(): Stretch? = stop()

    /** Length of the running stretch so far, with the same cap as a stop. */
    fun runningMs(): Long = startedAt?.let { end(it) - it } ?: 0L

    private fun start(): Boolean {
        if (startedAt != null) return false
        startedAt = now()
        return true
    }

    private fun stop(): Stretch? {
        val start = startedAt ?: return null
        startedAt = null
        return Stretch(start, end(start))
    }

    private fun end(start: Long): Long = minOf(now(), maxOf(start, lastActivityAt) + idleTimeoutMs).coerceAtLeast(start)
}

data class Stretch(val start: Long, val end: Long) {
    val ms: Long get() = end - start
}
