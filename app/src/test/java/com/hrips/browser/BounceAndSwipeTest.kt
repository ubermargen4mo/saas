package com.hrips.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BounceAndSwipeTest {
    @Test fun resistsLikeIos() {
        // Замеры UIScrollView, окно 874 pt: 100, 300 и 600 pt за краем дают около 47, 135 и 237.
        val p = BouncePull().apply { room = 874f }
        p.stretch(100f); assertEquals(47f, p.shown, 5.5f)
        p.stretch(200f); assertEquals(135f, p.shown, 5f)
        p.stretch(300f); assertEquals(237f, p.shown, 5f)
    }

    @Test fun inverseMatches() {
        for (raw in listOf(-900f, -40f, 0f, 12f, 300f, 2000f)) assertEquals(raw, unBand(rubberBand(raw, 0f, 800f), 800f), 1f)
    }

    @Test fun comingBackFirstEatsThePull() {
        val p = BouncePull().apply { room = 800f }
        p.stretch(100f)
        assertEquals(0f, p.relax(10f), 0f)
        assertEquals(-30f, p.relax(-30f), 0f)
        assertEquals(-70f, p.relax(-200f), 0.01f)
        assertEquals(0f, p.shown, 0f)
        assertEquals(0f, p.relax(-50f), 0f)
    }

    @Test fun caughtMidwayDoesNotJump() {
        val p = BouncePull().apply { room = 800f }
        p.put(60f)
        p.stretch(1f)
        assertEquals(60.5f, p.shown, 0.5f)
    }

    @Test fun rowEnds() {
        fun end(left: Float, speed: Float = 0f, full: Boolean = true) = rowEnd(left, speed, 1000f, 200f, full)
        assertEquals(RowEnd.CLOSED, end(60f))
        assertEquals(RowEnd.OPEN, end(60f, speed = 900f))
        assertEquals(RowEnd.OPEN, end(300f))
        assertEquals(RowEnd.CLOSED, end(180f, speed = -1200f))
        assertEquals(RowEnd.FULL, end(520f))
        assertEquals(RowEnd.OPEN, end(520f, full = false))
        assertEquals(RowEnd.CLOSED, end(0f, speed = 5000f))
    }

    @Test fun oneHotMenuRow() {
        val rows = MenuRows()
        val a = MenuRow(); val b = MenuRow()
        rows.add(a); rows.add(b)
        var ticks = 0
        rows.select(a) { ticks++ }
        rows.select(a) { ticks++ }
        rows.select(b) { ticks++ }
        assertEquals(2, ticks)
        assertFalse(a.hot); assertTrue(b.hot)
        assertSame(b, rows.take())
        assertFalse(b.hot)
        assertNull(rows.take())
        rows.select(b) {}
        rows.remove(b)
        assertNull(rows.take())
    }
}
