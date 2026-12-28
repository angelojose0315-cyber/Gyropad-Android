package com.gyropad.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AimMathTest {
    @Test
    fun slowSwipeKeepsFineAimResponse() {
        val output = AimMath.axis(
            deltaPixels = 2f, elapsedMs = 16.67f, sensitivity = 1f,
            flickStrength = 3.5f, flickThreshold = 0.5f
        )
        assertTrue(output > 0f && output < 0.1f)
    }

    @Test
    fun strongerFlickProducesGreaterDeflection() {
        val normal = AimMath.axis(20f, 8f, 1f, flickStrength = 1f)
        val boosted = AimMath.axis(20f, 8f, 1f, flickStrength = 3.5f)
        assertTrue(boosted > normal)
    }

    @Test
    fun lowerThresholdActivatesBoostEarlier() {
        val highThreshold = AimMath.axis(8f, 16.67f, 1f, flickStrength = 3f, flickThreshold = 0.5f)
        val lowThreshold = AimMath.axis(8f, 16.67f, 1f, flickStrength = 3f, flickThreshold = 0.05f)
        assertTrue(lowThreshold > highThreshold)
    }

    @Test
    fun outputIsClampedAndPreservesDirection() {
        assertEquals(1f, AimMath.axis(500f, 4f, 3f))
        assertEquals(-1f, AimMath.axis(-500f, 4f, 3f))
    }

    @Test
    fun tinyMovementIsSuppressedByDeadZone() {
        assertEquals(0f, AimMath.axis(0.001f, 16.67f, 1f))
    }
}
