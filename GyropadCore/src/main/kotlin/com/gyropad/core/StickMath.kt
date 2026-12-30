package com.gyropad.core

import kotlin.math.hypot

object StickMath {
    fun normalize(x: Float, y: Float, deadZone: Float = 0.12f): Pair<Float, Float> {
        require(deadZone >= 0f && deadZone < 1f)
        val length = hypot(x, y)
        if (length <= deadZone || length == 0f) return 0f to 0f
        val magnitude = ((length - deadZone) / (1f - deadZone)).coerceIn(0f, 1f)
        val scale = magnitude / length
        return (x * scale) to (y * scale)
    }

    /** Maps finger velocity to a right-stick rate command without accumulating deltas. */
    fun velocityToStick(
        dx: Float,
        dy: Float,
        elapsedMillis: Float,
        sensitivity: Float,
        referencePixelsPerSecond: Float,
        deadZone: Float = 0f
    ): Pair<Float, Float> {
        require(elapsedMillis > 0f && sensitivity > 0f && referencePixelsPerSecond > 0f)
        require(deadZone >= 0f && deadZone < 1f)
        val seconds = elapsedMillis / 1000f
        val vx = dx / seconds
        val vy = dy / seconds
        val rawX = vx / referencePixelsPerSecond * sensitivity
        val rawY = vy / referencePixelsPerSecond * sensitivity
        return normalize(rawX, rawY, deadZone)
    }

    /** Radially clamps a vector, preserving its direction at diagonal extremes. */
    fun clampUnitCircle(x: Float, y: Float): Pair<Float, Float> {
        val length = hypot(x, y)
        if (length <= 1f || length == 0f) return x.coerceIn(-1f, 1f) to y.coerceIn(-1f, 1f)
        return (x / length) to (y / length)
    }

    /** Retained for source compatibility with callers that still use delta mapping. */
    fun swipeDelta(dx: Float, dy: Float, sensitivity: Float, rangePixels: Float): Pair<Float, Float> {
        require(sensitivity > 0f && rangePixels > 0f)
        return (dx * sensitivity / rangePixels).coerceIn(-1f, 1f) to
            (dy * sensitivity / rangePixels).coerceIn(-1f, 1f)
    }
}
