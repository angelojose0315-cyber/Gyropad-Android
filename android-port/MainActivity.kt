package com.gyropad.android

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

class MainActivity : Activity() {
    private lateinit var statusText: TextView
    private val statusHandler=Handler(Looper.getMainLooper())
    private val statusRefresh=object:Runnable {
        override fun run() { if(!isFinishing) { refreshStatus(); statusHandler.postDelayed(this,1000L) } }
    }
    private val permissionListener=Shizuku.OnRequestPermissionResultListener { requestCode,grantResult ->
        if(requestCode==1001 && grantResult==PackageManager.PERMISSION_GRANTED) {
            GamepadBridge.bind(this); refreshStatus()
        } else {
            statusText.text="Shizuku permission denied. Grant permission in Shizuku and retry."
        }
    }

    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        Shizuku.addRequestPermissionResultListener(permissionListener)
        val content=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(24,28,24,24)
            gravity=Gravity.CENTER_HORIZONTAL
        }
        content.addView(TextView(this).apply {
            text="GAMEPAD"; textSize=26f; setTextColor(0xff20242b.toInt())
        })
        content.addView(TextView(this).apply {
            text="Touch-only virtual Xbox controller for GeForce NOW"
            textSize=15f; setPadding(0,12,0,12)
        })
        statusText=TextView(this).apply {
            text="Checking Shizuku…"; textSize=14f; setPadding(0,8,0,14)
        }
        content.addView(statusText)
        content.addView(actionButton("1. Allow display over other apps") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:$packageName")))
        })
        content.addView(actionButton("2. Connect / reconnect Shizuku controller") {
            if(!Shizuku.pingBinder()) {
                statusText.text="Shizuku is not running. Open Shizuku, start it, then retry."
            } else if(Shizuku.checkSelfPermission()==PackageManager.PERMISSION_GRANTED) {
                GamepadBridge.bind(this); refreshStatus()
            } else Shizuku.requestPermission(1001)
        })
        content.addView(actionButton("3. Start touch controls") {
            if(Settings.canDrawOverlays(this)) startService(Intent(this,GyropadOverlayService::class.java))
            else statusText.text="Allow display-over-other-apps permission first."
        })
        content.addView(actionButton("Stop controls and disconnect") {
            stopService(Intent(this,GyropadOverlayService::class.java))
            GamepadBridge.unbind(); refreshStatus()
        })
        val scroll=ScrollView(this).apply { isFillViewport=true; addView(content) }
        setContentView(scroll)
    }

    override fun onResume() { super.onResume(); statusHandler.removeCallbacks(statusRefresh); statusHandler.post(statusRefresh) }
    override fun onPause() { statusHandler.removeCallbacks(statusRefresh); super.onPause() }
    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permissionListener)
        statusHandler.removeCallbacks(statusRefresh)
        super.onDestroy()
    }

    private fun refreshStatus() {
        val shizuku=try { if(Shizuku.pingBinder()) "running" else "not running" } catch(_:Throwable) { "unavailable" }
        statusText.text="Shizuku: $shizuku\nController: ${GamepadBridge.status}"
    }
    private fun actionButton(label:String,action:()->Unit)=Button(this).apply {
        text=label; isAllCaps=false; setOnClickListener { action() }
    }
}