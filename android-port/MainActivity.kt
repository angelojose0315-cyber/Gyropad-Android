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
import com.iadb.Iadb

class MainActivity : Activity() {
    private lateinit var statusText: TextView
    private val statusHandler=Handler(Looper.getMainLooper())
    private val statusRefresh=object:Runnable {
        override fun run() {
            if(!isFinishing) { refreshStatus();statusHandler.postDelayed(this,1500L) }
        }
    }

    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        val content=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(24,28,24,24)
            gravity=Gravity.CENTER_HORIZONTAL
        }
        content.addView(TextView(this).apply {
            text="GAMEPAD";textSize=26f;setTextColor(0xff20242b.toInt())
        })
        content.addView(TextView(this).apply {
            text="Touch-only virtual Xbox controller for GeForce NOW"
            textSize=15f;setPadding(0,12,0,12)
        })
        statusText=TextView(this).apply {
            text="Connect to iAdb to start the virtual controller"
            textSize=14f;setPadding(0,8,0,14)
        }
        content.addView(statusText)
        content.addView(TextView(this).apply {
            text="iADB CONNECTION";textSize=17f;setPadding(0,12,0,4)
        })
        content.addView(TextView(this).apply {
            text="1. Install and open iAdb.\n2. Enable Android Wireless debugging and start the iAdb service.\n3. Return here and tap Connect to iAdb.\n4. Approve Gyropad's shell permission request."
            textSize=13f
        })
        content.addView(actionButton("Open iAdb") {
            val launch=packageManager.getLaunchIntentForPackage("com.iadb.helper")
            if(launch!=null) startActivity(launch)
            else statusText.text="iAdb is not installed. Install it from Google Play first."
        })
        content.addView(actionButton("Connect / reconnect iAdb controller") {
            statusText.text="Connecting to iAdb…"
            GamepadBridge.connect(this)
            refreshStatus()
        })
        content.addView(TextView(this).apply {
            text="TOUCH CONTROLS";textSize=17f;setPadding(0,18,0,4)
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
            GamepadBridge.unbind()
            refreshStatus()
        })
        setContentView(ScrollView(this).apply { isFillViewport=true;addView(content) })
    }

    override fun onResume() {
        super.onResume()
        statusHandler.removeCallbacks(statusRefresh)
        statusHandler.post(statusRefresh)
    }
    override fun onPause() {
        statusHandler.removeCallbacks(statusRefresh)
        super.onPause()
    }
    override fun onDestroy() {
        statusHandler.removeCallbacks(statusRefresh)
        super.onDestroy()
    }
    private fun refreshStatus() {
        val server=try { if(Iadb.pingBinder()) "running" else "not running" }
            catch(_:Throwable) { "unavailable" }
        statusText.text="iAdb: $server\nController: ${GamepadBridge.status}"
    }
    private fun actionButton(label:String,action:()->Unit)=Button(this).apply {
        text=label;isAllCaps=false;setOnClickListener { action() }
    }
}