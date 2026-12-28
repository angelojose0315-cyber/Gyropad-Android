package com.gyropad.android

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

class MainActivity : Activity() {
    private lateinit var statusText: TextView
    private val permissionListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == 1001 && grantResult == PackageManager.PERMISSION_GRANTED) {
            GamepadBridge.bind(this)
            refreshStatus()
        } else {
            statusText.text = "Shizuku permission denied"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Shizuku.addRequestPermissionResultListener(permissionListener)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 36, 28, 24)
            gravity = Gravity.CENTER_HORIZONTAL
        }
        root.addView(TextView(this).apply {
            text = "GAMEPAD"
            textSize = 26f
            setTextColor(0xff20242b.toInt())
        })
        root.addView(TextView(this).apply {
            text = "Touch-only virtual Xbox controller for GeForce NOW. Shizuku must be running."
            textSize = 15f
            setPadding(0, 18, 0, 12)
        })
        statusText = TextView(this).apply { text = "Shizuku: checking…"; setPadding(0, 8, 0, 14) }
        root.addView(statusText)
        root.addView(actionButton("1. Allow display over other apps") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        })
        root.addView(actionButton("2. Connect Shizuku virtual Xbox controller") {
            if (!Shizuku.pingBinder()) {
                statusText.text = "Shizuku is not running. Start it first."
            } else if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                GamepadBridge.bind(this); refreshStatus()
            } else {
                Shizuku.requestPermission(1001)
            }
        })
        root.addView(actionButton("3. Start touch controls") {
            if (Settings.canDrawOverlays(this)) startService(Intent(this, GyropadOverlayService::class.java))
            else statusText.text = "Allow display-over-other-apps permission first."
        })
        root.addView(actionButton("Stop controls and disconnect") {
            stopService(Intent(this, GyropadOverlayService::class.java))
            GamepadBridge.unbind(); refreshStatus()
        })
        setContentView(root)
    }

    override fun onResume() { super.onResume(); refreshStatus() }
    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permissionListener)
        super.onDestroy()
    }

    private fun refreshStatus() {
        statusText.text = "Shizuku: " + if (Shizuku.pingBinder()) "running" else "not running" +
            "\nController: " + GamepadBridge.status
    }

    private fun actionButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; setOnClickListener { action() }
    }
}