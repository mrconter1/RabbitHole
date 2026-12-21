package com.rabbithole.app.feature.article

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingClockTest {
    private var t = 0L
    private val clock = ReadingClock { t }.also { it.idleTimeoutMs = 60_000 }
    private val min = 60_000L

    @Test
    fun `a scroll after going to the background does not restart the clock (Vukovar massacre, 2026-11-08)`() {
        // 13:02:59 in front, reading; 13:03:11 the app leaves; 13:03:13 the WebView reports one more
        // scroll; the phone freezes the app until 18:34, when the idle pause finally fires.
        assertTrue(clock.toFront())
        t = 12_000
        assertEquals(12_000L, clock.toBack()!!.ms)
        t = 14_000
        assertFalse(clock.activity())
        t = 331 * min
        assertNull(clock.idle())
        assertEquals(0L, clock.runningMs())
    }

    @Test
    fun `a late pause counts only up to the last activity plus the idle limit`() {
        clock.toFront()
        t = 30_000
        clock.activity()
        t = 154 * min // the idle timer was frozen with the app
        assertEquals(90_000L, clock.idle()!!.ms)
    }

    @Test
    fun `steady reading counts in full`() {
        clock.toFront()
        repeat(20) { t += 50_000; clock.activity() }
        assertEquals(1_000_000L, clock.runningMs())
        t += 10_000
        assertEquals(1_010_000L, clock.toBack()!!.ms)
    }

    @Test
    fun `after an idle pause a touch starts a new stretch`() {
        clock.toFront()
        t = 60_000
        assertEquals(60_000L, clock.idle()!!.ms)
        t = 120_000
        assertTrue(clock.activity())
        t = 150_000
        assertEquals(Stretch(120_000, 150_000), clock.toBack())
    }
}
