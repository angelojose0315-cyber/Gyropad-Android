# Gyropad Android — Touchscreen Gamepad Architecture

## Target

A touchscreen-only Android overlay that emits events through a Shizuku-launched shell helper into a Linux uinput virtual Xbox 360 controller. Initial target: Infinix GT 30 Pro 5G, Android 16.

## Confirmed device facts

The owner's diagnostics show:

- Shizuku helper runs as shell UID 2000.
- Android registers `Microsoft X-Box 360 pad`.
- Device classes include GAMEPAD and JOYSTICK.
- Android loads `/system/usr/keylayout/Vendor_045e_Product_028e.kl`.
- The key layout exposes A/B/X/Y, LB/RB, Start/Select/Mode, stick axes, trigger axes and HAT_X/HAT_Y.

This confirms virtual-device creation and Android registration on this phone. GeForce NOW event acceptance remains untested.

## Runtime architecture

1. **Gyropad UI process:** requests Shizuku permission, manages the overlay and layout, and sends normalized control state to the helper.
2. **Shizuku shell helper (UID 2000):** loads the native uinput bridge, creates one Xbox 360-compatible device, receives button/axis updates, and releases all controls on disconnect or shutdown.
3. **Touch input layer:**
   - Left joystick: absolute position relative to its base, radial clamp and configurable dead zone.
   - Right swipe pad: relative finger deltas mapped to right-stick position, no acceleration, configurable sensitivity and recenter behavior.
   - Buttons: press on touch-down, release on touch-up/cancel.
   - Track multi-touch pointer IDs independently.
4. **Layout editor:** drag, resize and reposition controls; persist normalized coordinates and dimensions; Save/Reset; separate edit and gameplay modes.

## Initial Xbox 360 event mapping

Use the Xbox 360 profile and the device's reported Android key layout as the source of truth. Linux evdev codes and Android MotionEvent axis IDs are different namespaces; do not copy Android axis IDs into uinput event codes.

- Face buttons: BTN_A / BTN_B / BTN_X / BTN_Y (Linux codes 0x130, 0x131, 0x133, 0x134).
- Bumpers: BTN_TL / BTN_TR (0x136, 0x137).
- Stick clicks: BTN_THUMBL / BTN_THUMBR (0x13D, 0x13E).
- Start / Select / Guide: BTN_START / BTN_SELECT / BTN_MODE.
- Left stick: ABS_X / ABS_Y.
- Right stick: ABS_RX / ABS_RY.
- Analog triggers: ABS_Z / ABS_RZ.
- D-pad: ABS_HAT0X / ABS_HAT0Y.

The Android key layout maps the resulting Linux events to Android's X/Y/Z/RZ and LTRIGGER/RTRIGGER axes. Confirm actual values with the app's Input Test before implementing the full overlay.

## Milestones

### M0 — Repository and build baseline
- Preserve the existing source archive and `main` branch.
- Develop on `touchscreen-gamepad-engine`.
- Make the project build reproducibly with GitHub Actions.

### M1 — Virtual device engine
- Integrate a minimal Shizuku shell helper and native uinput bridge.
- Create/destroy the virtual device.
- Expose button down/up and axis update APIs.
- Add diagnostics for helper state, device identity and last event.

### M2 — Touch controls
- Implement left analog joystick.
- Implement right swipe-to-right-stick with acceleration disabled.
- Implement face buttons, bumpers, triggers, D-pad, Start and Select.
- Release all controls on ACTION_CANCEL and overlay teardown.

### M3 — Overlay and customization
- Foreground overlay service and permission flow.
- Edit/game modes.
- Drag/resize controls, normalized coordinate storage, Save/Reset.
- Sensitivity and dead-zone settings.

### M4 — Device and GeForce NOW validation
- Confirm Android Input Test receives each button and axis.
- Confirm GeForce NOW detects the virtual controller.
- Validate movement, aiming, multi-touch and release behavior in-game.

## Reliability and safety

- Do not use AccessibilityService gesture injection as the controller transport.
- Never grab or suppress a phone's internal input device as a source.
- Do not claim GeForce NOW compatibility until tested in the official app.
- Release all pressed buttons and center axes whenever the helper disconnects.
- Explain Shizuku and overlay permissions clearly.
- Treat the MIT-licensed Android Virtual Gamepad project as a technical reference; preserve its license and attribution if code is reused.
