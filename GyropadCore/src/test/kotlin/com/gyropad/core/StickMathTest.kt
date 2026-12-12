package com.gyropad.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StickMathTest {
    @Test fun deadZoneCentersStick() {
        val (x, y) = StickMath.normalize(0.04f, 0.03f, 0.12f)
        assertEquals(0f, x)
        assertEquals(0f, y)
    }
    @Test fun stickOutputIsClampedToUnitCircle() {
        val (x, y) = StickMath.normalize(1f, 1f)
        assertTrue(x * x + y * y <= 1.0001f)
    }
    @Test fun swipeHasNoAccelerationAndClamps() {
        val first = StickMath.swipeDelta(20f, -10f, 1f, 100f)
        val second = StickMath.swipeDelta(40f, -20f, 1f, 100f)
        assertEquals(first.first * 2f, second.first)
        assertEquals(first.second * 2f, second.second)
        assertEquals(1f, StickMath.swipeDelta(500f, 0f, 1f, 100f).first)
    }
}
