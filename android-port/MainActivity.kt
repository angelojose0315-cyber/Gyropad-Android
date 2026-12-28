package com.gyropad.android

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

class MainActivity : Activity() {
    private lateinit var statusText: TextView
    private lateinit var hostField: EditText
    private lateinit var pairPortField: EditText
    private lateinit var codeField: EditText
    private lateinit var connectPortField: EditText
    private lateinit var nsd: NsdManager
    private val discoveryListeners = mutableListOf<NsdManager.DiscoveryListener>()
    private val foundServices = mutableSetOf<String>()
    private val statusHandler=Handler(Looper.getMainLooper())
    private val statusRefresh=object:Runnable {
        override fun run() { if(!isFinishing) { refreshStatus(); statusHandler.postDelayed(this,1500L) } }
    }
    private val permissionListener=Shizuku.OnRequestPermissionResultListener { requestCode,grantResult ->
        if(requestCode==1001 && grantResult==PackageManager.PERMISSION_GRANTED) {
            GamepadBridge.bind(this); refreshStatus()
        } else statusText.text="Shizuku permission denied."
    }

    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        nsd=getSystemService(NSD_SERVICE) as NsdManager
        Shizuku.addRequestPermissionResultListener(permissionListener)
        val content=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(24,28,24,24);gravity=Gravity.CENTER_HORIZONTAL }
        content.addView(TextView(this).apply { text="GAMEPAD";textSize=26f;setTextColor(0xff20242b.toInt()) })
        content.addView(TextView(this).apply { text="Touch-only virtual Xbox controller for GeForce NOW";textSize=15f;setPadding(0,12,0,12) })
        statusText=TextView(this).apply { text="Choose a connection method";textSize=14f;setPadding(0,8,0,14) }
        content.addView(statusText)
        content.addView(TextView(this).apply { text="WIRELESS ADB • QUICK CONNECT";textSize=17f;setPadding(0,12,0,4) })
        content.addView(TextView(this).apply { text="1. Turn on Wireless debugging in Developer options.\n2. Tap Find ADB ports below.\n3. Open Pair device with pairing code in Android Settings and enter only the 6-digit code here. Gyropad finds both ports automatically.";textSize=13f })
        hostField=field("Phone IP (detected automatically)","")
        pairPortField=field("Pairing port (automatic)","")
        codeField=field("6-digit pairing code","")
        codeField.inputType=2
        connectPortField=field("Connection port (automatic)","")
        connectPortField.inputType=2
        content.addView(hostField);content.addView(pairPortField);content.addView(codeField);content.addView(connectPortField)
        content.addView(actionButton("Find ADB ports automatically") { discoverAdbServices() })
        content.addView(actionButton("Open Wireless debugging settings") {
            try { startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }
            catch(_:Throwable) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        })
        content.addView(actionButton("Pair & connect virtual controller") {
            val host=hostField.text.toString().trim()
            val pp=pairPortField.text.toString().trim().toIntOrNull()
            val code=codeField.text.toString().trim()
            val cp=connectPortField.text.toString().trim().toIntOrNull()
            if(host.isBlank()||pp==null||code.length!=6||cp==null) statusText.text="First find ADB ports, then enter the 6-digit pairing code."
            else {
                statusText.text="Pairing and starting virtual controller…"
                WirelessAdbBridge.pairAndStart(this,host,pp,code,cp) { message -> runOnUiThread { statusText.text=message } }
            }
        })
        content.addView(TextView(this).apply { text="SHIZUKU FALLBACK";textSize=17f;setPadding(0,18,0,4) })
        content.addView(actionButton("Connect / reconnect Shizuku controller") {
            if(!Shizuku.pingBinder()) statusText.text="Shizuku is not running."
            else if(Shizuku.checkSelfPermission()==PackageManager.PERMISSION_GRANTED) { GamepadBridge.bind(this);refreshStatus() }
            else Shizuku.requestPermission(1001)
        })
        content.addView(actionButton("Allow display over other apps") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:$packageName")))
        })
        content.addView(actionButton("Start touch controls") {
            if(Settings.canDrawOverlays(this)) startService(Intent(this,GyropadOverlayService::class.java))
            else statusText.text="Allow display-over-other-apps permission first."
        })
        content.addView(actionButton("Stop controls and disconnect") {
            stopService(Intent(this,GyropadOverlayService::class.java))
            GamepadBridge.unbind();WirelessAdbBridge.disconnect();refreshStatus()
        })
        setContentView(ScrollView(this).apply { isFillViewport=true;addView(content) })
    }

    private fun discoverAdbServices() {
        stopAdbDiscovery()
        foundServices.clear()
        pairPortField.setText("")
        connectPortField.setText("")
        hostField.setText("")
        statusText.text="Searching this Wi-Fi network for Android Wireless debugging…"
        startDiscovery("_adb-tls-pairing._tcp.", "pairing")
        startDiscovery("_adb-tls-connect._tcp.", "connection")
    }

    private fun startDiscovery(type:String, label:String) {
        val listener=object:NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType:String) {}
            override fun onServiceFound(serviceInfo:NsdServiceInfo) {
                if(!serviceInfo.serviceType.contains(type.removeSuffix("."),ignoreCase=true)) return
                @Suppress("DEPRECATION")
                nsd.resolveService(serviceInfo,object:NsdManager.ResolveListener {
                    override fun onResolveFailed(info:NsdServiceInfo,errorCode:Int) {
                        runOnUiThread { statusText.text="Found ADB $label service, but couldn't resolve it. Keep Wireless debugging enabled and retry." }
                    }
                    override fun onServiceResolved(info:NsdServiceInfo) {
                        val address=info.host?.hostAddress ?: return
                        runOnUiThread {
                            hostField.setText(address)
                            if(label=="pairing") pairPortField.setText(info.port.toString())
                            else connectPortField.setText(info.port.toString())
                            foundServices.add(label)
                            statusText.text=if(foundServices.contains("pairing") && foundServices.contains("connection"))
                                "ADB ports found. Open Pair device with pairing code, then enter its 6-digit code."
                            else "Found ADB $label port. Looking for the other port…"
                        }
                    }
                })
            }
            override fun onServiceLost(serviceInfo:NsdServiceInfo) {}
            override fun onDiscoveryStopped(serviceType:String) {}
            override fun onStartDiscoveryFailed(serviceType:String,errorCode:Int) {
                runCatching { nsd.stopServiceDiscovery(this) }
            }
            override fun onStopDiscoveryFailed(serviceType:String,errorCode:Int) {}
        }
        discoveryListeners.add(listener)
        try { nsd.discoverServices(type,NsdManager.PROTOCOL_DNS_SD,listener) }
        catch(t:Throwable) { statusText.text="ADB discovery couldn't start: ${t.message}" }
    }

    private fun stopAdbDiscovery() {
        discoveryListeners.toList().forEach { listener -> runCatching { nsd.stopServiceDiscovery(listener) } }
        discoveryListeners.clear()
    }

    override fun onResume() { super.onResume();statusHandler.removeCallbacks(statusRefresh);statusHandler.post(statusRefresh) }
    override fun onPause() { statusHandler.removeCallbacks(statusRefresh);super.onPause() }
    override fun onDestroy() { stopAdbDiscovery();Shizuku.removeRequestPermissionResultListener(permissionListener);statusHandler.removeCallbacks(statusRefresh);super.onDestroy() }
    private fun refreshStatus() {
        val shizuku=try { if(Shizuku.pingBinder()) "running" else "not running" } catch(_:Throwable) { "unavailable" }
        statusText.text="Wireless ADB: ${WirelessAdbBridge.status}\nShizuku: $shizuku\nController: ${GamepadBridge.status}"
    }
    private fun field(hintText:String,value:String)=EditText(this).apply { hint=hintText;setText(value);isSingleLine=true;textSize=14f }
    private fun actionButton(label:String,action:()->Unit)=Button(this).apply { text=label;isAllCaps=false;setOnClickListener { action() } }
}