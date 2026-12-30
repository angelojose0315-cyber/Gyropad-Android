package com.gyropad.core

import kotlin.math.exp

/**
 * Converts touch motion into a *rate command* for an Xbox-style right stick.
 *
 * Unlike the old accumulated-delta implementation, the output represents the
 * current finger velocity. The Android input layer should call tickAim() from
 * its frame/update loop while a pointer is active so a stationary finger eases
 * back to neutral instead of leaving a stale stick value latched.
 */
class TouchController(
    private val sink: GamepadEventSink,
    private var deadZone: Float = 0.12f,
    private var sensitivity: Float = 1f,
    private var rangePixels: Float = 650f,
    private var smoothingMs: Float = 12f,
    private var idleTimeoutMs: Float = 35f,
    private var stopDecayMs: Float = 45f
) {
    private var state = GamepadState()
    private var aimPointer: Int? = null
    private var idleAgeMs = 0f

    @Synchronized
    fun leftStick(x: Float, y: Float) {
        val (nx, ny) = StickMath.normalize(x, y, deadZone)
        state = state.copy(leftX = nx, leftY = ny)
        sink.publish(state)
    }

    @Synchronized
    fun releaseLeftStick() {
        state = state.copy(leftX = 0f, leftY = 0f)
        sink.publish(state)
    }

    @Synchronized
    fun beginAim(pointerId: Int) {
        aimPointer = pointerId
        idleAgeMs = 0f
        state = state.copy(rightX = 0f, rightY = 0f)
        sink.publish(state)
    }

    /**
     * dx/dy are pixels since the previous MotionEvent; elapsedMillis is the
     * time between those events. Keep this call on the active aim pointer only.
     */
    @Synchronized
    fun moveAim(pointerId: Int, dx: Float, dy: Float, elapsedMillis: Long = 16L) {
        if (aimPointer != pointerId) return
        val dt = elapsedMillis.coerceIn(4L, 50L).toFloat()
        idleAgeMs = 0f

        val target = StickMath.velocityToStick(
            dx = dx,
            dy = dy,
            elapsedMillis = dt,
            sensitivity = sensitivity,
            referencePixelsPerSecond = rangePixels,
            deadZone = 0f
        )
        val alpha = 1f - exp(-dt / smoothingMs)
        val filteredX = state.rightX + (target.first - state.rightX) * alpha
        val filteredY = state.rightY + (target.second - state.rightY) * alpha
        val (x, y) = StickMath.clampUnitCircle(filteredX, filteredY)

        state = state.copy(rightX = x, rightY = y)
        sink.publish(state)
    }

    /**
     * Call every frame (about 60–120 Hz) while aiming. This is required because
     * Android may not send ACTION_MOVE events when the finger is stationary.
     */
    @Synchronized
    fun tickAim(elapsedMillis: Long) {
        if (aimPointer == null) return
        val dt = elapsedMillis.coerceIn(1L, 50L).toFloat()
        idleAgeMs += dt
        if (idleAgeMs <= idleTimeoutMs) return

        val remaining = (idleAgeMs - idleTimeoutMs).coerceAtMost(dt)
        val decay = exp(-remaining / stopDecayMs)
        var x = state.rightX * decay
        var y = state.rightY * decay
        if (idleAgeMs >= idleTimeoutMs + stopDecayMs * 5f) {
            x = 0f
            y = 0f
        }
        if (x != state.rightX || y != state.rightY) {
            state = state.copy(rightX = x, rightY = y)
            sink.publish(state)
        }
    }

    @Synchronized
    fun endAim(pointerId: Int) {
        if (aimPointer != pointerId) return
        aimPointer = null
        idleAgeMs = 0f
        state = state.copy(rightX = 0f, rightY = 0f)
        sink.publish(state)
    }

    @Synchronized
    fun setButton(button: Button, pressed: Boolean) {
        val next = state.buttons.toMutableSet()
        if (pressed) next.add(button) else next.remove(button)
        state = state.copy(buttons = next)
        sink.publish(state)
    }

    @Synchronized
    fun releaseAll() {
        aimPointer = null
        idleAgeMs = 0f
        state = state.released()
        sink.publish(state)
    }

    @Synchronized
    fun configure(
        deadZone: Float = this.deadZone,
        sensitivity: Float = this.sensitivity,
        rangePixels: Float = this.rangePixels,
        smoothingMs: Float = this.smoothingMs,
        idleTimeoutMs: Float = this.idleTimeoutMs,
        stopDecayMs: Float = this.stopDecayMs
    ) {
        require(deadZone >= 0f && deadZone < 1f)
        require(sensitivity > 0f && rangePixels > 0f)
        require(smoothingMs > 0f && idleTimeoutMs >= 0f && stopDecayMs > 0f)
        this.deadZone = deadZone
        this.sensitivity = sensitivity
        this.rangePixels = rangePixels
        this.smoothingMs = smoothingMs
        this.idleTimeoutMs = idleTimeoutMs
        this.stopDecayMs = stopDecayMs
    }
}
