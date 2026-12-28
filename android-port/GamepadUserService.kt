package com.gyropad.android

import android.content.Context
import android.os.RemoteException
import android.util.Log
import androidx.annotation.Keep

/**
 * Shizuku UserService. This class is instantiated in the Shizuku shell process.
 * It owns the uinput device; the overlay process only sends controller state.
 */
@Keep
class GamepadUserService : IGamepadService.Stub {
    @Volatile private var created = false
    @Volatile private var deviceFd = -1
    @Volatile private var lastError = "none"
    @Volatile private var nativeLibraryLoaded = false

    @Keep
    constructor() : super() {
        Log.i(TAG, "GamepadUserService created without Context")
    }

    @Keep
    constructor(context: Context) : super() {
        Log.i(TAG, "GamepadUserService created with package context")
    }

    private external fun nativeCreate(): Int
    private external fun nativeSend(fd: Int, buttons: Int, lx: Float, ly: Float, rx: Float, ry: Float): Boolean
    private external fun nativeDestroy(fd: Int)

    @Synchronized
    override fun startDevice(): Boolean {
        if (created && deviceFd >= 0) return true
        return try {
            if (!nativeLibraryLoaded) {
                System.loadLibrary("gamepad_uinput")
                nativeLibraryLoaded = true
            }
            deviceFd = nativeCreate()
            created = deviceFd >= 0
            lastError = if (created) "none" else "nativeCreate errno=${-deviceFd}"
            Log.i(TAG, "uinput create result fd=$deviceFd error=$lastError")
            created
        } catch (t: Throwable) {
            lastError = "${t.javaClass.simpleName}: ${t.message ?: "no detail"}"
            Log.e(TAG, "Unable to create uinput device: $lastError", t)
            created = false
            deviceFd = -1
            false
        }
    }

    override fun sendState(buttons: Int, leftX: Float, leftY: Float, rightX: Float, rightY: Float) {
        val fd = deviceFd
        if (!created || fd < 0) return
        try {
            nativeSend(fd, buttons, leftX.coerceIn(-1f, 1f), leftY.coerceIn(-1f, 1f),
                rightX.coerceIn(-1f, 1f), rightY.coerceIn(-1f, 1f))
        } catch (t: Throwable) {
            Log.e(TAG, "uinput event write failed", t)
        }
    }

    @Synchronized
    override fun stopDevice() {
        val fd = deviceFd
        if (fd >= 0) {
            try { nativeDestroy(fd) } catch (t: Throwable) { Log.w(TAG, "uinput destroy failed", t) }
        }
        deviceFd = -1
        created = false
    }

    override fun status(): String =
        "uid=" + android.system.Os.getuid() + ", pid=" + android.system.Os.getpid() +
            ", uinput=" + (if (created) "connected" else "disconnected") + ", error=" + lastError

    override fun destroy() {
        stopDevice()
        System.exit(0)
    }

    companion object {
        private const val TAG = "GamepadUinput"
    }
}