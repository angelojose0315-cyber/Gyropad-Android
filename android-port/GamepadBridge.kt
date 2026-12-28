package com.gyropad.android

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.os.IBinder
import android.util.Log
import rikka.shizuku.Shizuku

/**
 * App-process bridge to the shell-process uinput device.
 * All touch controls publish one complete state to avoid stuck buttons/axes.
 */
object GamepadBridge {
    private const val TAG = "GamepadBridge"
    const val A = 1 shl 0
    const val B = 1 shl 1
    const val X = 1 shl 2
    const val Y = 1 shl 3
    const val LB = 1 shl 4
    const val RB = 1 shl 5
    const val LT = 1 shl 6
    const val RT = 1 shl 7
    const val SELECT = 1 shl 8
    const val START = 1 shl 9
    const val L3 = 1 shl 10
    const val R3 = 1 shl 11
    const val UP = 1 shl 12
    const val DOWN = 1 shl 13
    const val LEFT = 1 shl 14
    const val RIGHT = 1 shl 15

    @Volatile private var remote: IGamepadService? = null
    @Volatile private var buttonMask = 0
    @Volatile private var lx = 0f
    @Volatile private var ly = 0f
    @Volatile private var rx = 0f
    @Volatile private var ry = 0f
    @Volatile var status = "Not connected"
        private set

    private lateinit var args: Shizuku.UserServiceArgs
    private var bound = false
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            remote = IGamepadService.Stub.asInterface(service)
            try {
                val ok = remote?.startDevice() == true
                status = if (ok) remote?.status() ?: "Connected" else "uinput device creation failed"
                publish()
            } catch (t: Throwable) {
                status = "Service error: ${t.message}"
                Log.e(TAG, status, t)
            }
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            remote = null
            status = "Shizuku service disconnected"
        }
    }

    fun bind(context: Context) {
        if (bound || !Shizuku.pingBinder()) return
        if (Shizuku.checkSelfPermission() != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            status = "Shizuku permission required"
            return
        }
        args = Shizuku.UserServiceArgs(ComponentName(context, GamepadUserService::class.java))
            .processNameSuffix("gamepad")
            .tag("com.gyropad.android.gamepad-uinput")
            .version(1)
            .daemon(false)
        try {
            Shizuku.bindUserService(args, connection)
            bound = true
            status = "Starting Shizuku gamepad service…"
        } catch (t: Throwable) {
            status = "Bind failed: ${t.message}"
            Log.e(TAG, status, t)
        }
    }

    fun unbind() {
        try { publishNeutral(); remote?.stopDevice() } catch (_: Throwable) {}
        if (bound) {
            try { Shizuku.unbindUserService(args, connection, true) } catch (_: Throwable) {}
        }
        bound = false
        remote = null
        status = "Disconnected"
    }

    @Synchronized fun setButton(bit: Int, pressed: Boolean) {
        buttonMask = if (pressed) buttonMask or bit else buttonMask and bit.inv()
        publish()
    }

    @Synchronized fun setLeft(x: Float, y: Float) {
        lx = x.coerceIn(-1f, 1f); ly = y.coerceIn(-1f, 1f); publish()
    }

    @Synchronized fun setRight(x: Float, y: Float) {
        rx = x.coerceIn(-1f, 1f); ry = y.coerceIn(-1f, 1f); publish()
    }

    @Synchronized fun publishNeutral() {
        buttonMask = 0; lx = 0f; ly = 0f; rx = 0f; ry = 0f; publish()
    }

    @Synchronized private fun publish() {
        try { remote?.sendState(buttonMask, lx, ly, rx, ry) }
        catch (t: Throwable) { status = "Input write failed: ${t.message}" }
    }
}