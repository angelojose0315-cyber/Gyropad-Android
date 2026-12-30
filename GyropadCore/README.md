# GyropadCore

Platform-neutral touch-to-gamepad state logic.

## Aim model

The right touch surface is intended to be a **relative, continuous aim pad**, not a visible right-stick knob. The core now converts finger velocity (pixels per second) into a right-stick rate command instead of accumulating every swipe delta until the axis saturates.

- Velocity mapping is linear; there is no acceleration curve.
- A short exponential filter smooths event-to-event jitter.
- `tickAim(elapsedMillis)` provides idle decay while the finger remains down. The Android layer must call it from a frame/update loop (roughly 60–120 Hz), because Android does not emit move events for a stationary finger.
- Releasing the active pointer immediately centers the right stick.
- Pointer IDs prevent unrelated fingers from steering the camera.
- Left stick retains circular dead-zone normalization.
- Buttons retain explicit held/released state.
- `releaseAll()` clears all controls; call it on ACTION_CANCEL, overlay shutdown, and helper disconnect.

## Transport status

This module is platform-neutral. It does **not** yet create an Xbox-compatible Android input device, connect to iAdb, or send Linux uinput events. The Android app/transport must implement `GamepadEventSink` and verify the exact axis/button mapping against the target device. GeForce NOW compatibility and COD Mobile-like feel remain unverified until tested on-device.
