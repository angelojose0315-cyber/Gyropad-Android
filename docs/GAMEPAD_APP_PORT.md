# Gamepad — Native Android Port

## Product name
The Android application display name is **Gamepad**. The repository and Kotlin package names remain unchanged for compatibility with the existing project.

## Source behavior
The native touch-aim engine is being ported from the user's Gyropad Glass 2.3.1 userscript. This is a native implementation, not an APK wrapper around JavaScript.

Ported aim response:
- Per-sample relative swipe input, normalized to the 16.67 ms reference frame.
- 4–50 ms sample interval clamp.
- 50 px full-deflection reference distance.
- Precision curve default 0.98 (range 0.80–1.60).
- Flick strength default 1.45× (range 1.00–3.50×).
- Flick activation threshold default 0.14 (range 0.05–0.50).
- Direct right-stick sample output; no accumulating stale deltas.
- Explicit recenter while a finger remains down and neutral output on release/cancel.

## Required Android integration
1. Keep a stable MotionEvent pointer ID for each active control.
2. Pass the elapsed time between consecutive samples for the aim pointer to `TouchController.moveAim`.
3. Schedule `TouchController.recenterAim(pointerId)` after 55 ms without a new sample; cancel/restart that timeout on each move.
4. Always call `endAim(pointerId)` on ACTION_UP, ACTION_POINTER_UP, ACTION_CANCEL, lost overlay focus, or service shutdown.
5. Persist the three flick/precision settings in app preferences and expose controls in the settings screen.
6. Send the reducer state through the Shizuku/uinput Xbox-compatible helper. Do not substitute browser Gamepad API or Accessibility gesture injection.

## Build and compatibility
The current repository has a separate Android source archive and a JVM core module. The core module can be unit-tested independently. A successful core test does not prove that the Android overlay, Shizuku helper, or official GeForce NOW app accepts controller input; those require device testing.
