package com.gyropad.android

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.util.Log
import com.iadb.Iadb

/** iAdb-backed shell Binder connection and virtual controller state. */
object GamepadBridge {
    private const val TAG = "GamepadBridge"
    private const val REQUEST_CODE = 4107
    const val A=1 shl 0; const val B=1 shl 1; const val X=1 shl 2; const val Y=1 shl 3
    const val LB=1 shl 4; const val RB=1 shl 5; const val LT=1 shl 6; const val RT=1 shl 7
    const val SELECT=1 shl 8; const val START=1 shl 9; const val L3=1 shl 10; const val R3=1 shl 11
    const val UP=1 shl 12; const val DOWN=1 shl 13; const val LEFT=1 shl 14; const val RIGHT=1 shl 15
    private const val ALL_BUTTONS = 0xffff

    @Volatile private var remote: IGamepadService? = null
    @Volatile private var buttonMask=0
    @Volatile private var lx=0f; @Volatile private var ly=0f
    @Volatile private var rx=0f; @Volatile private var ry=0f
    @Volatile private var lt=0f; @Volatile private var rt=0f
    @Volatile var status="iAdb not connected"; private set
    @Volatile private var bound=false
    private var args: Iadb.UserServiceArgs?=null
    private var listenersRegistered=false

    private fun safeAxis(value: Float): Float = if (value.isFinite()) value.coerceIn(-1f, 1f) else 0f
    private fun safeTrigger(value: Float): Float = if (value.isFinite()) value.coerceIn(0f, 1f) else 0f

    private val receivedListener = Iadb.OnBinderReceivedListener {
        status="iAdb service detected. Checking permission…"
        requestPermissionOrBind()
    }
    private val deadListener = Iadb.OnBinderDeadListener {
        remote=null; bound=false
        clearLocalState()
        status="iAdb server stopped. Start iAdb and reconnect."
        Log.e(TAG,status)
    }
    private val permissionListener = Iadb.OnRequestPermissionResultListener { requestCode, result ->
        if(requestCode==REQUEST_CODE && result==PackageManager.PERMISSION_GRANTED) {
            bindUserService()
        } else if(requestCode==REQUEST_CODE) {
            status="iAdb permission denied. Grant shell access in iAdb and reconnect."
        }
    }

    private val connection=object: ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            if(service==null || !service.isBinderAlive) {
                remote=null;bound=false;status="iAdb returned an invalid gamepad Binder.";return
            }
            val api=IGamepadService.Stub.asInterface(service)
            remote=api
            try {
                if(!api.startDevice()) {
                    status="iAdb shell started, but virtual controller creation failed: ${api.status()}. Check /dev/uinput access."
                    Log.e(TAG,status);return
                }
                status="Connected • ${api.status()}"
                publish()
                Log.i(TAG,"iAdb gamepad service ready: ${api.status()}")
            } catch(t:Throwable) {
                remote=null
                status="iAdb gamepad startup failed: ${t.javaClass.simpleName}: ${t.message}"
                Log.e(TAG,status,t)
            }
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            remote=null;bound=false
            clearLocalState()
            status="iAdb gamepad service disconnected. Reconnect to continue."
            Log.w(TAG,status)
        }
    }

    @Synchronized fun connect(context: Context) {
        try {
            if(!listenersRegistered) {
                Iadb.addBinderReceivedListenerSticky(receivedListener)
                Iadb.addBinderDeadListener(deadListener)
                Iadb.addRequestPermissionResultListener(permissionListener)
                listenersRegistered=true
            }
            if(android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R) {
                status="iAdb requires Android 11 or newer.";return
            }
            if(!Iadb.pingBinder()) {
                status="iAdb server not detected. Open iAdb, enable Wireless debugging, and start its service."
                return
            }
            requestPermissionOrBind()
        } catch(t:Throwable) {
            status="iAdb connection error: ${t.javaClass.simpleName}: ${t.message}"
            Log.e(TAG,status,t)
        }
    }

    private fun requestPermissionOrBind() {
        try {
            if(!Iadb.pingBinder()) {
                status="iAdb server is not running. Open iAdb and start its service.";return
            }
            if(Iadb.checkSelfPermission()!=PackageManager.PERMISSION_GRANTED) {
                status="Requesting iAdb shell permission…"
                Iadb.requestPermission(REQUEST_CODE)
                return
            }
            bindUserService()
        } catch(t:Throwable) {
            status="iAdb permission check failed: ${t.javaClass.simpleName}: ${t.message}"
            Log.e(TAG,status,t)
        }
    }

    @Synchronized private fun bindUserService() {
        try {
            if(remote?.asBinder()?.isBinderAlive==true) {
                val active=remote!!
                if(active.startDevice()) {
                    status="Connected • ${active.status()}";publish()
                } else status="Controller startup failed: ${active.status()}"
                return
            }
            if(bound) {
                runCatching { args?.let { Iadb.unbindUserService(it,connection,false) } }
                bound=false;remote=null
            }
            val current=Iadb.UserServiceArgs(ComponentName("com.gyropad.android","com.gyropad.android.GamepadUserService"))
                .processNameSuffix("gamepad")
                .tag("com.gyropad.android.gamepad-uinput")
                .version(7)
                .debuggable(true)
                .daemon(false)
            args=current
            bound=true
            status="Starting virtual Xbox controller through iAdb…"
            Iadb.bindUserService(current,connection)
        } catch(t:Throwable) {
            bound=false;remote=null
            status="iAdb UserService bind failed: ${t.javaClass.simpleName}: ${t.message}"
            Log.e(TAG,status,t)
        }
    }

    @Synchronized fun unbind() {
        try { stopVirtualTouchscreen(); publishNeutral();remote?.stopDevice() } catch(t:Throwable) { Log.w(TAG,"Stopping virtual pad",t) }
        try { args?.let { if(bound) Iadb.unbindUserService(it,connection,true) } } catch(t:Throwable) {
            Log.w(TAG,"iAdb unbind failed",t)
        }
        bound=false;remote=null;args=null;status="Disconnected"
    }

    @Synchronized private fun clearLocalState() {
        buttonMask=0;lx=0f;ly=0f;rx=0f;ry=0f;lt=0f;rt=0f
    }

    /** Creates a separate Android-classified virtual touchscreen for controlled routing tests. */
    @Synchronized fun startVirtualTouchscreen(width: Int, height: Int): Boolean {
        return try {
            val api = remote ?: run { status = "Connect iAdb before starting the virtual touchscreen."; return false }
            val ok = api.startTouchDevice(width, height)
            status = if (ok) "Virtual touchscreen ready (" + width + "x" + height + "); controller remains connected."
                else "Virtual touchscreen creation failed: " + api.status()
            ok
        } catch (t: Throwable) {
            status = "Virtual touchscreen startup failed: " + t.javaClass.simpleName + ": " + t.message
            Log.e(TAG, status, t); false
        }
    }

    private val touchOutputThread = android.os.HandlerThread("TouchpadTouchOutput").apply { start() }
    private val touchOutputHandler = android.os.Handler(touchOutputThread.looper)
    @Volatile private var touchOutputFailed = false

    fun queueVirtualTouch(down: Boolean, x: Int, y: Int, width: Int, height: Int) {
        touchOutputHandler.post {
            try {
                val api = remote
                if (api == null || !api.sendTouch(down, x, y, width, height)) {
                    touchOutputFailed = true
                    Log.w(TAG, "Virtual touchscreen event was not accepted")
                } else touchOutputFailed = false
            } catch (t: Throwable) {
                touchOutputFailed = true
                Log.e(TAG, "Virtual touchscreen output failed", t)
            }
        }
    }
    @Synchronized fun sendVirtualTouch(down: Boolean, x: Int, y: Int, width: Int, height: Int): Boolean {
        return try { remote?.sendTouch(down, x, y, width, height) == true }
        catch (t: Throwable) { Log.e(TAG, "Virtual touchscreen event failed", t); false }
    }

    @Synchronized fun stopVirtualTouchscreen() {
        try { remote?.stopTouchDevice() } catch (t: Throwable) { Log.w(TAG, "Stopping virtual touchscreen", t) }
    }
    @Synchronized fun setButton(bit:Int,pressed:Boolean) {
        if (bit == LT) lt = if (pressed) 1f else 0f
        else if (bit == RT) rt = if (pressed) 1f else 0f
        else if (bit != 0 && bit and ALL_BUTTONS == bit) {
            buttonMask=if(pressed) buttonMask or bit else buttonMask and bit.inv()
        }
        publish()
    }
    @Synchronized fun setLeft(x:Float,y:Float) { lx=safeAxis(x);ly=safeAxis(y);publish() }
    @Synchronized fun setRight(x:Float,y:Float) { rx=safeAxis(x);ry=safeAxis(y);publish() }
    @Synchronized fun setTriggers(left:Float,right:Float) { lt=safeTrigger(left);rt=safeTrigger(right);publish() }
    @Synchronized fun publishNeutral() { clearLocalState();publish() }
    // Controller IPC must never run on the overlay/UI thread. A synchronous
    // Binder transaction at 60 Hz can stall MotionEvent delivery and create
    // the exact stop-start/oversteer behaviour this touchpad is meant to avoid.
    private val outputThread = android.os.HandlerThread("TouchpadControllerOutput").apply {
        start()
        // Controller reports are latency-sensitive. Give the dedicated IPC writer
        // display-thread priority so it is not delayed behind ordinary background work.
        runCatching { android.os.Process.setThreadPriority(threadId, android.os.Process.THREAD_PRIORITY_DISPLAY) }
    }
    private val outputHandler = android.os.Handler(outputThread.looper)
    @Volatile private var outputQueued = false
    private var outputVersion = 0L
    private val outputTask = Runnable {
        val target: IGamepadService?
        val buttons: Int
        val leftX: Float; val leftY: Float
        val rightX: Float; val rightY: Float
        val leftTrigger: Float; val rightTrigger: Float
        synchronized(this) {
            target = remote
            buttons = buttonMask
            leftX = lx; leftY = ly
            rightX = rx; rightY = ry
            leftTrigger = lt; rightTrigger = rt
            outputQueued = false
        }
        try {
            target?.sendState(buttons,leftX,leftY,rightX,rightY,leftTrigger,rightTrigger)
        } catch(t:Throwable) {
            synchronized(this) {
                if (remote === target) {
                    status="Controller input channel failed: ${t.message}"
                    Log.e(TAG,status,t)
                    remote=null
                    clearLocalState()
                }
            }
        }
    }

    @Synchronized private fun publish() {
        if (outputQueued) return
        outputQueued = true
        outputHandler.post(outputTask)
    }
}
