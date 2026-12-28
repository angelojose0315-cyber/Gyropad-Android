package com.gyropad.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TouchControllerStateTest {
    private class RecordingSink : GamepadEventSink {
        val states = mutableListOf<GamepadState>()
        override fun publish(state: GamepadState) { states += state }
        override fun close() { }
        val latest: GamepadState get() = states.last()
    }

    @Test fun leftStickReleaseAlwaysReturnsToCenter() {
        val sink = RecordingSink()
        val controller = TouchController(sink)
        controller.leftStick(0.9f, -0.6f)
        assertTrue(sink.latest.leftX > 0f)
        assertTrue(sink.latest.leftY < 0f)
        controller.releaseLeftStick()
        assertEquals(0f, sink.latest.leftX)
        assertEquals(0f, sink.latest.leftY)
    }

    @Test fun aimIgnoresMovementFromNonOwningPointer() {
        val sink = RecordingSink()
        val controller = TouchController(sink)
        controller.beginAim(7)
        controller.moveAim(8, 30f, 0f)
        assertEquals(0f, sink.latest.rightX)
        controller.moveAim(7, 30f, 0f)
        assertTrue(sink.latest.rightX > 0f)
    }

    @Test fun endingAimRecentersBothAxes() {
        val sink = RecordingSink()
        val controller = TouchController(sink)
        controller.beginAim(2)
        controller.moveAim(2, 30f, -20f)
        controller.endAim(2)
        assertEquals(0f, sink.latest.rightX)
        assertEquals(0f, sink.latest.rightY)
    }

    @Test fun releaseAllClearsButtonsSticksAndAimOwnership() {
        val sink = RecordingSink()
        val controller = TouchController(sink)
        controller.leftStick(1f, 0f)
        controller.beginAim(3)
        controller.moveAim(3, 25f, 10f)
        controller.setButton(Button.A, true)
        controller.releaseAll()
        assertEquals(GamepadState(), sink.latest)
        controller.moveAim(3, 20f, 0f)
        assertEquals(0f, sink.latest.rightX)
    }

    @Test fun buttonsCanBeHeldIndependently() {
        val sink = RecordingSink()
        val controller = TouchController(sink)
        controller.setButton(Button.A, true)
        controller.setButton(Button.B, true)
        controller.setButton(Button.A, false)
        assertEquals(setOf(Button.B), sink.latest.buttons)
    }

    @Test fun staleAimPointerCannotEndCurrentGesture() {
        val sink = RecordingSink()
        val controller = TouchController(sink)
        controller.beginAim(1)
        controller.beginAim(2)
        controller.endAim(1)
        controller.moveAim(2, 25f, 0f)
        assertTrue(sink.latest.rightX > 0f)
    }
}
