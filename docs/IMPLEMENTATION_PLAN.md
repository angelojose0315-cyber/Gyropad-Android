# Gyropad Android — Touchscreen Gamepad Architecture

## Target

A touchscreen-only Android overlay that emits events through a Shizuku-launched shell helper into a Linux uinput virtual Xbox 360 controller. The initial target device is the Infinix GT 30 Pro 5G running Android 16.

## Confirmed device facts

The device diagnostic supplied by the project owner shows:

- Shizuku helper starts as shell UID 2000.
- Android registers a virtual device named `Microsoft X-Box 360 pad`.
- The registered device has GAMEPAD and JOYSTICK sources.
- Android loads `/system/usr/keylayout/Vendor_045e_Product_028e.kl`.
- The reported mappings include A/B/X/Y, LB/RB, Start/Select/Mode, X/Y/Z/RZ axes, LTRIGGER/RTRIGGER and HAT_X/HAT_Y.

This confirms virtual-device creation and Android registration on this phone. It does not yet confirm that GeForce NOW accepts the device's events.

## Runtime architecture

1. **Gyropad UI process**
   - Requests Shizuku permission.
   - Starts/stops a foreground overlay service.
   - Owns the customizable layout and settings.
   - Sends normalized control state to the privileged helper.

2. **Shizuku shell helper (UID 2000)**
   - Loads the native uinput bridge.
   - Creates one Xbox 360-compatible virtual device.
   - Receives button and axis state updates.
   - Releases all held controls on disconnect, service stop or process failure.

3. **Touch input layer**
   - Left joystick: absolute position relative to its base; radial clamp and configurable dead zone.
   - Right swipe pad: relative finger deltas accumulated into right-stick position; no acceleration; configurable sensitivity and recenter behavior.
   - Buttons: press on touch-down, release on touch-up/cancel.
   - Multi-touch pointer IDs must be tracked independently.

4. **Layout editor**
   - Drag, resize and reposition each control.
   - Persist normalized coordinates and dimensions.
   - Save/restore layouts; provide a reset-to-default action.
   - Keep edit mode separate from gameplay mode.

## Initial Xbox 360 event mapping

Use the Android key layout reported by the owner's device as the source of truth. Confirm exact Linux event codes against the selected uinput profile before implementation.

- Face buttons: BTN_A / BTN_B / BTN_X / BTN_Y (Linux codes 0x130, 0x131, 0x133, 0x134).
- Bumpers: BTN_TL / BTN_TR (0x136, 0x137).
- Stick clicks: BTN_THUMBL / BTN_THUMBR (0x13D, 0x13E).
- Start / Select / Guide: BTN_START / BTN_SELECT / BTN_MODE.
- Left stick: ABS_X / ABS_Y.
- Right stick: use the ABS_Z / ABS_RZ axes expected by the device key layout.
- Triggers: use the ABS_Z / ABS_RZ mapping only after checking the complete profile's axis allocation; avoid collisions with right-stick axes.
- D-pad: ABS_HAT0X / ABS_HAT0Y.

The exact uinput axis list and ranges must match the tested Xbox 360 profile. Add an automated mapping test and an on-device diagnostics screen before calling the controller implementation complete.

## Milestones

### M0 — Repository and build baseline
- Keep the existing source archive and current main branch intact.
- Develop on the `touchscreen-gamepad-engine` branch.
- Make the project build reproducibly with GitHub Actions.

### M1 — Virtual device engine
- Integrate a minimal Shizuku shell helper and native uinput bridge.
- Create/destroy the virtual device.
- Expose explicit APIs for button down/up and axis updates.
- Add a diagnostics page showing helper state, device identity and last event.

### M2 — Touch controls
- Implement left analog joystick.
- Implement right swipe-to-right-stick with acceleration disabled.
- Implement face buttons, bumpers, triggers, D-pad, Start and Select.
- Ensure all controls release on ACTION_CANCEL and overlay teardown.

### M3 — Overlay and customization
- Foreground overlay permission and service lifecycle.
- Edit/game modes.
- Drag/resize controls, normalized coordinate storage and Save/Reset.
- Sensitivity and dead-zone settings.

### M4 — Device and GeForce NOW validation
- Confirm Android input test receives every button and axis.
- Confirm GeForce NOW detects the virtual controller.
- Validate movement, aiming, simultaneous touch and release behavior in a game.

## Safety and reliability requirements

- Do not use AccessibilityService gesture injection as the controller transport.
- Never grab or suppress a phone's internal input device as a source.
- Do not claim GeForce NOW compatibility until it is tested in the official app.
- Release all pressed buttons and center all axes whenever the helper disconnects.
- Keep Shizuku permission and overlay permission explanations visible to the user.
- Treat the MIT-licensed Android Virtual Gamepad project as a technical reference; preserve its license and attribution if any code is reused.
