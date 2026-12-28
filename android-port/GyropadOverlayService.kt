package com.gyropad.android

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
    private var editMode = false
    private var controlsVisible = true
    private var selectedKey = "AIM"
    private var editSaveChip: View? = null
    private var editorView: View? = null
    private var aimKnob: View? = null
    private var aimLastX = 0f
    private var aimLastY = 0f
    private var aimPointer = -1
    private var aimLastTime = 0L
    private var aimDownX = 0f
    private var aimDownY = 0f
    private var pendingAimDx = 0f
    private var pendingAimDy = 0f
    private val inputHandler = Handler(Looper.getMainLooper())
    // Match Gyropad Glass 2.4.0: neutralize after a short pause even if the
    // finger remains down, and always neutralize immediately on release.
    private val aimRecenter = Runnable {
        if (aimPointer >= 0) {
            pendingAimDx = 0f
            pendingAimDy = 0f
            GamepadBridge.setRight(0f, 0f)
        }
    }
    private var stickPointer = -1
    private val activeButtonPointers = mutableMapOf<String, MutableSet<Int>>()
    private val undoLayouts = java.util.ArrayDeque<JSONObject>()
    private val redoLayouts = java.util.ArrayDeque<JSONObject>()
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
        buildOverlay()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    companion object {
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!::wm.isInitialized || controls.isEmpty()) return
        inputHandler.removeCallbacks(aimRecenter)
        aimPointer = -1; stickPointer = -1
        GamepadBridge.publishNeutral()
        // Preserve current normalized placements and re-clamp them to the new orientation bounds.
        saveLayout()
        controls.forEach { (key, view) ->
            val lp = params(placement(key))
            try { wm.updateViewLayout(view, lp) } catch (_: IllegalArgumentException) {}
        }
        editSaveChip?.let { chip ->
            val lp = chip.layoutParams as? WindowManager.LayoutParams
            if (lp != null) { lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; lp.y = dp(14); try { wm.updateViewLayout(chip, lp) } catch (_: Exception) {} }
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
        return Placement(
            prefs.getFloat("${key}_x", d.x) * screenWidth(),
            prefs.getFloat("${key}_y", d.y) * screenHeight(),
            prefs.getFloat("${key}_w", d.w) * screenWidth(),
            prefs.getFloat("${key}_h", d.h) * screenHeight()
        )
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
            if (editMode) {
                dragControl(v, e)
            } else {
                handleControlTouch(key, v, e)
            }
        }
        controls[key] = view
        val lp = params(p)
        wm.addView(view, lp)
        views.add(view)
    }

    private var dragKey: String? = null
    private var dragPointer = -1
    private var dragStartX = 0f
    private var dragStartY = 0f
    private var dragOriginX = 0
    private var dragOriginY = 0
    private var selectedControlBadge: TextView? = null

    private fun dragControl(view: View, event: MotionEvent): Boolean {
        val lp = view.layoutParams as WindowManager.LayoutParams
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragKey = view.tag as? String
                if (dragKey != null && prefs.getStringSet("locked_controls", emptySet())?.contains(dragKey) == true) {
                    dragKey = null
                    return true
                }
                dragKey?.let { key ->
                    selectedKey = key
                    selectedControlBadge?.text = "SELECTED  ·  ${labels[key] ?: key}"
                    val focus = GradientDrawable().apply {
                        shape = if (key in listOf("UP", "DOWN", "LEFT", "RIGHT")) GradientDrawable.RECTANGLE else GradientDrawable.OVAL
                        cornerRadius = dp(14).toFloat()
                        setColor(0x227edbff)
                        setStroke(dp(2), 0xff8bd5ff.toInt())
                    }
                    view.foreground = focus
                    view.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
                }
                rememberLayout()
                dragPointer = event.getPointerId(event.actionIndex)
                dragStartX = event.rawX
                dragStartY = event.rawY
                dragOriginX = lp.x
                dragOriginY = lp.y
                view.alpha = max(.45f, view.alpha)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val index = (0 until event.pointerCount).firstOrNull {
                    event.getPointerId(it) == dragPointer
                } ?: return true
                val rawX = if (android.os.Build.VERSION.SDK_INT >= 29) event.getRawX(index) else event.rawX
                val rawY = if (android.os.Build.VERSION.SDK_INT >= 29) event.getRawY(index) else event.rawY
                val grid = dp(8).coerceAtLeast(1)
                var nextX = (dragOriginX + rawX - dragStartX).roundToInt()
                var nextY = (dragOriginY + rawY - dragStartY).roundToInt()
                if (prefs.getBoolean("snap_to_grid", false)) {
                    nextX = ((nextX + grid / 2) / grid) * grid
                    nextY = ((nextY + grid / 2) / grid) * grid
                }
                lp.x = nextX.coerceIn(0, max(0, screenWidth() - lp.width))
                lp.y = nextY.coerceIn(0, max(0, screenHeight() - lp.height))
                wm.updateViewLayout(view, lp)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                view.alpha = prefs.getFloat("${view.tag}_opacity", .30f)
                view.foreground = null
                dragKey = null
                dragPointer = -1
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (event.getPointerId(event.actionIndex) == dragPointer) {
                    view.alpha = prefs.getFloat("${view.tag}_opacity", .30f)
                    view.foreground = null
                    dragKey = null
                    dragPointer = -1
                }
                return true
            }
        }
        return true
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
                        pendingAimDx = 0f
                        pendingAimDy = 0f
                        val aimLp = view.layoutParams as WindowManager.LayoutParams
                        aimDownX = aimLp.x + view.width / 2f
                        aimDownY = aimLp.y + view.height / 2f
                        inputHandler.removeCallbacks(aimRecenter)
                        GamepadBridge.setRight(0f, 0f)
                        view.alpha = .22f
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val i = (0 until e.pointerCount).firstOrNull { e.getPointerId(it) == aimPointer }
                        if (i != null) {
                            val lp = view.layoutParams as WindowManager.LayoutParams
                            var dx = 0f
                            var dy = 0f
                            // Include Android's historical samples instead of collapsing
                            // a batched move into one large jump.
                            for (h in 0 until e.historySize) {
                                val hx = e.getHistoricalX(i, h) + lp.x
                                val hy = e.getHistoricalY(i, h) + lp.y
                                dx += hx - aimLastX
                                dy += hy - aimLastY
                                aimLastX = hx; aimLastY = hy
                            }
                            val x = e.getX(i) + lp.x
                            val y = e.getY(i) + lp.y
                            dx += x - aimLastX
                            dy += y - aimLastY
                            val density = resources.displayMetrics.density.coerceAtLeast(1f)
                            val elapsedMs = (e.eventTime - aimLastTime).toFloat().coerceIn(4f, 50f)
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
                                // Port of Gyropad Glass 2.4.0 touch algorithm:
                                // accumulate tiny samples, shape movement into a right-stick
                                // impulse, and clear it after 38ms without movement.
                                pendingAimDx += dx / density
                                pendingAimDy += dy / density
                                val distance = kotlin.math.sqrt(
                                    pendingAimDx * pendingAimDx + pendingAimDy * pendingAimDy
                                )
                                if (distance < 1.4f) {
                                    GamepadBridge.setRight(0f, 0f)
                                } else {
                                    val moveX = pendingAimDx
                                    val moveY = pendingAimDy
                                    pendingAimDx = 0f
                                    pendingAimDy = 0f
                                    val sx = prefs.getFloat("aim_sensitivity_x", .86f)
                                    val sy = prefs.getFloat("aim_sensitivity_y", .76f)
                                    val curve = prefs.getFloat("aim_precision_curve", .98f)
                                    val flick = prefs.getFloat("aim_flick_strength", 1.45f)
                                    val frameNormalizedX = moveX * (16.67f / elapsedMs)
                                    val frameNormalizedY = moveY * (16.67f / elapsedMs)
                                    GamepadBridge.setRight(
                                        aimAxis(frameNormalizedX, sx, curve, flick, distance),
                                        aimAxis(frameNormalizedY, sy, curve, flick, distance)
                                    )
                                }
                                inputHandler.removeCallbacks(aimRecenter)
                                inputHandler.postDelayed(aimRecenter, 38L)
                            }
                            aimLastX = x; aimLastY = y; aimLastTime = e.eventTime
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_UP -> {
                        if (e.actionMasked != MotionEvent.ACTION_POINTER_UP ||
                            e.getPointerId(e.actionIndex) == aimPointer) {
                            inputHandler.removeCallbacks(aimRecenter)
                            pendingAimDx = 0f
                            pendingAimDy = 0f
                            GamepadBridge.setRight(0f, 0f)
                            aimKnob?.translationX = 0f
                            aimKnob?.translationY = 0f
                            aimPointer = -1
                        }
                        view.alpha = prefs.getFloat("AIM_opacity", .30f)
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
                        view.alpha = .24f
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
                        view.alpha = prefs.getFloat("LEFT_STICK_opacity", .30f)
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
                        view.alpha = .65f
                        return true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                        pointers.remove(e.getPointerId(e.actionIndex))
                        if (pointers.isEmpty()) {
                            GamepadBridge.setButton(bit, false)
                            view.alpha = prefs.getFloat("${key}_opacity", .30f)
                        }
                        return true
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        pointers.clear()
                        GamepadBridge.setButton(bit, false)
                        view.alpha = prefs.getFloat("${key}_opacity", .30f)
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

    // Port of Gyropad Glass 2.4.0: 28dp full-deflection travel,
    // fine tracking curve, and distance-based quick-turn acceleration.
    private fun aimAxis(delta: Float, sensitivity: Float, curve: Float,
                        flickStrength: Float, sampleDistance: Float): Float {
        // Normalize touch response so small high-frequency samples remain useful.
        val raw = delta * sensitivity / 12f
        val magnitude = kotlin.math.abs(raw)
        if (magnitude < .0008f) return 0f
        val precise = magnitude.coerceIn(0f, 1f).pow(curve.coerceIn(.80f, 1.60f))
        val flickAmount = ((sampleDistance - 5f) / 32f).coerceIn(0f, 1f)
        val boost = 1f + (flickStrength.coerceIn(1f, 3.5f) - 1f) * flickAmount
        return kotlin.math.sign(raw) * (precise * boost).coerceIn(0f, 1f)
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

        val stick = FrameLayout(this).apply { background = glass(100f, 0x443c4654) }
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

        listOf("UP" to "↑", "DOWN" to "↓", "LEFT" to "←", "RIGHT" to "→").forEach { (key, glyph) ->
            addControl(key, buttonView(glyph, true))
        }
        listOf("A", "B", "X", "Y", "LB", "RB", "LT", "RT", "SELECT", "START", "L3", "R3").forEach {
            addControl(it, buttonView(it, false))
        }

        val bubble = TextView(this).apply {
            text = "🎮"; textSize = 22f; gravity = Gravity.CENTER
            setTextColor(Color.WHITE); background = glass(50f, 0x99404b5a.toInt())
            elevation = dp(12).toFloat()
            contentDescription = "Touchpad floating gamepad. Tap or hold to open layout editor; drag to move."
        }
        val b = WindowManager.LayoutParams(dp(54), dp(54),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.RIGHT; x = dp(16); y = dp(80)
        }
        var bubbleDownX = 0f; var bubbleDownY = 0f
        var bubbleOriginX = b.x; var bubbleOriginY = b.y
        var bubbleMoved = false; var longPressTriggered = false
        val longPress = Runnable {
            if (!bubbleMoved && !longPressTriggered && editorView == null) {
                longPressTriggered = true
                try { showLayoutEditor() } catch (error: RuntimeException) {
                    android.util.Log.e("TouchpadOverlay", "Unable to open customization panel", error)
                    editorView = null
                }
            }
        }
        bubble.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    bubbleDownX = event.rawX; bubbleDownY = event.rawY
                    bubbleOriginX = (v.layoutParams as WindowManager.LayoutParams).x
                    bubbleOriginY = (v.layoutParams as WindowManager.LayoutParams).y
                    bubbleMoved = false; longPressTriggered = false
                    v.animate().scaleX(1.12f).scaleY(1.12f).alpha(.92f).setDuration(100).start()
                    inputHandler.postDelayed(longPress, 520L)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - bubbleDownX; val dy = event.rawY - bubbleDownY
                    // A finger naturally drifts while held. Use a generous touch slop so
                    // tiny hand movement does not cancel the customization long-press.
                    if (!longPressTriggered &&
                        (kotlin.math.abs(dx) > dp(18) || kotlin.math.abs(dy) > dp(18))) {
                        bubbleMoved = true
                        inputHandler.removeCallbacks(longPress)
                        val lp = v.layoutParams as WindowManager.LayoutParams
                        lp.x = (bubbleOriginX - dx.roundToInt()).coerceIn(0, max(0, screenWidth() - lp.width))
                        lp.y = (bubbleOriginY + dy.roundToInt()).coerceIn(0, max(0, screenHeight() - lp.height))
                        wm.updateViewLayout(v, lp)
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    inputHandler.removeCallbacks(longPress)
                    v.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(120).start()
                    if (event.actionMasked == MotionEvent.ACTION_UP && !bubbleMoved && !longPressTriggered) {
                        try { showLayoutEditor() } catch (error: RuntimeException) {
                            android.util.Log.e("TouchpadOverlay", "Unable to open customization panel from floating button tap", error)
                            editorView = null
                        }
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

        // Dedicated editor entry point: a normal clickable overlay, independent
        // from the draggable gamepad bubble's gesture handling.
        val editHandle = TextView(this).apply {
            text = "EDIT"
            textSize = 12f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(0xff07131f.toInt())
            background = glass(14f, 0xff8bd5ff.toInt())
            elevation = dp(12).toFloat()
            contentDescription = "Open layout customization"
            isClickable = true
            isFocusable = false
            setOnClickListener {
                try {
                    showLayoutEditor()
                } catch (error: RuntimeException) {
                    android.util.Log.e("TouchpadOverlay", "Unable to open layout editor from dedicated EDIT button", error)
                }
            }
        }
        val editLp = WindowManager.LayoutParams(
            dp(66), dp(42),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.RIGHT
            x = dp(10)
            y = dp(142)
        }
        wm.addView(editHandle, editLp)
        views.add(editHandle)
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
            aim.background = glass(28f, 0x333c4654)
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

    private fun buttonView(label: String, dpad: Boolean): View = TextView(this).apply {
        text = label
        textSize = if (dpad) 23f else if (label.length > 1) 11f else 18f
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        background = if (dpad) glass(12f, 0x443c4654) else glass(50f, 0x553c4654)
    }

    private fun toggleControls() {
        controlsVisible = !controlsVisible
        if (!controlsVisible) {
            inputHandler.removeCallbacks(aimRecenter)
            aimPointer = -1
            stickPointer = -1
            activeButtonPointers.clear()
            stickKnob?.translationX = 0f
            stickKnob?.translationY = 0f
            GamepadBridge.publishNeutral()
        }
        controls.values.forEach { it.visibility = if (controlsVisible) View.VISIBLE else View.GONE }
    }

    private fun showLayoutEditor() {
        if (editorView != null) return
        try {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(12))
            background = glass(22f, 0xee171b22.toInt())
        }
        val title = TextView(this).apply {
            text = "⠿   TOUCHPAD  /  CUSTOMIZE"
            textSize = 14f; setTextColor(Color.WHITE)
            setPadding(dp(4), dp(10), dp(4), dp(18))
            background = glass(12f, 0x332b3542)
        }
        panel.addView(title)
        val spinner = Spinner(this)
        val keys = labels.keys.toList()
        spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, labels.values.toList())
        spinner.setSelection(keys.indexOf(selectedKey).coerceAtLeast(0))
        panel.addView(spinner)
        val selectedBadge = TextView(this).apply {
            text = "SELECTED  ·  ${labels[selectedKey] ?: selectedKey}"
            textSize = 11f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(0xff9be2ff.toInt())
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = glass(12f, 0x33213d50)
        }
        selectedControlBadge = selectedBadge
        panel.addView(selectedBadge)
        val widthLabel = TextView(this).apply { setTextColor(Color.WHITE); text = "Control width (up to full screen)" }
        panel.addView(widthLabel)
        val width = SeekBar(this).apply { max = 1000 }
        panel.addView(width)
        val heightLabel = TextView(this).apply { setTextColor(Color.WHITE); text = "Control height (up to full screen)" }
        panel.addView(heightLabel)
        val height = SeekBar(this).apply { max = 1000 }
        panel.addView(height)
        val fullScreenPad = TextView(this).apply {
            text = "SET TOUCHPAD TO FULL SCREEN"
            setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding(dp(10), dp(12), dp(10), dp(12))
        }
        panel.addView(fullScreenPad)
        val xLabel = TextView(this).apply { setTextColor(Color.WHITE); text = "Horizontal position (0–1000)" }
        panel.addView(xLabel)
        val xPosition = SeekBar(this).apply { max = 1000 }
        panel.addView(xPosition)
        val yLabel = TextView(this).apply { setTextColor(Color.WHITE); text = "Vertical position (0–1000)" }
        panel.addView(yLabel)
        val yPosition = SeekBar(this).apply { max = 1000 }
        panel.addView(yPosition)
        val opacityLabel = TextView(this).apply { setTextColor(Color.WHITE); text = "Opacity" }
        panel.addView(opacityLabel)
        val opacity = SeekBar(this).apply { max = 100 }
        panel.addView(opacity)
        val snapGrid = CheckBox(this).apply {
            text = "Snap moved controls to 8 dp grid"
            setTextColor(Color.WHITE)
            isChecked = prefs.getBoolean("snap_to_grid", false)
            setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean("snap_to_grid", checked).apply() }
        }
        panel.addView(snapGrid)
        val lockSelected = CheckBox(this).apply {
            text = "Lock selected control"
            setTextColor(Color.WHITE)
        }
        panel.addView(lockSelected)
        lockSelected.setOnCheckedChangeListener { _, checked ->
            val locked = prefs.getStringSet("locked_controls", emptySet())?.toMutableSet() ?: mutableSetOf()
            if (checked) locked.add(selectedKey) else locked.remove(selectedKey)
            prefs.edit().putStringSet("locked_controls", locked).apply()
        }
        fun refresh() {
            selectedKey = keys[spinner.selectedItemPosition]
            selectedBadge.text = "SELECTED  ·  ${labels[selectedKey] ?: selectedKey}"
            val lp = controls.getValue(selectedKey).layoutParams as WindowManager.LayoutParams
            width.progress = ((lp.width.toFloat() / max(1, screenWidth())) * 1000).roundToInt().coerceIn(0, 1000)
            height.progress = ((lp.height.toFloat() / max(1, screenHeight())) * 1000).roundToInt().coerceIn(0, 1000)
            xPosition.progress = ((lp.x.toFloat() / max(1, screenWidth() - lp.width)) * 1000).roundToInt().coerceIn(0, 1000)
            yPosition.progress = ((lp.y.toFloat() / max(1, screenHeight() - lp.height)) * 1000).roundToInt().coerceIn(0, 1000)
            opacity.progress = (prefs.getFloat("${selectedKey}_opacity", .30f) * 100).roundToInt()
            lockSelected.isChecked = prefs.getStringSet("locked_controls", emptySet())?.contains(selectedKey) == true
        }
        fullScreenPad.setOnClickListener {
            selectedKey = "AIM"
            spinner.setSelection(keys.indexOf("AIM"))
            val v = controls.getValue("AIM")
            val lp = v.layoutParams as WindowManager.LayoutParams
            lp.x = 0; lp.y = 0
            lp.width = screenWidth(); lp.height = screenHeight()
            wm.updateViewLayout(v, lp)
            refresh()
        }
        spinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) = refresh()
        }
        fun resize(which: String, value: Int) {
            val v = controls.getValue(selectedKey)
            val lp = v.layoutParams as WindowManager.LayoutParams
            if (which == "width") {
                lp.width = max(dp(28), (screenWidth() * value / 1000f).roundToInt())
            } else {
                lp.height = max(dp(28), (screenHeight() * value / 1000f).roundToInt())
            }
            lp.x = lp.x.coerceIn(0, max(0, screenWidth() - lp.width))
            lp.y = lp.y.coerceIn(0, max(0, screenHeight() - lp.height))
            wm.updateViewLayout(v, lp)
            xPosition.progress = ((lp.x.toFloat() / max(1, screenWidth() - lp.width)) * 1000).roundToInt().coerceIn(0, 1000)
            yPosition.progress = ((lp.y.toFloat() / max(1, screenHeight() - lp.height)) * 1000).roundToInt().coerceIn(0, 1000)
        }
        width.setOnSeekBarChangeListener(seekListener { resize("width", it) })
        height.setOnSeekBarChangeListener(seekListener { resize("height", it) })
        fun moveAxis(horizontal: Boolean, progress: Int) {
            val v = controls.getValue(selectedKey)
            val lp = v.layoutParams as WindowManager.LayoutParams
            if (horizontal) lp.x = ((screenWidth() - lp.width).coerceAtLeast(0) * progress / 1000f).roundToInt()
            else lp.y = ((screenHeight() - lp.height).coerceAtLeast(0) * progress / 1000f).roundToInt()
            wm.updateViewLayout(v, lp)
        }
        xPosition.setOnSeekBarChangeListener(seekListener { moveAxis(true, it) })
        yPosition.setOnSeekBarChangeListener(seekListener { moveAxis(false, it) })
        opacity.setOnSeekBarChangeListener(seekListener {
            val v = it / 100f
            controls.getValue(selectedKey).alpha = v
            prefs.edit().putFloat("${selectedKey}_opacity", v).apply()
        })
        val aimTitle = TextView(this).apply {
            text = "AIM CONFIGURATION • SWIPE RESPONSE"
            setTextColor(Color.WHITE); textSize = 13f
            setPadding(0, dp(14), 0, dp(4))
        }
        panel.addView(aimTitle)
        val aimModeLabel = TextView(this).apply {
            text = "RIGHT AIM INPUT MODE"
            setTextColor(0xffcbd5e1.toInt()); textSize = 12f
            setPadding(0, dp(8), 0, dp(4))
        }
        panel.addView(aimModeLabel)
        val aimMode = Spinner(this)
        aimMode.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item,
            listOf("Swipe touchpad", "Traditional right stick"))
        aimMode.setSelection(if ((prefs.getString("aim_mode", "touchpad") ?: "touchpad") == "right_stick") 1 else 0)
        aimMode.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                prefs.edit().putString("aim_mode", if (position == 1) "right_stick" else "touchpad").commit()
                inputHandler.removeCallbacks(aimRecenter)
                GamepadBridge.setRight(0f, 0f)
                aimPointer = -1
                updateAimAppearance()
            }
        }
        panel.addView(aimMode)
        addAimPreference(panel, "Horizontal sensitivity", "aim_sensitivity_x", .10f, 3.00f, 290, .86f)
        addAimPreference(panel, "Vertical sensitivity", "aim_sensitivity_y", .10f, 3.00f, 290, .76f)
        addAimPreference(panel, "Tracking / micro-aim response", "aim_precision_curve", .80f, 1.60f, 80, .98f)
        addAimPreference(panel, "Flick strength / boost", "aim_flick_strength", 1.00f, 3.50f, 50, 1.45f)
        addAimPreference(panel, "Flick activation threshold", "aim_flick_threshold", .05f, .50f, 45, .14f)
        addAimPreference(panel, "Aim recenter delay (ms)", "aim_recenter_ms", 15f, 200f, 185, 55f)
        addAimPreference(panel, "Left stick dead zone", "left_stick_deadzone", 0f, .30f, 30, .12f)

        // Named profiles preserve the complete native layout and aim calibration.
        val profileHeading = TextView(this).apply {
            text = "CONTROLLER PROFILES"
            setTextColor(Color.WHITE); textSize = 13f
            setPadding(0, dp(14), 0, dp(4))
        }
        panel.addView(profileHeading)
        val profileNames = mutableListOf("Default")
        val profileSpinner = Spinner(this)
        val profileAdapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, profileNames)
        profileSpinner.adapter = profileAdapter
        panel.addView(profileSpinner)
        val profileNameInput = EditText(this).apply {
            hint = "Name this profile"
            setSingleLine(true)
            setTextColor(Color.WHITE)
            setHintTextColor(0xffaaaaaa.toInt())
        }
        panel.addView(profileNameInput)
        fun storedProfiles(): JSONObject = try {
            JSONObject(prefs.getString("profiles", "{}") ?: "{}")
        } catch (_: Exception) { JSONObject() }
        fun refreshProfileList(select: String = prefs.getString("active_profile", "Default") ?: "Default") {
            profileNames.clear()
            profileNames.add("Default")
            val profiles = storedProfiles()
            val iterator = profiles.keys()
            while (iterator.hasNext()) profileNames.add(iterator.next())
            profileAdapter.notifyDataSetChanged()
            profileSpinner.setSelection(profileNames.indexOf(select).coerceAtLeast(0))
        }
        var changingProfile = false
        profileSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (changingProfile) return
                val name = profileNames.getOrNull(position) ?: "Default"
                if (name == (prefs.getString("active_profile", "Default") ?: "Default")) return
                val profiles = storedProfiles()
                if (name == "Default") {
                    val savedProfiles = profiles.toString()
                    resetLayout()
                    prefs.edit().putString("profiles", savedProfiles).putString("active_profile", "Default").apply()
                } else {
                    val snapshot = profiles.optJSONObject(name) ?: return
                    val editPrefs = prefs.edit()
                    val keys = snapshot.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val value = snapshot.opt(key)
                        when (value) {
                            is Boolean -> editPrefs.putBoolean(key, value)
                            is Int -> editPrefs.putInt(key, value)
                            is Long -> editPrefs.putLong(key, value)
                            is Number -> editPrefs.putFloat(key, value.toFloat())
                            is String -> editPrefs.putString(key, value)
                        }
                    }
                    editPrefs.putString("profiles", profiles.toString()).putString("active_profile", name).apply()
                    controls.forEach { (key, control) ->
                        control.alpha = prefs.getFloat("${key}_opacity", .30f)
                        try { wm.updateViewLayout(control, params(placement(key))) } catch (_: Exception) {}
                    }
                }
            }
        }
        val profileActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun profileAction(label: String, action: () -> Unit) = TextView(this).apply {
            text = label; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding(dp(8), dp(12), dp(8), dp(12))
            background = glass(10f, 0x55404b5a)
            setOnClickListener { action() }
        }
        profileActions.addView(profileAction("SAVE PROFILE") {
            val name = profileNameInput.text.toString().trim().take(32)
            if (name.isBlank() || name == "Default") {
                profileNameInput.error = "Choose a profile name"
            } else {
                saveLayout()
                val snapshot = JSONObject()
                prefs.all.forEach { (key, value) ->
                    if (key != "profiles" && key != "active_profile") snapshot.put(key, value)
                }
                val profiles = storedProfiles().put(name, snapshot)
                prefs.edit().putString("profiles", profiles.toString()).putString("active_profile", name).apply()
                refreshProfileList(name)
            }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        profileActions.addView(profileAction("DELETE") {
            val name = profileNames.getOrNull(profileSpinner.selectedItemPosition) ?: "Default"
            if (name != "Default") {
                val profiles = storedProfiles()
                profiles.remove(name)
                val savedProfiles = profiles.toString()
                resetLayout()
                prefs.edit().putString("profiles", savedProfiles).putString("active_profile", "Default").apply()
                refreshProfileList("Default")
            }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        panel.addView(profileActions)
        refreshProfileList()

        val diagnosticsHeading = TextView(this).apply {
            text = "LIVE INPUT DIAGNOSTICS"
            setTextColor(Color.WHITE); textSize = 13f
            setPadding(0, dp(12), 0, dp(4))
        }
        panel.addView(diagnosticsHeading)
        val diagnostics = TextView(this).apply {
            setTextColor(0xffb9f5d0.toInt()); textSize = 11f
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = glass(8f, 0x66303030)
            text = "Controller: ${GamepadBridge.status}\\nAim pointer: idle\\nLeft stick: idle\\nButtons held: 0"
        }
        val diagnosticsToggle = TextView(this).apply {
            text = "REFRESH DIAGNOSTICS"
            setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding(dp(8), dp(10), dp(8), dp(10))
            setOnClickListener {
                val held = activeButtonPointers.values.sumOf { it.size }
                text = "REFRESH DIAGNOSTICS"
                diagnostics.text = "Controller: ${GamepadBridge.status}\\nAim pointer: ${if (aimPointer >= 0) "active" else "idle"}\\nLeft stick: ${if (stickPointer >= 0) "active" else "idle"}\\nButtons held: $held\\nProfile: ${prefs.getString("active_profile", "Default")}"
            }
        }
        panel.addView(diagnostics)
        panel.addView(diagnosticsToggle)

        val historyButtons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun historyButton(label: String, action: () -> Unit) = TextView(this).apply {
            text = label; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = glass(10f, 0x55404b5a)
            setOnClickListener { action() }
        }
        historyButtons.addView(historyButton("UNDO") { undoLayout() }, LinearLayout.LayoutParams(0, -2, 1f))
        historyButtons.addView(historyButton("REDO") { redoLayout() }, LinearLayout.LayoutParams(0, -2, 1f))
        panel.addView(historyButtons)

        // Preserve the superior glass editor and all slider-based fine tuning.
        // The only workflow change is restoring the original direct-drag mode.
        editMode = false
        val editHint = TextView(this).apply {
            text = "DIRECT MOVE  ·  Tap MOVE CONTROLS, then drag any on-screen control into place. Use the sliders above for precise sizing and positioning."
            textSize = 11f
            setTextColor(0xffb8c7d8.toInt())
            setPadding(dp(12), dp(11), dp(12), dp(11))
            background = glass(14f, 0x332c3948)
        }
        panel.addView(editHint)
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, dp(2))
        }
        fun editorAction(label: String, accent: Boolean = false, action: () -> Unit) =
            TextView(this).apply {
                text = label
                textSize = 11f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setTextColor(if (accent) 0xff07131f.toInt() else Color.WHITE)
                gravity = Gravity.CENTER
                setPadding(dp(7), dp(14), dp(7), dp(14))
                background = glass(13f, if (accent) 0xff8bd5ff.toInt() else 0xff293543.toInt())
                setOnClickListener { action() }
            }
        val move = editorAction("MOVE CONTROLS", true) {
            editMode = true
            controls.values.forEach { it.alpha = .58f }
            // This panel overlays the controls and intercepts their touch events.
            // Remove it while dragging so the original Build 116 edit workflow works.
            closeLayoutEditor()
            showEditSaveChip()
        }
        val save = editorAction("SAVE LAYOUT") {
            saveLayout()
            editMode = false
            controls.values.forEach { it.alpha = prefs.getFloat("${it.tag}_opacity", .30f) }
            closeLayoutEditor()
        }
        val reset = editorAction("RESET") {
            resetLayout()
            refresh()
        }
        buttons.addView(move, LinearLayout.LayoutParams(0, -2, 1.2f).apply { rightMargin = dp(6) })
        buttons.addView(save, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(6) })
        buttons.addView(reset, LinearLayout.LayoutParams(0, -2, .72f))
        panel.addView(buttons)
        val scroller = ScrollView(this).apply {
            isFillViewport = true
            addView(panel)
        }
        val close = TextView(this).apply {
            text = "×"; textSize = 25f; gravity = Gravity.CENTER
            setTextColor(Color.WHITE); setPadding(dp(12), 0, dp(12), 0)
            setOnClickListener { closeLayoutEditor() }
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(title, LinearLayout.LayoutParams(0, -2, 1f))
            addView(close, LinearLayout.LayoutParams(dp(44), dp(44)))
            background = glass(12f, 0x332b3542)
        }
        // Replace the original title row with a compact draggable header.
        panel.removeView(title)
        panel.addView(header, 0)
        val editorRoot = FrameLayout(this).apply {
            background = glass(22f, 0xf2171b22.toInt())
            addView(scroller, FrameLayout.LayoutParams(-1, -1))
            elevation = dp(24).toFloat()
        }
        val panelLp = WindowManager.LayoutParams(
            prefs.getInt("editor_width", min((screenWidth() * .92f).roundToInt(), dp(620))).coerceIn(dp(260), screenWidth()),
            prefs.getInt("editor_height", (screenHeight() * .72f).roundToInt()).coerceIn(dp(220), screenHeight()),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = prefs.getInt("editor_x", max(0, (screenWidth() - this.width) / 2)).coerceIn(0, max(0, screenWidth() - this.width))
            y = prefs.getInt("editor_y", dp(24)).coerceIn(0, max(0, screenHeight() - this.height))
        }
        editorView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        val resizeGrip = TextView(this).apply {
            text = "◢"
            textSize = 19f
            gravity = Gravity.CENTER
            setTextColor(0xffb8dfff.toInt())
            background = glass(10f, 0xee26384a.toInt())
            contentDescription = "Resize customization panel"
        }
        editorRoot.addView(resizeGrip, FrameLayout.LayoutParams(dp(38), dp(38), Gravity.BOTTOM or Gravity.RIGHT))
        wm.addView(editorRoot, panelLp)
        editorView = editorRoot
        var panelDragX = 0f; var panelDragY = 0f
        var panelOriginX = panelLp.x; var panelOriginY = panelLp.y
        header.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    panelDragX = event.rawX; panelDragY = event.rawY
                    val current = editorRoot.layoutParams as WindowManager.LayoutParams
                    panelOriginX = current.x; panelOriginY = current.y
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val attrs = editorRoot.layoutParams as WindowManager.LayoutParams
                    attrs.x = (panelOriginX + (event.rawX - panelDragX).roundToInt()).coerceIn(0, max(0, screenWidth() - attrs.width))
                    attrs.y = (panelOriginY + (event.rawY - panelDragY).roundToInt()).coerceIn(0, max(0, screenHeight() - attrs.height))
                    wm.updateViewLayout(editorRoot, attrs)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val attrs = editorRoot.layoutParams as WindowManager.LayoutParams
                    prefs.edit().putInt("editor_x", attrs.x).putInt("editor_y", attrs.y).commit()
                    true
                }
                else -> true
            }
        }
        var resizeStartX = 0f; var resizeStartY = 0f
        var resizeStartWidth = panelLp.width; var resizeStartHeight = panelLp.height
        resizeGrip.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    resizeStartX = event.rawX; resizeStartY = event.rawY
                    val attrs = editorRoot.layoutParams as WindowManager.LayoutParams
                    resizeStartWidth = attrs.width; resizeStartHeight = attrs.height
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val attrs = editorRoot.layoutParams as WindowManager.LayoutParams
                    attrs.width = (resizeStartWidth + event.rawX - resizeStartX).roundToInt().coerceIn(dp(260), screenWidth())
                    attrs.height = (resizeStartHeight + event.rawY - resizeStartY).roundToInt().coerceIn(dp(220), screenHeight())
                    attrs.x = attrs.x.coerceIn(0, max(0, screenWidth() - attrs.width))
                    attrs.y = attrs.y.coerceIn(0, max(0, screenHeight() - attrs.height))
                    wm.updateViewLayout(editorRoot, attrs)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val attrs = editorRoot.layoutParams as WindowManager.LayoutParams
                    prefs.edit().putInt("editor_width", attrs.width).putInt("editor_height", attrs.height)
                        .putInt("editor_x", attrs.x).putInt("editor_y", attrs.y).commit()
                    true
                }
                else -> true
            }
        }
        refresh()
        } catch (error: RuntimeException) {
            editorView?.let { attached -> try { wm.removeView(attached) } catch (_: RuntimeException) {} }
            editorView = null
            android.util.Log.e("TouchpadOverlay", "Customization panel failed to open", error)
        }
    }

    private fun layoutSnapshot(): JSONObject {
        val snapshot = JSONObject()
        controls.forEach { (key, view) ->
            val lp = view.layoutParams as? WindowManager.LayoutParams ?: return@forEach
            snapshot.put(key, JSONObject()
                .put("x", lp.x.toDouble() / screenWidth().coerceAtLeast(1))
                .put("y", lp.y.toDouble() / screenHeight().coerceAtLeast(1))
                .put("w", lp.width.toDouble() / screenWidth().coerceAtLeast(1))
                .put("h", lp.height.toDouble() / screenHeight().coerceAtLeast(1))
                .put("opacity", view.alpha.toDouble()))
        }
        return snapshot
    }

    private fun rememberLayout() {
        undoLayouts.addLast(layoutSnapshot())
        while (undoLayouts.size > 30) undoLayouts.removeFirst()
        redoLayouts.clear()
    }

    private fun restoreLayoutSnapshot(snapshot: JSONObject) {
        controls.forEach { (key, view) ->
            val saved = snapshot.optJSONObject(key) ?: return@forEach
            val placement = Placement(
                (saved.optDouble("x", 0.0) * screenWidth()).toFloat(),
                (saved.optDouble("y", 0.0) * screenHeight()).toFloat(),
                (saved.optDouble("w", 0.1) * screenWidth()).toFloat(),
                (saved.optDouble("h", 0.1) * screenHeight()).toFloat()
            )
            try { wm.updateViewLayout(view, params(placement)) } catch (_: Exception) {}
            view.alpha = saved.optDouble("opacity", .30).toFloat().coerceIn(.05f, 1f)
        }
        saveLayout()
    }

    private fun undoLayout() {
        if (undoLayouts.isEmpty()) return
        redoLayouts.addLast(layoutSnapshot())
        restoreLayoutSnapshot(undoLayouts.removeLast())
    }

    private fun redoLayout() {
        if (redoLayouts.isEmpty()) return
        undoLayouts.addLast(layoutSnapshot())
        restoreLayoutSnapshot(redoLayouts.removeLast())
    }

    private fun closeLayoutEditor() {
        editorView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        editorView = null
        selectedControlBadge = null
    }

    private fun showEditSaveChip() {
        if (editSaveChip != null) return
        val chip = TextView(this).apply {
            text = "SAVE LAYOUT"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = glass(16f, 0xee27313d.toInt())
            setPadding(dp(18), dp(10), dp(18), dp(10))
            setOnClickListener {
                saveLayout()
                editMode = false
                controls.values.forEach { it.alpha = prefs.getFloat("${it.tag}_opacity", .30f) }
            closeLayoutEditor()
                try { wm.removeView(this) } catch (_: Exception) {}
                views.remove(this)
                editSaveChip = null
            }
        }
        val lp = WindowManager.LayoutParams(
            dp(150), dp(48), WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; y = dp(14) }
        wm.addView(chip, lp)
        views.add(chip)
        editSaveChip = chip
    }

    private fun addAimPreference(
        panel: LinearLayout, label: String, key: String,
        minValue: Float, maxValue: Float, steps: Int, defaultValue: Float
    ) {
        val valueLabel = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 12f
        }
        panel.addView(valueLabel)
        val bar = SeekBar(this).apply { max = steps }
        fun update(progress: Int, save: Boolean) {
            val value = minValue + (maxValue - minValue) * progress / steps.toFloat()
            valueLabel.text = "$label: " + String.format(java.util.Locale.US, "%.2f", value) +
                if (key == "aim_flick_strength") "×" else ""
            if (save) prefs.edit().putFloat(key, value).apply()
        }
        bar.progress = (((prefs.getFloat(key, defaultValue) - minValue) /
            (maxValue - minValue)) * steps).roundToInt().coerceIn(0, steps)
        update(bar.progress, false)
        bar.setOnSeekBarChangeListener(seekListener { update(it, true) })
        panel.addView(bar)
    }

    private fun seekListener(change: (Int) -> Unit) = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) { if (fromUser) change(progress) }
        override fun onStartTrackingTouch(seekBar: SeekBar?) {}
        override fun onStopTrackingTouch(seekBar: SeekBar?) {}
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
        inputHandler.removeCallbacks(aimRecenter)
        // Preserve the current geometry even if Android stops/recreates the
        // overlay during a controller disconnect or service lifecycle change.
        if (controls.isNotEmpty()) saveLayout()
        GamepadBridge.publishNeutral()
        closeLayoutEditor()
        views.forEach { try { wm.removeView(it) } catch (_: Exception) {} }
        views.clear(); controls.clear(); editSaveChip = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
