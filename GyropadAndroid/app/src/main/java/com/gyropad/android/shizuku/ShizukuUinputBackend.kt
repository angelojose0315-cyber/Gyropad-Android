package com.gyropad.android.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import rikka.shizuku.Shizuku

/** Shizuku/uinput transport bootstrap. Device-side uinput CLI/schema still needs verification. */
class ShizukuUinputBackend(context: Context) {
    companion object { private const val REQUEST_CODE = 7401 }

    var onStatus: ((String) -> Unit)? = null
    private var remote: IUinputService? = null
    private var listenerRegistered = false
    private val args = Shizuku.UserServiceArgs(
        ComponentName(context.applicationContext.packageName, UinputUserService::class.java.name)
    ).daemon(false).processNameSuffix("gyropad-uinput").debuggable(false).version(2)

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            if (binder == null) {
                onStatus?.invoke("Shizuku connected, but the gamepad service returned no binder")
                return
            }
            val svc = IUinputService.Stub.asInterface(binder)
            if (svc == null) {
                onStatus?.invoke("Shizuku connected, but the gamepad service interface is unavailable")
                return
            }
            remote = svc
            val started = runCatching { svc.start(registerJson()) }
            onStatus?.invoke(
                when {
                    started.isFailure -> "Service started, but uinput launch failed: ${started.exceptionOrNull()?.message ?: "unknown error"}"
                    started.getOrDefault(false) -> "Shizuku service bound; uinput process started (device registration not yet verified)"
                    else -> "Shizuku service bound, but uinput process did not start"
                }
            )
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            remote = null
            onStatus?.invoke("Shizuku user service disconnected")
        }
    }

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { code, result ->
        if (code == REQUEST_CODE) {
            if (result == PackageManager.PERMISSION_GRANTED) {
                onStatus?.invoke("Shizuku permission granted; binding gamepad service…")
                bind()
            } else {
                onStatus?.invoke("Shizuku permission denied. Open Shizuku and authorize Gyropad.")
            }
        }
    }

    fun connect() {
        try {
            if (!listenerRegistered) {
                Shizuku.addRequestPermissionResultListener(permissionListener)
                listenerRegistered = true
            }
            if (!Shizuku.pingBinder()) {
                onStatus?.invoke("Shizuku binder is not reachable. Check that Shizuku says Running.")
                return
            }
            onStatus?.invoke("Shizuku detected. Checking Gyropad permission…")
            when (Shizuku.checkSelfPermission()) {
                PackageManager.PERMISSION_GRANTED -> {
                    onStatus?.invoke("Permission already granted; binding gamepad service…")
                    bind()
                }
                else -> {
                    onStatus?.invoke("Requesting Shizuku authorization. Approve the prompt if it appears…")
                    Shizuku.requestPermission(REQUEST_CODE)
                }
            }
        } catch (t: Throwable) {
            onStatus?.invoke("Shizuku connection error: ${t.javaClass.simpleName}: ${t.message ?: "no details"}")
        }
    }

    fun stop() {
        if (listenerRegistered) {
            runCatching { Shizuku.removeRequestPermissionResultListener(permissionListener) }
            listenerRegistered = false
        }
        runCatching { remote?.destroy() }
        runCatching { Shizuku.unbindUserService(args, connection, true) }
        remote = null
    }

    private fun bind() {
        onStatus?.invoke("Binding Gyropad gamepad service through Shizuku…")
        try {
            Shizuku.bindUserService(args, connection)
        } catch (t: Throwable) {
            onStatus?.invoke("Shizuku bind failed: ${t.javaClass.simpleName}: ${t.message ?: "no details"}")
        }
    }

    private fun registerJson() =
        """{"id":1,"command":"register","name":"Microsoft X-Box 360 pad","vid":1118,"pid":654,"bus":"usb","configuration":[{"type":"UI_SET_EVBIT","data":["EV_KEY"]},{"type":"UI_SET_KEYBIT","data":["BTN_A","BTN_B","BTN_X","BTN_Y","BTN_TL","BTN_TR","BTN_SELECT","BTN_START"]},{"type":"UI_SET_EVBIT","data":["EV_ABS"]},{"type":"UI_SET_ABSBIT","data":["ABS_X","ABS_Y","ABS_RX","ABS_RY","ABS_Z","ABS_RZ","ABS_HAT0X","ABS_HAT0Y"]}],"abs_info":[{"code":"ABS_X","info":{"value":0,"minimum":-32768,"maximum":32767,"fuzz":0,"flat":0,"resolution":0}},{"code":"ABS_Y","info":{"value":0,"minimum":-32768,"maximum":32767,"fuzz":0,"flat":0,"resolution":0}},{"code":"ABS_RX","info":{"value":0,"minimum":-32768,"maximum":32767,"fuzz":0,"flat":0,"resolution":0}},{"code":"ABS_RY","info":{"value":0,"minimum":-32768,"maximum":32767,"fuzz":0,"flat":0,"resolution":0}},{"code":"ABS_Z","info":{"value":0,"minimum":0,"maximum":255,"fuzz":0,"flat":0,"resolution":0}},{"code":"ABS_RZ","info":{"value":0,"minimum":0,"maximum":255,"fuzz":0,"flat":0,"resolution":0}},{"code":"ABS_HAT0X","info":{"value":0,"minimum":-1,"maximum":1,"fuzz":0,"flat":0,"resolution":0}},{"code":"ABS_HAT0Y","info":{"value":0,"minimum":-1,"maximum":1,"fuzz":0,"flat":0,"resolution":0}}]}"""
}
