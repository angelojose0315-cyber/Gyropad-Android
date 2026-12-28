package com.gyropad.android

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import rikka.shizuku.Shizuku

/** Owns the app-to-shell Binder connection and the complete virtual-pad state. */
object GamepadBridge {
    private const val TAG = "GamepadBridge"
    const val A=1 shl 0; const val B=1 shl 1; const val X=1 shl 2; const val Y=1 shl 3
    const val LB=1 shl 4; const val RB=1 shl 5; const val LT=1 shl 6; const val RT=1 shl 7
    const val SELECT=1 shl 8; const val START=1 shl 9; const val L3=1 shl 10; const val R3=1 shl 11
    const val UP=1 shl 12; const val DOWN=1 shl 13; const val LEFT=1 shl 14; const val RIGHT=1 shl 15

    private val handler = Handler(Looper.getMainLooper())
    @Volatile private var remote: IGamepadService? = null
    @Volatile private var buttonMask=0
    @Volatile private var lx=0f; @Volatile private var ly=0f
    @Volatile private var rx=0f; @Volatile private var ry=0f
    @Volatile var status="Not connected"; private set
    @Volatile private var bound=false
    private var args: Shizuku.UserServiceArgs?=null
    private var generation=0

    private val timeout = Runnable {
        if (bound && remote == null) {
            status = "Shizuku did not start GamepadUserService (API ${runCatching { Shizuku.getVersion() }.getOrDefault(-1)}). Open Shizuku > Logs and look for 'unable to start service' or 'GamepadUserService'. Check that the installed Gamepad APK is the latest build, then reconnect."
            Log.e(TAG, status)
        }
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        remote=null; bound=false; generation++
        handler.removeCallbacks(timeout)
        status="Shizuku stopped or its Binder died. Start Shizuku and reconnect."
        Log.e(TAG,status)
    }

    private val connection=object: ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            handler.removeCallbacks(timeout)
            if (service == null || !service.isBinderAlive) {
                remote=null; bound=false; status="Shizuku returned an invalid gamepad Binder."
                Log.e(TAG,status); return
            }
            val api=IGamepadService.Stub.asInterface(service)
            remote=api
            try {
                service.linkToDeath({
                    remote=null
                    bound=false
                    status="Gamepad shell process died. Tap Connect to restart it."
                    Log.e(TAG,status)
                }, 0)
            } catch (t:Throwable) { Log.w(TAG,"Could not link gamepad Binder death",t) }
            try {
                if (api == null) throw IllegalStateException("AIDL interface could not be created")
                if (!api.startDevice()) {
                    status="Shizuku shell service started, but virtual controller creation failed: ${api.status()}. Check /dev/uinput access."
                    Log.e(TAG,status)
                    return
                }
                val detail=api.status()
                status=if (detail.contains("uinput=connected")) "Connected • $detail"
                    else "Service started but device is not ready • $detail"
                publish()
                Log.i(TAG,"Gamepad service ready: $detail")
            } catch (t: Throwable) {
                remote=null
                status="Gamepad service startup failed: ${t.javaClass.simpleName}: ${t.message}"
                Log.e(TAG,status,t)
            }
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            remote=null; bound=false; handler.removeCallbacks(timeout)
            status="Shizuku gamepad service disconnected. Reconnect to continue."
            Log.w(TAG,status)
        }
    }

    @Synchronized fun bind(context: Context) {
        try {
            if (!Shizuku.pingBinder()) { status="Shizuku Binder is unavailable. Open Shizuku, start its service, and retry."; return }
            if (Shizuku.isPreV11()) { status="Shizuku API v11 or newer is required for UserService."; return }
            if (Shizuku.checkSelfPermission()!=PackageManager.PERMISSION_GRANTED) {
                status="Shizuku permission is not granted. Grant it and tap Connect again."; return
            }
            val active = remote
            if (active?.asBinder()?.isBinderAlive == true) {
                try {
                    if (active.startDevice()) {
                        status = "Connected • ${active.status()}"
                        publish()
                    } else {
                        status = "Shizuku service is bound, but virtual controller startup failed: ${active.status()}. Tap Connect to retry after checking the Shizuku log."
                    }
                } catch (t: Throwable) {
                    status = "Shizuku controller retry failed: ${t.javaClass.simpleName}: ${t.message}"
                    Log.e(TAG, status, t)
                }
                return
            }
            if (bound) {
                try { args?.let { Shizuku.unbindUserService(it,connection,true) } } catch (t:Throwable) {
                    Log.w(TAG,"Cleaning stale service binding",t)
                }
                bound=false; remote=null
            }
            generation++
            val current=Shizuku.UserServiceArgs(ComponentName(context,GamepadUserService::class.java))
                .processNameSuffix("gamepad")
                .tag("com.gyropad.android.gamepad-uinput")
                .version(5)
                .debuggable(true)
                .daemon(false)
            args=current
            status="Requesting Shizuku shell service…"
            bound=true
            Shizuku.removeBinderDeadListener(binderDeadListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
            handler.removeCallbacks(timeout)
            handler.postDelayed(timeout,30_000L)
            Log.i(TAG, "Binding Shizuku UserService: component=${current}, api=${Shizuku.getVersion()}, uid=${Shizuku.getUid()}")
            Shizuku.bindUserService(current,connection)
        } catch (t:Throwable) {
            bound=false; remote=null; handler.removeCallbacks(timeout)
            status="Shizuku bind failed: ${t.javaClass.simpleName}: ${t.message}"
            Log.e(TAG,status,t)
        }
    }

    @Synchronized fun unbind() {
        handler.removeCallbacks(timeout)
        try { publishNeutral(); remote?.stopDevice() } catch (t:Throwable) { Log.w(TAG,"Stopping virtual pad",t) }
        try { args?.let { if(bound) Shizuku.unbindUserService(it,connection,true) } } catch (t:Throwable) {
            Log.w(TAG,"Unbind failed",t)
        }
        bound=false; remote=null; args=null
        status="Disconnected"
    }

    @Synchronized fun setButton(bit:Int,pressed:Boolean) {
        buttonMask=if(pressed) buttonMask or bit else buttonMask and bit.inv(); publish()
    }
    @Synchronized fun setLeft(x:Float,y:Float) { lx=x.coerceIn(-1f,1f); ly=y.coerceIn(-1f,1f); publish() }
    @Synchronized fun setRight(x:Float,y:Float) { rx=x.coerceIn(-1f,1f); ry=y.coerceIn(-1f,1f); publish() }
    @Synchronized fun publishNeutral() { buttonMask=0; lx=0f; ly=0f; rx=0f; ry=0f; publish() }
    @Synchronized private fun publish() {
        WirelessAdbBridge.sendState(buttonMask,lx,ly,rx,ry)
        try { remote?.sendState(buttonMask,lx,ly,rx,ry) }
        catch(t:Throwable) {
            status="Controller input channel failed: ${t.message}"
            Log.e(TAG,status,t); remote=null
        }
    }
}