# GyropadCore

Platform-neutral touch-to-gamepad state logic. This source milestone is not yet connected to Android's Shizuku/uinput transport or overlay. The Android app must implement GamepadEventSink using the tested Xbox 360 uinput profile.

- Left stick: circular dead zone and radial clamp.
- Right swipe: direct delta-to-axis mapping, no acceleration.
- Pointer IDs: unrelated fingers cannot move the aim stick.
- Buttons: held state with explicit press/release.
- releaseAll(): clears buttons and centers axes; call on ACTION_CANCEL, overlay shutdown and helper disconnect.

Confirm the exact Linux-to-Android axis mapping with an input test before wiring native transport. GeForce NOW compatibility remains untested.
