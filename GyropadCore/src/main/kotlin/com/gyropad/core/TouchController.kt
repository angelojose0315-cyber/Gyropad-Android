package com.gyropad.core

/** Platform-neutral reducer. Android MotionEvent code supplies stable pointer IDs. */
class TouchController(
    private val sink: GamepadEventSink,
    private var deadZone: Float = 0.12f,
    private var sensitivity: Float = 1f,
    private var rangePixels: Float = 180f,
    private var precisionCurve: Float = 0.98f,
    private var flickStrength: Float = 1.45f,
    private var flickThreshold: Float = 0.14f
) {
    private var state = GamepadState()
    private var aimPointer: Int? = null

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
        state = state.copy(rightX = 0f, rightY = 0f)
        sink.publish(state)
    }

    /**
     * Maps this MotionEvent delta to the right stick using the 2.3.1
     * velocity-sensitive flick curve. elapsedMs should be the interval
     * between this sample and the previous sample for the same pointer.
     */
    @Synchronized
    fun moveAim(pointerId: Int, dx: Float, dy: Float, elapsedMs: Float = AimMath.REFERENCE_FRAME_MS) {
        if (aimPointer != pointerId) return
        val (x, y) = AimMath.delta(
            dx = dx,
            dy = dy,
            elapsedMs = elapsedMs,
            sensitivityX = sensitivity,
            sensitivityY = sensitivity,
            precisionCurve = precisionCurve,
            flickStrength = flickStrength,
            flickThreshold = flickThreshold
        )
        // Direct sample output, matching the browser implementation. Do not
        // accumulate deltas: stale stick values cause aim drift.
        state = state.copy(rightX = x, rightY = y)
        sink.publish(state)
    }

    /** Call after the 2.3.1-style short idle timeout while the finger is held. */
    @Synchronized
    fun recenterAim(pointerId: Int) {
        if (aimPointer != pointerId) return
        state = state.copy(rightX = 0f, rightY = 0f)
        sink.publish(state)
    }

    @Synchronized
    fun endAim(pointerId: Int) {
        if (aimPointer != pointerId) return
        aimPointer = null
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
        state = state.released()
        sink.publish(state)
    }

    @Synchronized
    fun configure(
        deadZone: Float = this.deadZone,
        sensitivity: Float = this.sensitivity,
        rangePixels: Float = this.rangePixels,
        precisionCurve: Float = this.precisionCurve,
        flickStrength: Float = this.flickStrength,
        flickThreshold: Float = this.flickThreshold
    ) {
        require(deadZone >= 0f && deadZone < 1f)
        require(sensitivity > 0f && rangePixels > 0f)
        require(precisionCurve in 0.80f..1.60f)
        require(flickStrength in 1.00f..3.50f)
        require(flickThreshold in 0.05f..0.50f)
        this.deadZone = deadZone
        this.sensitivity = sensitivity
        this.rangePixels = rangePixels
        this.precisionCurve = precisionCurve
        this.flickStrength = flickStrength
        this.flickThreshold = flickThreshold
    }
}
