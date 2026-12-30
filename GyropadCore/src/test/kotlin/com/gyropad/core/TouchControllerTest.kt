package com.gyropad.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TouchControllerTest {
    private class RecordingSink : GamepadEventSink {
        val states = mutableListOf<GamepadState>()
        override fun publish(state: GamepadState) { states += state }
        override fun close() = Unit
    }

    @Test fun unrelatedPointerCannotMoveAim() {
        val sink = RecordingSink()
        val controller = TouchController(sink)
        controller.beginAim(7)
        controller.moveAim(8, 30f, 0f, 16)
        assertEquals(0f, sink.states.last().rightX)
        controller.endAim(7)
    }

    @Test fun releaseImmediatelyCentersAim() {
        val sink = RecordingSink()
        val controller = TouchController(sink)
        controller.beginAim(1)
        controller.moveAim(1, 20f, 0f, 16)
        controller.endAim(1)
        assertEquals(0f, sink.states.last().rightX)
        assertEquals(0f, sink.states.last().rightY)
    }

    @Test fun idleTickDecaysAimWhileFingerRemainsDown() {
        val sink = RecordingSink()
        val controller = TouchController(sink, rangePixels = 100f)
        controller.beginAim(1)
        controller.moveAim(1, 40f, 0f, 16)
        val before = sink.states.last().rightX
        controller.tickAim(50)
        val after = sink.states.last().rightX
        assertTrue(before > 0f)
        assertTrue(after < before)
        assertTrue(after >= 0f)
    }
}
