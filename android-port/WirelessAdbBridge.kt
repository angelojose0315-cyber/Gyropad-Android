package com.gyropad.android

import android.content.Context
import android.util.Log
import io.github.rhythmcache.adb.AdbClient
import io.github.rhythmcache.adb.FileKeyProvider
import kotlinx.coroutines.runBlocking
import java.io.DataOutputStream
import java.io.File
import java.net.Socket

/** Wireless Debugging ADB transport. Shell UID starts the uinput daemon; app sends live states over loopback. */
object WirelessAdbBridge {
    private const val TAG="WirelessAdb"
    private const val REMOTE="/data/local/tmp/gyropad_uinputd"
    private const val PORT=39173
    @Volatile private var socket:Socket?=null
    @Volatile private var output:DataOutputStream?=null
    @Volatile var status:String="Not paired"; private set

    fun pairAndStart(context:Context,host:String,pairPort:Int,code:String,connectPort:Int,callback:(String)->Unit){
        Thread {
            try {
                callback("Pairing with Android Wireless Debugging…")
                val keyFile=File(context.filesDir,"wireless-adb/adbkey")
                keyFile.parentFile?.mkdirs()
                val keys=FileKeyProvider(keyFile,identityComment="gyropad@android")
                runBlocking {
                    val paired=AdbClient.pairTls(host,pairPort,code,keys)
                    if(paired.isFailure) throw paired.exceptionOrNull() ?: IllegalStateException("ADB pairing failed")
                    callback("Paired. Connecting to the shell service…")
                    AdbClient.connectTls(host,connectPort,keys).use { client ->
                        val helper=File(context.cacheDir,"gamepad_uinputd")
                        context.assets.open("gamepad_uinputd").use { input->helper.outputStream().use { input.copyTo(it) } }
                        client.sync.push(helper.inputStream(),REMOTE)
                        val launch=client.shell("chmod 755 $REMOTE; pkill -f 'gyropad_uinputd $PORT' >/dev/null 2>&1 || true; nohup $REMOTE $PORT >/data/local/tmp/gyropad_uinputd.log 2>&1 </dev/null & sleep 1; cat /data/local/tmp/gyropad_uinputd.log")
                        if(!launch.isSuccess && launch.stderrText.isNotBlank()) throw IllegalStateException(launch.stderrText)
                    }
                }
                val s=Socket("127.0.0.1",PORT)
                socket=s;output=DataOutputStream(s.getOutputStream())
                status="Connected • Wireless ADB shell • port $PORT"
                callback(status)
                sendState(0,0f,0f,0f,0f)
                Log.i(TAG,status)
            } catch(t:Throwable) {
                status="Wireless ADB failed: ${t.javaClass.simpleName}: ${t.message}"
                Log.e(TAG,status,t);callback(status)
            }
        } .start()
    }

    @Synchronized fun sendState(buttons:Int,lx:Float,ly:Float,rx:Float,ry:Float){
        try {
            val out=output ?: return
            out.writeInt(buttons);out.writeFloat(lx);out.writeFloat(ly);out.writeFloat(rx);out.writeFloat(ry);out.flush()
        } catch(t:Throwable){status="Wireless ADB controller socket lost: ${t.message}";Log.e(TAG,status,t);disconnect()}
    }
    @Synchronized fun disconnect(){
        try{sendState(0,0f,0f,0f,0f)}catch(_:Throwable){}
        try{socket?.close()}catch(_:Throwable){}
        socket=null;output=null
        if(status.startsWith("Connected"))status="Disconnected"
    }
}