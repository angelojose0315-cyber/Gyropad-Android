package com.gyropad.android

import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView

/** Temporary visual overlay. Touch-to-gamepad event mapping is not connected in M1. */
class GyropadOverlayService : Service() {
    private lateinit var wm: WindowManager
    private val views = mutableListOf<View>()

    override fun onCreate() {
        super.onCreate()
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return }
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        addControl("GYROPAD", 58, 58, Gravity.TOP or Gravity.END, 18, 100)
        addControl("LEFT STICK", 130, 130, Gravity.BOTTOM or Gravity.START, 36, 150)
        addControl("AIM • SWIPE", 300, 220, Gravity.BOTTOM or Gravity.END, 24, 40)
        addControl("A   B   X   Y", 180, 64, Gravity.BOTTOM or Gravity.END, 24, 280)
    }

    private fun addControl(label: String, width: Int, height: Int, gravity: Int, x: Int, y: Int) {
        val view = TextView(this).apply {
            text = label; textSize = 14f; this.gravity = Gravity.CENTER; setTextColor(Color.WHITE)
            this.background = GradientDrawable().apply {
                cornerRadius = 24f; setColor(0xaa354252.toInt()); setStroke(2, 0x88ffffff.toInt())
            }
            setOnTouchListener { _, event -> event.actionMasked == MotionEvent.ACTION_DOWN ||
                event.actionMasked == MotionEvent.ACTION_MOVE || event.actionMasked == MotionEvent.ACTION_UP ||
                event.actionMasked == MotionEvent.ACTION_CANCEL
            }
        }
        val p = WindowManager.LayoutParams(width, height, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT).apply { this.gravity = gravity; this.x = x; this.y = y }
        wm.addView(view, p); views.add(view)
    }

    override fun onDestroy() {
        views.forEach { runCatching { wm.removeView(it) } }; views.clear()
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
}