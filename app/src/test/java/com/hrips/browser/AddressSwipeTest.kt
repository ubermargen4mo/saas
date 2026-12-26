package com.hrips.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class AddressSwipeTest {
    private fun turn(dx: Float, v: Float = 0f, prev: Boolean = true, next: Boolean = true) =
        swipeTurn(dx, v, side = 72f, fling = 500f, canPrev = prev, canNext = next)

    @Test fun longDragTurnsTowardsFinger() {
        assertEquals(1, turn(-80f))
        assertEquals(-1, turn(80f))
    }

    @Test fun shortSlowDragReturns() {
        assertEquals(0, turn(-40f))
        assertEquals(0, turn(40f, 200f))
    }

    @Test fun quickFlickIsEnough() {
        assertEquals(1, turn(-30f, -900f))
        assertEquals(-1, turn(30f, 900f))
        assertEquals(0, turn(-5f, -900f))
    }

    @Test fun flickBackCancels() {
        assertEquals(0, turn(-100f, 900f))
        assertEquals(0, turn(100f, -900f))
    }

    @Test fun edgeTabsStay() {
        assertEquals(0, turn(-100f, next = false))
        assertEquals(0, turn(100f, prev = false))
    }
}
