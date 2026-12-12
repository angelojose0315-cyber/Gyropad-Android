package com.gyropad.android.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import rikka.shizuku.Shizuku

/** Shizuku/uinput transport bootstrap. Device-side uinput CLI/schema still needs verification. */
class ShizukuUinputBackend(context: Context) {
    companion object { private const val REQUEST_CODE = 7401 }

    var onStatus: ((String) -> Unit)? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var bindPending = false
    private var remote: IUinputService? = null
    private var listenerRegistered = false
    private val bindTimeout = Runnable {
        if (bindPending && remote == null) {
            bindPending = false
            onStatus?.invoke(
                "Shizuku did not return the gamepad service binder within 15 seconds. " +
                "Shizuku API ${runCatching { Shizuku.getVersion() }.getOrDefault(-1)}; " +
                "permission=${runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)}. " +
                "Open Shizuku and check its log for a Gyropad UserService startup error."
            )
        }
    }
    private val args = Shizuku.UserServiceArgs(
        ComponentName(context.applicationContext.packageName, UinputUserService::class.java.name)
    ).daemon(false)
        .processNameSuffix("gyropad-uinput")
        .tag("gyropad-uinput-v1")
        .debuggable(true)
        .version(3)

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            bindPending = false
            mainHandler.removeCallbacks(bindTimeout)
            if (binder == null) {
                onStatus?.invoke("Shizuku called onServiceConnected with an empty binder")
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
                    started.isFailure -> "Service connected, but uinput launch failed: ${started.exceptionOrNull()?.javaClass?.simpleName}: ${started.exceptionOrNull()?.message ?: "unknown error"}"
                    started.getOrDefault(false) -> "Shizuku service connected; uinput process started (device registration not yet verified)"
                    else -> "Shizuku service connected, but uinput process did not start"
                }
            )
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            bindPending = false
            mainHandler.removeCallbacks(bindTimeout)
            remote = null
            onStatus?.invoke("Shizuku user service disconnected")
        }
    }

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { code, result ->
        if (code == REQUEST_CODE) {
            if (result == PackageManager.PERMISSION_GRANTED) {
                onStatus?.invoke("Shizuku permission granted; requesting gamepad service…")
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
            onStatus?.invoke("Shizuku detected (API ${Shizuku.getVersion()}). Checking Gyropad permission…")
            when (Shizuku.checkSelfPermission()) {
                PackageManager.PERMISSION_GRANTED -> {
                    onStatus?.invoke("Permission granted; requesting gamepad service…")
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
        bindPending = false
        mainHandler.removeCallbacks(bindTimeout)
        if (listenerRegistered) {
            runCatching { Shizuku.removeRequestPermissionResultListener(permissionListener) }
            listenerRegistered = false
        }
        runCatching { remote?.destroy() }
        runCatching { Shizuku.unbindUserService(args, connection, true) }
        remote = null
        onStatus?.invoke("Shizuku backend stopped")
    }

    private fun bind() {
        if (bindPending) {
            onStatus?.invoke("Shizuku gamepad service request is already pending…")
            return
        }
        bindPending = true
        onStatus?.invoke("Sending gamepad service request to Shizuku…")
        mainHandler.removeCallbacks(bindTimeout)
        mainHandler.postDelayed(bindTimeout, 15_000)
        try {
            Shizuku.bindUserService(args, connection)
        } catch (t: Throwable) {
            bindPending = false
            mainHandler.removeCallbacks(bindTimeout)
            onStatus?.invoke("Shizuku bind failed: ${t.javaClass.simpleName}: ${t.message ?: "no details"}")
        }
    }

    private fun registerJson() =
        """{"id":1,"command":"register","name":"Microsoft X-Box 360 pad","vid":1118,"pid":654,"bus":"usb","configuration":[{"type":"UI_SET_EVBIT","data":["EV_KEY"]},{"type":"UI_SET_KEYBIT","data":["BTN_A","BTN_B","BTN_X","BTN_Y","BTN_TL","BTN_TR","BTN_SELECT","BTN_START"]},{"type":"UI_SET_EVBIT","data":["EV_ABS"]},{"type":"UI_SET_ABSBIT","data":["ABS_X","ABS_Y","ABS_RX","ABS_RY","ABS_Z","ABS_RZ","ABS_HAT0X","ABS_HAT0Y"]}],"abs_info":[{"code":"ABS_X","info":{"value":0,"minimum":-32768,"maximum":32767,"fuzz":0,"flat":0,"resolution":0}},{"code":"ABS_Y","info":{"value":0,"minimum":-32768,"maximum":32767,"fuzz":0,"flat":0,"resolution":0}},{"code":"ABS_RX","info":{"value":0,"minimum":-32768,"maximum":32767,"fuzz":0,"flat":0,"resolution":0}},{"code":"ABS_RY","info":{"value":0,"minimum":-32768,"maximum":32767,"fuzz":0,"flat":0,"resolution":0}},{"code":"ABS_Z","info":{"value":0,"minimum":0,"maximum":255,"fuzz":0,"flat":0,"resolution":0}},{"code":"ABS_RZ","info":{"value":0,"minimum":0,"maximum":255,"fuzz":0,"flat":0,"resolution":0}},{"code":"ABS_HAT0X","info":{"value":0,"minimum":-1,"maximum":1,"fuzz":0,"flat":0,"resolution":0}},{"code":"ABS_HAT0Y","info":{"value":0,"minimum":-1,"maximum":1,"fuzz":0,"flat":0,"resolution":0}}]}"""
}
