package com.gyropad.android.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import rikka.shizuku.Shizuku

/** M1 transport bootstrap. The target device must confirm uinput CLI/schema support. */
class ShizukuUinputBackend(private val context: Context) {
    companion object { private const val REQUEST_CODE = 7401 }

    var onStatus: ((String) -> Unit)? = null
    private var remote: IUinputService? = null
    private val args = Shizuku.UserServiceArgs(
        ComponentName(context.packageName, UinputUserService::class.java.name)
    ).daemon(false).processNameSuffix("gyropad-uinput").debuggable(false).version(1)

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val svc = IUinputService.Stub.asInterface(binder)
            remote = svc
            val ok = runCatching { svc.start(registerJson()) }.getOrDefault(false)
            onStatus?.invoke(if (ok) "uinput process started; registration command sent" else "uinput process failed to start")
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            remote = null
            onStatus?.invoke("Shizuku service disconnected")
        }
    }

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { code, result ->
        if (code == REQUEST_CODE) {
            if (result == PackageManager.PERMISSION_GRANTED) bind()
            else onStatus?.invoke("Shizuku permission denied")
        }
    }

    fun connect() {
        Shizuku.addRequestPermissionResultListener(permissionListener)
        if (!Shizuku.pingBinder()) {
            onStatus?.invoke("Shizuku is not running")
            return
        }
        if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) bind()
        else {
            onStatus?.invoke("Requesting Shizuku permission")
            Shizuku.requestPermission(REQUEST_CODE)
        }
    }

    fun stop() {
        Shizuku.removeRequestPermissionResultListener(permissionListener)
        runCatching { remote?.destroy() }
        runCatching { Shizuku.unbindUserService(args, connection, true) }
        remote = null
    }

    private fun bind() {
        onStatus?.invoke("Connecting to Shizuku shell service")
        runCatching { Shizuku.bindUserService(args, connection) }
            .onFailure { onStatus?.invoke("Shizuku bind failed: " + it.message) }
    }

    private fun registerJson() =
        """{"id":1,"command":"register","name":"Microsoft X-Box 360 pad","vid":1118,"pid":654,"bus":"usb","configuration":[{"type":"UI_SET_EVBIT","data":["EV_KEY"]},{"type":"UI_SET_KEYBIT","data":["BTN_A","BTN_B","BTN_X","BTN_Y","BTN_TL","BTN_TR","BTN_SELECT","BTN_START"]},{"type":"UI_SET_EVBIT","data":["EV_ABS"]},{"type":"UI_SET_ABSBIT","data":["ABS_X","ABS_Y","ABS_RX","ABS_RY","ABS_Z","ABS_RZ","ABS_HAT0X","ABS_HAT0Y"]}],"abs_info":[{"code":"ABS_X","info":{"value":0,"minimum":-32768,"maximum":32767,"fuzz":0,"flat":0,"resolution":0}},{"code":"ABS_Y","info":{"value":0,"minimum":-32768,"maximum":32767,"fuzz":0,"flat":0,"resolution":0}},{"code":"ABS_RX","info":{"value":0,"minimum":-32768,"maximum":32767,"fuzz":0,"flat":0,"resolution":0}},{"code":"ABS_RY","info":{"value":0,"minimum":-32768,"maximum":32767,"fuzz":0,"flat":0,"resolution":0}},{"code":"ABS_Z","info":{"value":0,"minimum":0,"maximum":255,"fuzz":0,"flat":0,"resolution":0}},{"code":"ABS_RZ","info":{"value":0,"minimum":0,"maximum":255,"fuzz":0,"flat":0,"resolution":0}},{"code":"ABS_HAT0X","info":{"value":0,"minimum":-1,"maximum":1,"fuzz":0,"flat":0,"resolution":0}},{"code":"ABS_HAT0Y","info":{"value":0,"minimum":-1,"maximum":1,"fuzz":0,"flat":0,"resolution":0}}]}"""
}