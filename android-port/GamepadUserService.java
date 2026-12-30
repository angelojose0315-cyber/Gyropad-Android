package com.gyropad.android;

import android.content.Context;
import android.util.Log;
import androidx.annotation.Keep;

/** Shell-UID UserService launched and managed by iAdb. */
@Keep
public final class GamepadUserService extends IGamepadService.Stub {
    private static final String TAG = "GamepadUinput";
    private volatile boolean created = false;
    private volatile int deviceFd = -1;
    private volatile int touchDeviceFd = -1;
    private volatile int touchWidth = 0;
    private volatile int touchHeight = 0;
    private volatile boolean touchDown = false;
    private volatile String lastError = "none";
    private volatile boolean nativeLibraryLoaded = false;

    @Keep public GamepadUserService() { super(); Log.i(TAG, "GamepadUserService constructor entered"); }
    @Keep public GamepadUserService(Context context) { this(); }

    private native int nativeCreate();
    private native boolean nativeSend(int fd, int buttons, float lx, float ly, float rx, float ry, float lt, float rt);
    private native void nativeDestroy(int fd);
    private native int nativeCreateTouch(int width, int height);
    private native boolean nativeSendTouch(int fd, boolean down, int x, int y, int width, int height);
    private native void nativeDestroyTouch(int fd);

    @Override public synchronized boolean startDevice() {
        if (created && deviceFd >= 0) return true;
        try {
            if (!nativeLibraryLoaded) { System.loadLibrary("gamepad_uinput"); nativeLibraryLoaded = true; }
            deviceFd = nativeCreate();
            created = deviceFd >= 0;
            lastError = created ? "none" : "nativeCreate errno=" + (-deviceFd);
            Log.i(TAG, "uinput create result fd=" + deviceFd + " error=" + lastError);
            return created;
        } catch (Throwable t) {
            lastError = t.getClass().getName() + ": " + (t.getMessage() == null ? "no detail" : t.getMessage());
            Log.e(TAG, "Unable to create uinput device: " + lastError, t);
            created = false; deviceFd = -1; return false;
        }
    }

    @Override public synchronized void sendState(int buttons, float leftX, float leftY, float rightX, float rightY, float leftTrigger, float rightTrigger) {
        final int fd = deviceFd;
        if (!created || fd < 0) return;
        try {
            if (!nativeSend(fd, buttons, clampAxis(leftX), clampAxis(leftY), clampAxis(rightX), clampAxis(rightY),
                    clampTrigger(leftTrigger), clampTrigger(rightTrigger))) {
                lastError = "nativeSend failed while writing uinput events";
                Log.e(TAG, lastError);
            } else if (!"none".equals(lastError)) {
                lastError = "none";
            }
        } catch (Throwable t) {
            Log.e(TAG, "uinput event write failed", t);
            lastError = "nativeSend: " + t.getClass().getSimpleName() + ": " + t.getMessage();
        }
    }

    @Override public synchronized boolean startTouchDevice(int width, int height) {
        if (width <= 0 || height <= 0) { lastError = "invalid touchscreen dimensions"; return false; }
        if (touchDeviceFd >= 0 && touchWidth == width && touchHeight == height) return true;
        stopTouchDevice();
        try {
            if (!nativeLibraryLoaded) { System.loadLibrary("gamepad_uinput"); nativeLibraryLoaded = true; }
            touchDeviceFd = nativeCreateTouch(width, height);
            if (touchDeviceFd < 0) {
                lastError = "virtual touchscreen create errno=" + (-touchDeviceFd);
                Log.e(TAG, lastError); return false;
            }
            touchWidth = width; touchHeight = height; touchDown = false;
            Log.i(TAG, "Virtual touchscreen created: " + width + "x" + height + " fd=" + touchDeviceFd);
            return true;
        } catch (Throwable t) {
            lastError = "touchscreen create: " + t.getClass().getSimpleName() + ": " + t.getMessage();
            Log.e(TAG, lastError, t); touchDeviceFd = -1; return false;
        }
    }

    @Override public synchronized boolean sendTouch(boolean down, int x, int y, int width, int height) {
        final int fd = touchDeviceFd;
        if (fd < 0 || width != touchWidth || height != touchHeight) return false;
        try {
            boolean ok = nativeSendTouch(fd, down, x, y, width, height);
            if (ok) touchDown = down;
            else lastError = "virtual touchscreen event write failed";
            return ok;
        } catch (Throwable t) {
            lastError = "touchscreen event: " + t.getClass().getSimpleName() + ": " + t.getMessage();
            Log.e(TAG, lastError, t); return false;
        }
    }

    @Override public synchronized void stopTouchDevice() {
        final int fd = touchDeviceFd;
        if (fd >= 0) try {
            if (touchDown) nativeSendTouch(fd, false, 0, 0, touchWidth, touchHeight);
            nativeDestroyTouch(fd);
        } catch (Throwable t) { Log.w(TAG, "Virtual touchscreen destroy failed", t); }
        touchDeviceFd = -1; touchWidth = 0; touchHeight = 0; touchDown = false;
    }

    private static float clampAxis(float value) { return Float.isFinite(value) ? Math.max(-1.0f, Math.min(1.0f, value)) : 0.0f; }
    private static float clampTrigger(float value) { return Float.isFinite(value) ? Math.max(0.0f, Math.min(1.0f, value)) : 0.0f; }

    @Override public synchronized void stopDevice() {
        final int fd = deviceFd;
        if (fd >= 0) try { nativeDestroy(fd); } catch (Throwable t) { Log.w(TAG, "uinput destroy failed", t); }
        deviceFd = -1; created = false;
    }

    @Override public String status() {
        return "uid=" + android.system.Os.getuid() + ", pid=" + android.system.Os.getpid()
                + ", uinput=" + (created ? "connected" : "disconnected")
                + ", touchscreen=" + (touchDeviceFd >= 0 ? touchWidth + "x" + touchHeight : "disconnected")
                + ", error=" + lastError;
    }

    @Override public void destroy() {
        Log.i(TAG, "Destroying iAdb GamepadUserService");
        stopTouchDevice();
        stopDevice();
        System.exit(0);
    }
}
