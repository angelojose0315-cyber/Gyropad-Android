package com.gyropad.android

import android.util.Log

import android.app.Service
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import org.json.JSONObject
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Glass-style touch overlay based on the Gyropad Glass 2.3.1 layout.
 * Layout coordinates are stored as screen-relative pixels and survive restarts.
 */
class GyropadOverlayService : Service() {
    private lateinit var wm: WindowManager
    private val views = mutableListOf<View>()
    private val controls = linkedMapOf<String, View>()
    private val prefs by lazy { getSharedPreferences("gamepad_layout", MODE_PRIVATE) }
    private var controlsVisible = true
    private var aimKnob: View? = null
    private var aimLastX = 0f
    private var aimLastY = 0f
    private var aimPointer = -1
    private var aimLastTime = 0L
    private var aimDownX = 0f
    private var aimDownY = 0f
    private val inputHandler = Handler(Looper.getMainLooper())
    // Match the reference user.js idle reset: neutralize after a brief pause
    // while held, and immediately when the pointer is released.
    private var aimTargetX = 0f
    private var aimTargetY = 0f
    private var aimOutputX = 0f
    private var aimOutputY = 0f
    private var aimLastMotionAt = 0L
    private val aimFrame = object : Runnable {
        override fun run() {
            if (aimPointer < 0) return
            // Hold the last measured finger velocity across touch-event gaps.
            // Once the finger is genuinely idle, smoothly ramp the virtual stick to zero.
            if (android.os.SystemClock.uptimeMillis() - aimLastMotionAt > 220L) {
                aimTargetX = 0f
                aimTargetY = 0f
            }
            // Time-based low-pass filtering keeps irregular Android MotionEvent
            // delivery from appearing as camera jerks, without a long fixed delay.
            val frameAlpha = (1f - kotlin.math.exp(-16f / 55f)).coerceIn(.15f, .55f)
            aimOutputX += (aimTargetX - aimOutputX) * frameAlpha
            aimOutputY += (aimTargetY - aimOutputY) * frameAlpha
            if (kotlin.math.abs(aimOutputX) < .0002f) aimOutputX = 0f
            if (kotlin.math.abs(aimOutputY) < .0002f) aimOutputY = 0f
            GamepadBridge.setRight(aimOutputX, aimOutputY)
            if (aimOutputX != 0f || aimOutputY != 0f || aimTargetX != 0f || aimTargetY != 0f) {
                inputHandler.postDelayed(this, 16L)
            }
        }
    }
    private var stickPointer = -1
    private val activeButtonPointers = mutableMapOf<String, MutableSet<Int>>()
    private var stickCenterX = 0f
    private var stickCenterY = 0f
    private var stickKnob: View? = null
    private val labels = linkedMapOf(
        "AIM" to "RIGHT AIM TOUCHPAD", "LEFT_STICK" to "LEFT STICK",
        "A" to "A", "B" to "B", "X" to "X", "Y" to "Y",
        "LB" to "LB", "RB" to "RB", "LT" to "LT", "RT" to "RT",
        "SELECT" to "SELECT", "START" to "START", "L3" to "L3", "R3" to "R3",
        "UP" to "DPAD UP", "DOWN" to "DPAD DOWN",
        "LEFT" to "DPAD LEFT", "RIGHT" to "DPAD RIGHT"
    )

    override fun onCreate() {
        super.onCreate()
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return }
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        try {
            buildOverlay()
            Log.i("TouchpadOverlay", "Touch controls started; ${controls.size} controls attached.")
        } catch (t: Throwable) {
            // A failed WindowManager attachment or malformed saved layout must not
            // crash the whole Touchpad process. Remove anything attached so far.
            Log.e("TouchpadOverlay", "Unable to start touch controls", t)
            views.toList().forEach { view ->
                try { wm.removeViewImmediate(view) } catch (_: Throwable) {}
            }
            views.clear()
            controls.clear()
            GamepadBridge.publishNeutral()
            Toast.makeText(
                this,
                "Touch controls could not start: ${t.message ?: t.javaClass.simpleName}",
                Toast.LENGTH_LONG
            ).show()
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_RELOAD_LAYOUT && ::wm.isInitialized) reloadSavedLayout()
        return START_STICKY
    }

    private fun reloadSavedLayout() {
        controls.forEach { (key, view) ->
            val lp = params(placement(key))
            try { wm.updateViewLayout(view, lp) } catch (_: IllegalArgumentException) {}
            view.alpha = prefs.getFloat("${key}_opacity", .30f).coerceIn(.01f, 1f).coerceIn(.01f, 1f)
            applyControlRoundness(key, view)
        }
        updateAimAppearance()
    }

    companion object {
        const val ACTION_RELOAD_LAYOUT = "com.gyropad.android.RELOAD_SAVED_LAYOUT"
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!::wm.isInitialized || controls.isEmpty()) return
        inputHandler.removeCallbacks(aimFrame)
        aimPointer = -1; stickPointer = -1
        GamepadBridge.publishNeutral()
        // Layout coordinates are already stored as normalized screen fractions.
        // Never save the old WindowManager pixel positions during rotation: those
        // pixels belong to the previous orientation and would corrupt the saved
        // landscape layout when divided by the new screen dimensions.
        // Recompute every control from its saved normalized placement instead.
        controls.forEach { (key, view) ->
            val lp = params(placement(key))
            try { wm.updateViewLayout(view, lp) } catch (_: IllegalArgumentException) {}
        }
    }

    private fun screenWidth() = resources.displayMetrics.widthPixels
    private fun screenHeight() = resources.displayMetrics.heightPixels
    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    private data class Placement(val x: Float, val y: Float, val w: Float, val h: Float)

    private val defaults = mapOf(
        "AIM" to Placement(.51f, .47f, .44f, .41f),
        "LEFT_STICK" to Placement(.20f, .62f, .12f, .12f),
        "LB" to Placement(.03f, .10f, .15f, .08f),
        "LT" to Placement(.03f, .01f, .15f, .08f),
        "RB" to Placement(.86f, .10f, .13f, .07f),
        "RT" to Placement(.83f, .00f, .15f, .08f),
        "SELECT" to Placement(.40f, .00f, .08f, .04f),
        "START" to Placement(.52f, .00f, .08f, .04f),
        "Y" to Placement(.70f, .00f, .045f, .08f),
        "A" to Placement(.75f, .00f, .045f, .08f),
        "X" to Placement(.70f, .08f, .045f, .08f),
        "B" to Placement(.76f, .10f, .045f, .08f),
        "R3" to Placement(.91f, .20f, .05f, .09f),
        "UP" to Placement(.09f, .43f, .045f, .09f),
        "LEFT" to Placement(.045f, .53f, .045f, .09f),
        "RIGHT" to Placement(.135f, .53f, .045f, .09f),
        "DOWN" to Placement(.09f, .63f, .045f, .09f),
        "L3" to Placement(.045f, .79f, .045f, .09f)
    )

    private fun placement(key: String): Placement {
        val d = defaults.getValue(key)
        val x = prefs.getFloat("${key}_x", d.x) * screenWidth()
        val y = prefs.getFloat("${key}_y", d.y) * screenHeight()
        val w = prefs.getFloat("${key}_w", d.w) * screenWidth()
        val h = prefs.getFloat("${key}_h", d.h) * screenHeight()
        val size = min(w, h)
        return if (key == "LEFT_STICK") Placement(x, y, size, size) else Placement(x, y, w, h)
    }

    private fun params(p: Placement) = WindowManager.LayoutParams(
        max(dp(28), p.w.roundToInt()), max(dp(28), p.h.roundToInt()),
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_SPLIT_TOUCH,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        x = p.x.roundToInt().coerceIn(0, max(0, screenWidth() - width))
        y = p.y.roundToInt().coerceIn(0, max(0, screenHeight() - height))
    }

    private fun applyControlRoundness(key: String, view: View) {
        if (key == "LEFT_STICK") {
            (view.background as? GradientDrawable)?.shape = GradientDrawable.OVAL
            return
        }
        val drawable = view.background as? GradientDrawable ?: return
        val fraction = prefs.getInt("${key}_roundness", 50).coerceIn(0, 100) / 100f
        val width = (view.layoutParams?.width ?: dp(60)).coerceAtLeast(0)
        val height = (view.layoutParams?.height ?: dp(60)).coerceAtLeast(0)
        drawable.shape = GradientDrawable.RECTANGLE
        drawable.cornerRadius = min(width, height) * .5f * fraction
        view.invalidate()
    }

    private fun glass(round: Float = 18f, fill: Int = 0x553c4654): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(round.toInt()).toFloat()
            setColor(fill)
            setStroke(dp(1), 0x66ffffff)
        }

    private fun addControl(key: String, view: View) {
        val p = placement(key)
        view.alpha = prefs.getFloat("${key}_opacity", .30f)
        view.tag = key
        view.visibility = if (controlsVisible) View.VISIBLE else View.GONE
        view.setOnTouchListener { v, e ->
            try {
                handleControlTouch(key, v, e)
            } catch (t: Throwable) {
                Log.e("TouchpadOverlay", "Input handling failed for control $key", t)
                inputHandler.removeCallbacks(aimFrame)
                aimPointer = -1
                stickPointer = -1
                activeButtonPointers.values.forEach { it.clear() }
                GamepadBridge.publishNeutral()
                true
            }
        }
        controls[key] = view
        val lp = params(p)
        wm.addView(view, lp)
        applyControlRoundness(key, view)
        views.add(view)
    }

    private fun handleControlTouch(key: String, view: View, e: MotionEvent): Boolean {
        when (key) {
            "AIM" -> {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        aimPointer = e.getPointerId(e.actionIndex)
                        aimLastX = e.getX(e.actionIndex) + (view.layoutParams as WindowManager.LayoutParams).x
                        aimLastY = e.getY(e.actionIndex) + (view.layoutParams as WindowManager.LayoutParams).y
                        aimLastTime = e.eventTime
                        val aimLp = view.layoutParams as WindowManager.LayoutParams
                        aimDownX = aimLp.x + view.width / 2f
                        aimDownY = aimLp.y + view.height / 2f
                        inputHandler.removeCallbacks(aimFrame)
                        aimTargetX = 0f; aimTargetY = 0f
                        aimOutputX = 0f; aimOutputY = 0f
                        aimLastMotionAt = e.eventTime
                        GamepadBridge.setRight(0f, 0f)
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val i = (0 until e.pointerCount).firstOrNull { e.getPointerId(it) == aimPointer }
                        if (i != null) {
                            val lp = view.layoutParams as WindowManager.LayoutParams
                            val x = e.getX(i) + (view.layoutParams as WindowManager.LayoutParams).x
                            val y = e.getY(i) + (view.layoutParams as WindowManager.LayoutParams).y
                            val density = resources.displayMetrics.density.coerceAtLeast(1f)
                            val mode = prefs.getString("aim_mode", "touchpad") ?: "touchpad"
                            if (mode == "right_stick") {
                                val radius = (min(view.width, view.height) * .42f).coerceAtLeast(dp(24).toFloat())
                                val nx = ((x - aimDownX) / radius).coerceIn(-1f, 1f)
                                val ny = ((y - aimDownY) / radius).coerceIn(-1f, 1f)
                                val magnitude = kotlin.math.sqrt(nx * nx + ny * ny).coerceAtLeast(1f)
                                val scale = min(1f, 1f / magnitude)
                                aimKnob?.translationX = nx * scale * radius
                                aimKnob?.translationY = ny * scale * radius
                                GamepadBridge.setRight(nx * scale, ny * scale)
                            } else {
                                val adsActive = activeButtonPointers["LT"]?.isNotEmpty() == true
                                val sx = prefs.getFloat(
                                    if (adsActive) "aim_ads_sensitivity_x" else "aim_sensitivity_x",
                                    if (adsActive) .48f else .86f
                                ).coerceIn(.10f, 4.00f)
                                val sy = prefs.getFloat(
                                    if (adsActive) "aim_ads_sensitivity_y" else "aim_sensitivity_y",
                                    if (adsActive) .42f else .76f
                                ).coerceIn(.10f, 4.00f)
                                val curve = prefs.getFloat("aim_precision_curve", .98f).coerceIn(.80f, 1.60f)
                                val acceleration = prefs.getFloat("aim_acceleration", 1.45f).coerceIn(1f, 3.5f)
                                val flickThreshold = prefs.getFloat("aim_flick_threshold", .14f).coerceIn(.05f, .50f)
                                val invertY = if (prefs.getBoolean("aim_invert_y", false)) -1f else 1f

                                // Match the browser reference exactly at event level:
                                // accumulate every historical sample into one relative
                                // movement, then shape and publish that complete delta once.
                                // Publishing each historical sample separately overwrites the
                                // right-stick state repeatedly; only the final tiny sample can
                                // survive, which feels like stutter or missed finger movement.
                                var totalDx = 0f
                                var totalDy = 0f
                                var sampleEndTime = aimLastTime
                                for (h in 0 until e.historySize) {
                                    val sampleX = e.getHistoricalX(i, h) + lp.x
                                    val sampleY = e.getHistoricalY(i, h) + lp.y
                                    totalDx += sampleX - aimLastX
                                    totalDy += sampleY - aimLastY
                                    aimLastX = sampleX
                                    aimLastY = sampleY
                                    sampleEndTime = e.getHistoricalEventTime(h)
                                }
                                totalDx += x - aimLastX
                                totalDy += y - aimLastY
                                val elapsed = (e.eventTime - aimLastTime).toFloat().coerceIn(1f, 100f)
                                aimLastX = x
                                aimLastY = y
                                aimLastTime = e.eventTime

                                // Convert finger travel into a proportional velocity command.
                                // A larger full-scale denominator reduces the overly-fast
                                // camera response while a low noise floor retains slow drags.
                                // Flick boost is deliberately not applied here: it was making
                                // fast movement spike and slow movement feel inconsistent.
                                fun shapeAxis(deltaPixels: Float, sensitivity: Float): Float {
                                    val velocityDpPerSecond = (deltaPixels / density) * (1000f / elapsed)
                                    val speed = kotlin.math.abs(velocityDpPerSecond)
                                    // Controller games apply their own right-stick deadzone.
                                    // A tiny analog value can therefore be discarded even
                                    // though Android delivered the finger movement correctly.
                                    // Keep a small physical-noise gate, then remap the usable
                                    // velocity range above the typical game deadzone.
                                    if (speed < 1.5f) return 0f
                                    // A gentler velocity-to-stick mapping preserves fine
                                    // corrections. The old 1100 divisor and 0.60 cap made
                                    // ordinary finger motion hit high stick values too early.
                                    val raw = (speed / 1900f * sensitivity).coerceIn(0f, 1f)
                                    val curved = raw.pow(curve.coerceIn(.90f, 1.20f))
                                    val deadzoneCompensation = prefs.getBoolean("aim_right_stick_deadzone_compensation", false)
                                    val compensatedOutput = if (deadzoneCompensation) {
                                        (.14f + curved * .28f).coerceIn(0f, .42f)
                                    } else {
                                        (curved * .42f).coerceIn(0f, .42f)
                                    }
                                    // Apply the user-selected right-stick deadzone, then
                                    // rescale the remaining range so full-scale output is
                                    // still reachable instead of losing the top of the axis.
                                    val deadzone = prefs.getFloat("aim_right_stick_deadzone", .08f)
                                        .coerceIn(0f, .30f)
                                    val magnitude = compensatedOutput.coerceIn(0f, 1f)
                                    val output = if (magnitude <= deadzone) 0f
                                        else ((magnitude - deadzone) / (1f - deadzone)).coerceIn(0f, 1f)
                                    return kotlin.math.sign(velocityDpPerSecond) * output
                                }
                                aimTargetX = shapeAxis(totalDx, sx)
                                aimTargetY = shapeAxis(totalDy * invertY, sy)
                                aimLastMotionAt = e.eventTime
                                if (!inputHandler.hasCallbacks(aimFrame)) inputHandler.post(aimFrame)
                            }
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_UP -> {
                        if (e.actionMasked != MotionEvent.ACTION_POINTER_UP ||
                            e.getPointerId(e.actionIndex) == aimPointer) {
                            inputHandler.removeCallbacks(aimFrame)
                            aimTargetX = 0f; aimTargetY = 0f
                            aimOutputX = 0f; aimOutputY = 0f
                            GamepadBridge.setRight(0f, 0f)
                            aimKnob?.translationX = 0f
                            aimKnob?.translationY = 0f
                            aimPointer = -1
                        }
                    }
                }
                return true
            }
            "LEFT_STICK" -> {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        stickPointer = e.getPointerId(e.actionIndex)
                        val loc = IntArray(2); view.getLocationOnScreen(loc)
                        stickCenterX = loc[0] + view.width / 2f
                        stickCenterY = loc[1] + view.height / 2f
                        moveStickKnob(e.x, e.y, view)
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val i = (0 until e.pointerCount).firstOrNull { e.getPointerId(it) == stickPointer }
                        if (i != null) moveStickKnob(e.getX(i), e.getY(i), view)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_UP -> {
                        if (e.actionMasked != MotionEvent.ACTION_POINTER_UP ||
                            e.getPointerId(e.actionIndex) == stickPointer) {
                            stickPointer = -1
                            stickKnob?.translationX = 0f; stickKnob?.translationY = 0f
                            GamepadBridge.setLeft(0f, 0f)
                        }
                    }
                }
                return true
            }
            else -> {
                val bit = buttonBit(key)
                val pointers = activeButtonPointers.getOrPut(key) { mutableSetOf() }
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                        val id = e.getPointerId(e.actionIndex)
                        val wasUp = pointers.isEmpty()
                        pointers.add(id)
                        if (wasUp) GamepadBridge.setButton(bit, true)
                        return true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                        pointers.remove(e.getPointerId(e.actionIndex))
                        if (pointers.isEmpty()) {
                            GamepadBridge.setButton(bit, false)
                        }
                        return true
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        pointers.clear()
                        GamepadBridge.setButton(bit, false)
                        return true
                    }
                }
            }
        }
        return true
    }

    private fun moveStickKnob(x: Float, y: Float, base: View) {
        val radius = min(base.width, base.height) * .30f
        val dx = x - base.width / 2f
        val dy = y - base.height / 2f
        val length = kotlin.math.sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
        val scale = min(1f, radius / length)
        stickKnob?.translationX = dx * scale
        stickKnob?.translationY = dy * scale
        val nx = (dx * scale / radius).coerceIn(-1f, 1f)
        val ny = (dy * scale / radius).coerceIn(-1f, 1f)
        val magnitude = kotlin.math.sqrt(nx * nx + ny * ny)
        val deadZone = prefs.getFloat("left_stick_deadzone", .12f).coerceIn(0f, .30f)
        val outputScale = if (magnitude <= deadZone) 0f else ((magnitude - deadZone) / (1f - deadZone)) / magnitude
        GamepadBridge.setLeft(nx * outputScale, ny * outputScale)
    }

    private fun buttonBit(key: String): Int = when (key) {
        "A" -> GamepadBridge.A; "B" -> GamepadBridge.B
        "X" -> GamepadBridge.X; "Y" -> GamepadBridge.Y
        "LB" -> GamepadBridge.LB; "RB" -> GamepadBridge.RB
        "LT" -> GamepadBridge.LT; "RT" -> GamepadBridge.RT
        "SELECT" -> GamepadBridge.SELECT; "START" -> GamepadBridge.START
        "L3" -> GamepadBridge.L3; "R3" -> GamepadBridge.R3
        "UP" -> GamepadBridge.UP; "DOWN" -> GamepadBridge.DOWN
        "LEFT" -> GamepadBridge.LEFT; "RIGHT" -> GamepadBridge.RIGHT
        else -> 0
    }

    private fun buildOverlay() {
        val aim = FrameLayout(this).apply { background = glass(28f, 0x333c4654) }
        val aimLabel = TextView(this).apply {
            text = "AIM  •  SWIPE"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(0xccffffff.toInt())
        }
        aim.addView(aimLabel, FrameLayout.LayoutParams(-1, -1))
        val rightKnob = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x887edbff.toInt())
                setStroke(dp(2), 0xccffffff.toInt())
            }
            visibility = View.GONE
        }
        aim.addView(rightKnob, FrameLayout.LayoutParams(dp(54), dp(54), Gravity.CENTER))
        aim.tag = "AIM"
        aimKnob = rightKnob
        addControl("AIM", aim)
        updateAimAppearance()

        val stick = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x443c4654)
                setStroke(dp(1), 0x66ffffff)
            }
        }
        val knob = View(this).apply { background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0x66ffffff)
            setStroke(dp(1), 0x99ffffff.toInt())
        } }
        stick.addView(knob, FrameLayout.LayoutParams(-1, -1).apply {
            width = dp(42); height = dp(42); gravity = Gravity.CENTER
        })
        stickKnob = knob
        addControl("LEFT_STICK", stick)

        listOf("UP" to "▲", "DOWN" to "▼", "LEFT" to "◀", "RIGHT" to "▶").forEach { (key, glyph) ->
            addControl(key, buttonView(glyph, true, key))
        }
        listOf("A", "B", "X", "Y", "LB", "RB", "LT", "RT", "SELECT", "START", "L3", "R3").forEach {
            addControl(it, buttonView(it, false, it))
        }

        val bubble = TextView(this).apply {
            text = "🎮"; textSize = 22f; gravity = Gravity.CENTER
            setTextColor(Color.WHITE); background = glass(50f, 0x99404b5a.toInt())
            elevation = dp(12).toFloat()
            contentDescription = "Touchpad floating gamepad. Tap to show or hide controls. Drag to move."
        }
        val b = WindowManager.LayoutParams(dp(54), dp(54),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.RIGHT; x = dp(16); y = dp(80)
        }
        var bubbleDownX = 0f; var bubbleDownY = 0f
        var bubbleOriginX = b.x; var bubbleOriginY = b.y
        var bubbleMoved = false
        bubble.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    bubbleDownX = event.rawX; bubbleDownY = event.rawY
                    bubbleOriginX = (v.layoutParams as WindowManager.LayoutParams).x
                    bubbleOriginY = (v.layoutParams as WindowManager.LayoutParams).y
                    bubbleMoved = false
                    v.animate().scaleX(1.12f).scaleY(1.12f).alpha(.92f).setDuration(100).start()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - bubbleDownX; val dy = event.rawY - bubbleDownY
                    // A finger naturally drifts while held. Use a generous touch slop so
                    // tiny hand movement does not cancel the customization long-press.
                    if (kotlin.math.abs(dx) > dp(8) || kotlin.math.abs(dy) > dp(8)) {
                        bubbleMoved = true
                        val lp = v.layoutParams as WindowManager.LayoutParams
                        lp.x = (bubbleOriginX - dx.roundToInt()).coerceIn(0, max(0, screenWidth() - lp.width))
                        lp.y = (bubbleOriginY + dy.roundToInt()).coerceIn(0, max(0, screenHeight() - lp.height))
                        wm.updateViewLayout(v, lp)
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(120).start()
                    if (event.actionMasked == MotionEvent.ACTION_UP && !bubbleMoved) {
                        toggleControls()
                    }
                    true
                }
                MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> {
                    v.animate().scaleX(1.08f).scaleY(1.08f).alpha(1f).setDuration(90).start(); true
                }
                MotionEvent.ACTION_HOVER_EXIT -> {
                    v.animate().scaleX(1f).scaleY(1f).alpha(.82f).setDuration(120).start(); true
                }
                else -> true
            }
        }
        bubble.setOnHoverListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> {
                    v.animate().cancel()
                    v.animate().scaleX(1.14f).scaleY(1.14f).alpha(1f).setDuration(100L).start()
                    v.background = glass(50f, 0xcc244c68.toInt()).apply {
                        setStroke(dp(2), 0xff9be2ff.toInt())
                    }
                    true
                }
                MotionEvent.ACTION_HOVER_EXIT -> {
                    v.animate().cancel()
                    v.animate().scaleX(1f).scaleY(1f).alpha(.88f).setDuration(130L).start()
                    v.background = glass(50f, 0x99404b5a.toInt())
                    true
                }
                else -> false
            }
        }
        wm.addView(bubble, b); views.add(bubble)
    }

    private fun updateAimAppearance() {
        val aim = controls["AIM"] as? FrameLayout ?: return
        val label = aim.getChildAt(0) as? TextView ?: return
        val rightStick = (prefs.getString("aim_mode", "touchpad") ?: "touchpad") == "right_stick"
        if (rightStick) {
            aim.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x554b6176)
                setStroke(dp(2), 0xbbd9efff.toInt())
            }
            label.text = "R"
            label.textSize = 14f
            label.alpha = .42f
            aimKnob?.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xbbd9efff.toInt())
                setStroke(dp(2), 0xfff4fbff.toInt())
            }
            aimKnob?.visibility = View.VISIBLE
            aimKnob?.translationX = 0f; aimKnob?.translationY = 0f
        } else {
            aim.background = glass(prefs.getInt("AIM_roundness", 50) * .30f, 0x333c4654)
            label.text = "AIM  •  SWIPE"
            label.textSize = 12f
            label.alpha = 1f
            aimKnob?.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x887edbff.toInt())
                setStroke(dp(2), 0xccffffff.toInt())
            }
            aimKnob?.visibility = View.GONE
            aimKnob?.translationX = 0f; aimKnob?.translationY = 0f
        }
    }

    // Keep every controller label and directional glyph consistently white.
    private fun buttonTint(key: String): Int = Color.WHITE

    private fun buttonDescription(key: String): String = when (key) {
        "A" -> "A button"; "B" -> "B button"; "X" -> "X button"; "Y" -> "Y button"
        "LB" -> "Left bumper"; "RB" -> "Right bumper"
        "LT" -> "Left trigger"; "RT" -> "Right trigger"
        "SELECT" -> "View or select button"; "START" -> "Menu or start button"
        "L3" -> "Left stick click"; "R3" -> "Right stick click"
        "UP" -> "D-pad up"; "DOWN" -> "D-pad down"
        "LEFT" -> "D-pad left"; "RIGHT" -> "D-pad right"
        else -> key
    }

    private fun buttonView(label: String, dpad: Boolean, key: String = label): View = TextView(this).apply {
        text = label
        textSize = if (dpad) 29f else if (label.length > 1) 11f else 19f
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
        gravity = Gravity.CENTER
        setTextColor(buttonTint(key))
        background = glass(prefs.getInt("${key}_roundness", 50) * .30f,
            when (key) {
                "A", "B", "X", "Y" -> 0x66505b68
                "LB", "RB", "LT", "RT" -> 0x554b6274
                else -> 0x553c4654
            })
        elevation = dp(3).toFloat()
        contentDescription = buttonDescription(key)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    private fun toggleControls() {
        controlsVisible = !controlsVisible
        if (!controlsVisible) {
            inputHandler.removeCallbacks(aimFrame)
            aimPointer = -1
            stickPointer = -1
            activeButtonPointers.clear()
            stickKnob?.translationX = 0f
            stickKnob?.translationY = 0f
            GamepadBridge.publishNeutral()
        }
        controls.values.forEach { it.visibility = if (controlsVisible) View.VISIBLE else View.GONE }
    }

    private fun saveLayout() {
        // Commit synchronously: the overlay can be stopped immediately after Save,
        // or destroyed as part of a gamepad disconnect/reconnect cycle.
        val edit = prefs.edit()
            .putInt("layout_version", 2)
            .putInt("layout_saved_at", (System.currentTimeMillis() / 1000L).toInt())
        controls.forEach { (key, view) ->
            val lp = view.layoutParams as? WindowManager.LayoutParams ?: return@forEach
            edit.putFloat("${key}_x", lp.x.toFloat() / screenWidth().coerceAtLeast(1))
            edit.putFloat("${key}_y", lp.y.toFloat() / screenHeight().coerceAtLeast(1))
            edit.putFloat("${key}_w", lp.width.toFloat() / screenWidth().coerceAtLeast(1))
            edit.putFloat("${key}_h", lp.height.toFloat() / screenHeight().coerceAtLeast(1))
            edit.putFloat("${key}_opacity", view.alpha.coerceIn(.05f, 1f))
        }
        val saved = edit.commit()
        android.util.Log.i("GyropadLayout", if (saved) "Layout saved persistently" else "Layout save failed")
    }

    private fun resetLayout() {
        prefs.edit().clear().commit()
        controls.forEach { (key, view) ->
            val p = defaults.getValue(key)
            val lp = params(p)
            wm.updateViewLayout(view, lp)
            view.alpha = .30f
        }
        // Persist the reset defaults as the new layout rather than leaving a
        // previous custom layout eligible to reappear after service recreation.
        saveLayout()
    }


    override fun onDestroy() {
        inputHandler.removeCallbacks(aimFrame)
        // Preserve the current geometry even if Android stops/recreates the
        // overlay during a controller disconnect or service lifecycle change.
        if (controls.isNotEmpty()) {
            try { saveLayout() }
            catch (t: Throwable) { Log.e("TouchpadOverlay", "Unable to persist layout during shutdown", t) }
        }
        GamepadBridge.publishNeutral()
        views.forEach { try { wm.removeView(it) } catch (_: Exception) {} }
        views.clear(); controls.clear()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
