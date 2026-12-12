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
import com.gyropad.android.shizuku.ShizukuUinputBackend

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var backend: ShizukuUinputBackend

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        backend = ShizukuUinputBackend(this)
        backend.onStatus = { message -> runOnUiThread { status.text = message } }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 36, 28, 24)
            gravity = Gravity.CENTER_HORIZONTAL
        }
        root.addView(TextView(this).apply { text = "GYROPAD ANDROID"; textSize = 24f })
        root.addView(TextView(this).apply {
            text = "M1 test: start Shizuku and grant permission, then request virtual Xbox registration."
            textSize = 15f; setPadding(0, 18, 0, 18)
        })
        status = TextView(this).apply { text = "Status: not connected"; textSize = 14f; setPadding(0, 12, 0, 12) }
        root.addView(status)
        root.addView(actionButton("1. Allow display over other apps") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        })
        root.addView(actionButton("2. Connect Shizuku / register Xbox pad") { backend.connect() })
        root.addView(actionButton("3. Start touch overlay (prototype only)") {
            if (Settings.canDrawOverlays(this)) startService(Intent(this, GyropadOverlayService::class.java))
            else status.text = "Allow display-over-other-apps permission first"
        })
        root.addView(actionButton("Stop overlay and Shizuku backend") {
            stopService(Intent(this, GyropadOverlayService::class.java))
            backend.stop()
            status.text = "Stopped"
        })
        setContentView(root)
    }

    override fun onDestroy() {
        backend.stop()
        super.onDestroy()
    }

    private fun actionButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; setOnClickListener { action() }
    }
}