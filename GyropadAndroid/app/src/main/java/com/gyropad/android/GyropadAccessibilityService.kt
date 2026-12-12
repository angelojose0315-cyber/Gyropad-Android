package com.gyropad.android

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

/** Retained only for compatibility with the original prototype; not used for gamepad transport. */
class GyropadAccessibilityService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
}