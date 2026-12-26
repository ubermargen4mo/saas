package com.hrips.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ThumbMotionTest {
    /** Прогоняет кадры до покоя и возвращает их число. */
    private fun settle(t: ThumbMotion, selected: Float, dt: Float = 1f / 60f): Int {
        var n = 0
        while (t.awake(t.goal(selected)) && n < 2000) { t.step(dt, t.goal(selected)); n++ }
        return n
    }

    @Test fun tapSlidesAndSleeps() {
        val t = ThumbMotion(0f)
        assertFalse(t.awake(t.goal(0f)))
        val frames = settle(t, 2f)
        assertEquals(2f, t.pos, 0f)
        assertEquals(0f, t.lift, 0f)
        assertTrue("$frames", frames in 10..75)
    }

    @Test fun samePathAtAnyFrameRate() {
        val a = ThumbMotion(0f)
        val b = ThumbMotion(0f)
        repeat(6) { a.step(1f / 60f, 1f) }
        repeat(12) { b.step(1f / 120f, 1f) }
        assertEquals(a.pos, b.pos, 0.001f)
        assertEquals(a.speed, b.speed, 0.02f)
    }

    /** Цель меняется каждый кадр: бегунок обязан идти за пальцем, а не стоять. */
    @Test fun followsFingerAt120Hz() {
        val t = ThumbMotion(0f)
        t.held = true
        var worst = 0f
        for (i in 1..120) {
            t.finger = i / 60f
            t.step(1f / 120f, t.goal(0f))
            worst = maxOf(worst, abs(t.finger - t.pos))
        }
        assertTrue("$worst", worst < 0.1f)
        assertTrue(t.lift > 0.9f)
    }

    @Test fun releaseKeepsSpeed() {
        val t = ThumbMotion(0f)
        for (i in 1..30) { t.finger = i / 40f; t.step(1f / 60f, t.goal(0f)) }
        val before = t.speed
        t.finger = Float.NaN
        t.drop = 1f
        t.step(0.001f, t.goal(0f))
        assertTrue(before > 1f)
        assertEquals(before, t.speed, before * 0.15f)
        settle(t, 1f)
        assertEquals(1f, t.pos, 0f)
    }

    @Test fun refusedChoiceReturns() {
        val t = ThumbMotion(0f)
        t.drop = 1f
        settle(t, 0f)
        t.drop = Float.NaN
        settle(t, 0f)
        assertEquals(0f, t.pos, 0f)
    }

    @Test fun edgesResist() {
        assertEquals(1.5f, rubberBand(1.5f, 2f, 0.5f), 0f)
        assertTrue(rubberBand(-3f, 2f, 0.5f) > -0.5f)
        assertTrue(rubberBand(9f, 2f, 0.5f) < 2.5f)
        assertEquals(-rubberBand(-0.4f, 2f, 0.5f), rubberBand(2.4f, 2f, 0.5f) - 2f, 0.0001f)
    }

    @Test fun wideButtonsGrowLess() {
        val round = swellScale(1f, 48f, 48f, 7f)
        val wide = swellScale(1f, 320f, 48f, 7f)
        assertTrue(round > 1.1f && round <= 1.14f)
        assertTrue(wide > 1f && wide < 1.03f)
        assertEquals(1f, swellScale(0f, 48f, 48f, 7f), 0f)
    }

    @Test fun slotsStayInside() {
        assertEquals(0, nearestSlot(-0.8f, 3))
        assertEquals(1, nearestSlot(0.6f, 3))
        assertEquals(2, nearestSlot(4f, 3))
    }
}
