package com.gyropad.core

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sign

/**
 * Native Kotlin port of Gyropad Glass 2.3.1's touch-aim response curve.
 * Each pointer sample produces a right-stick position; it is not accumulated.
 */
object AimMath {
    const val REFERENCE_FRAME_MS = 16.67f
    const val MIN_SAMPLE_MS = 4f
    const val MAX_SAMPLE_MS = 50f
    const val PIXELS_PER_FULL_DEFLECTION = 50f
    const val DEAD_ZONE = 0.0018f

    fun axis(
        deltaPixels: Float,
        elapsedMs: Float,
        sensitivity: Float,
        precisionCurve: Float = 0.98f,
        flickStrength: Float = 1.45f,
        flickThreshold: Float = 0.14f
    ): Float {
        require(elapsedMs > 0f && elapsedMs.isFinite())
        require(sensitivity > 0f && sensitivity.isFinite())
        require(precisionCurve in 0.80f..1.60f)
        require(flickStrength in 1.00f..3.50f)
        require(flickThreshold in 0.05f..0.50f)

        val sampleMs = elapsedMs.coerceIn(MIN_SAMPLE_MS, MAX_SAMPLE_MS)
        val raw = deltaPixels * (REFERENCE_FRAME_MS / sampleMs) *
            sensitivity / PIXELS_PER_FULL_DEFLECTION
        val magnitude = abs(raw)
        if (magnitude < DEAD_ZONE) return 0f

        val precise = magnitude.coerceIn(0f, 1f).pow(precisionCurve)
        val flickAmount = ((magnitude - flickThreshold) / 0.46f).coerceIn(0f, 1f)
        val boost = 1f + (flickStrength - 1f) * flickAmount
        return sign(raw) * (precise * boost).coerceIn(0f, 1f)
    }

    fun delta(
        dx: Float,
        dy: Float,
        elapsedMs: Float,
        sensitivityX: Float,
        sensitivityY: Float,
        precisionCurve: Float = 0.98f,
        flickStrength: Float = 1.45f,
        flickThreshold: Float = 0.14f
    ): Pair<Float, Float> =
        axis(dx, elapsedMs, sensitivityX, precisionCurve, flickStrength, flickThreshold) to
            axis(dy, elapsedMs, sensitivityY, precisionCurve, flickStrength, flickThreshold)
}
