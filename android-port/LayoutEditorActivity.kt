package com.gyropad.android

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Dedicated in-app layout studio. It edits the same normalized preferences
 * consumed by GyropadOverlayService, without creating a second overlay window.
 */
class LayoutEditorActivity : Activity() {
    companion object {
        const val EXTRA_RESUME_OVERLAY = "resume_overlay_after_layout_editor"
    }

    private val prefs by lazy { getSharedPreferences("gamepad_layout", MODE_PRIVATE) }
    private lateinit var preview: FrameLayout
    private lateinit var selectedLabel: TextView
    private lateinit var sizeBar: SeekBar
    private lateinit var opacityBar: SeekBar
    private lateinit var resizeHandle: TextView
    private val controlViews = linkedMapOf<String, TextView>()
    private val labels = linkedMapOf(
        "AIM" to "AIM", "LEFT_STICK" to "L-STICK",
        "A" to "A", "B" to "B", "X" to "X", "Y" to "Y",
        "LB" to "LB", "RB" to "RB", "LT" to "LT", "RT" to "RT",
        "SELECT" to "SELECT", "START" to "START", "L3" to "L3", "R3" to "R3",
        "UP" to "↑", "DOWN" to "↓", "LEFT" to "←", "RIGHT" to "→"
    )
    private data class Placement(val x: Float, val y: Float, val w: Float, val h: Float)
    private val defaults = mapOf(
        "AIM" to Placement(.51f,.47f,.44f,.41f),
        "LEFT_STICK" to Placement(.20f,.62f,.12f,.12f),
        "LB" to Placement(.03f,.10f,.15f,.08f),
        "LT" to Placement(.03f,.01f,.15f,.08f),
        "RB" to Placement(.86f,.10f,.13f,.07f),
        "RT" to Placement(.83f,.00f,.15f,.08f),
        "SELECT" to Placement(.40f,.00f,.08f,.04f),
        "START" to Placement(.52f,.00f,.08f,.04f),
        "Y" to Placement(.70f,.00f,.045f,.08f),
        "A" to Placement(.75f,.00f,.045f,.08f),
        "X" to Placement(.70f,.08f,.045f,.08f),
        "B" to Placement(.76f,.10f,.045f,.08f),
        "R3" to Placement(.91f,.20f,.05f,.09f),
        "UP" to Placement(.09f,.43f,.045f,.09f),
        "LEFT" to Placement(.045f,.53f,.045f,.09f),
        "RIGHT" to Placement(.135f,.53f,.045f,.09f),
        "DOWN" to Placement(.09f,.63f,.045f,.09f),
        "L3" to Placement(.045f,.79f,.045f,.09f)
    )
    private var selectedKey = "AIM"
    private var suppressSlider = false
    private var previewWidth = 1
    private var previewHeight = 1
    private var snapToGrid = false
    private val lockedControls = mutableSetOf<String>()
    private val undoStack = ArrayDeque<Map<String, Placement>>()
    private val redoStack = ArrayDeque<Map<String, Placement>>()
    private var restoringHistory = false

    private fun snapshot(): Map<String, Placement> = controlViews.mapValues { (_, view) ->
        val lp = view.layoutParams as FrameLayout.LayoutParams
        Placement(lp.leftMargin.toFloat() / previewWidth.coerceAtLeast(1),
            lp.topMargin.toFloat() / previewHeight.coerceAtLeast(1),
            lp.width.toFloat() / previewWidth.coerceAtLeast(1),
            lp.height.toFloat() / previewHeight.coerceAtLeast(1))
    }

    private fun recordUndo() {
        if (restoringHistory || controlViews.isEmpty()) return
        undoStack.addLast(snapshot())
        while (undoStack.size > 40) undoStack.removeFirst()
        redoStack.clear()
    }

    private fun applySnapshot(state: Map<String, Placement>) {
        restoringHistory = true
        state.forEach { (key, p) ->
            val view = controlViews[key] ?: return@forEach
            val lp = view.layoutParams as FrameLayout.LayoutParams
            lp.width = max(dp(24), (p.w * previewWidth).roundToInt())
            lp.height = max(dp(22), (p.h * previewHeight).roundToInt())
            lp.leftMargin = (p.x * previewWidth).roundToInt().coerceIn(0, max(0, previewWidth-lp.width))
            lp.topMargin = (p.y * previewHeight).roundToInt().coerceIn(0, max(0, previewHeight-lp.height))
            view.layoutParams = lp
        }
        restoringHistory = false
    }

    private fun undo() {
        if (undoStack.isEmpty()) return
        redoStack.addLast(snapshot())
        applySnapshot(undoStack.removeLast())
    }

    private fun redo() {
        if (redoStack.isEmpty()) return
        undoStack.addLast(snapshot())
        applySnapshot(redoStack.removeLast())
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()
    private fun card(color: Int, stroke: Int = 0x33ffffff) = GradientDrawable().apply {
        cornerRadius = dp(14).toFloat()
        setColor(color)
        setStroke(dp(1), stroke)
    }
    private fun placement(key: String): Placement {
        val d = defaults.getValue(key)
        return Placement(
            prefs.getFloat("${key}_x", d.x), prefs.getFloat("${key}_y", d.y),
            prefs.getFloat("${key}_w", d.w), prefs.getFloat("${key}_h", d.h)
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = 0xff0b1018.toInt()
        window.navigationBarColor = 0xff0b1018.toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(12))
            setBackgroundColor(0xff0b1018.toInt())
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(12))
        }
        val heading = TextView(this).apply {
            text = "LAYOUT STUDIO\nDrag controls to arrange your screen"
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xfff0f6fc.toInt())
        }
        header.addView(heading, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(TextView(this).apply {
            text = "×"; textSize = 28f; gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setOnClickListener { finishAndRestore(false) }
        }, LinearLayout.LayoutParams(dp(42), dp(48)))
        root.addView(header)

        preview = FrameLayout(this).apply {
            background = card(0xff111c29.toInt(), 0x557edbff)
            clipChildren = true
            clipToPadding = true
        }
        root.addView(preview, LinearLayout.LayoutParams(-1, 0, 1f).apply {
            bottomMargin = dp(12)
        })

        val settings = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(8))
            background = card(0xff141e2a.toInt())
        }
        selectedLabel = TextView(this).apply {
            textSize = 12f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xff9be2ff.toInt())
        }
        settings.addView(selectedLabel)
        settings.addView(TextView(this).apply {
            text = "CONTROL SIZE"; textSize = 9f; setTextColor(0xff8d9cad.toInt())
            setPadding(0, dp(8), 0, 0)
        })
        sizeBar = SeekBar(this).apply { max = 150; progress = 50 }
        settings.addView(sizeBar)
        settings.addView(TextView(this).apply {
            text = "OPACITY"; textSize = 9f; setTextColor(0xff8d9cad.toInt())
            setPadding(0, dp(4), 0, 0)
        })
        opacityBar = SeekBar(this).apply { max = 100; progress = 30 }
        settings.addView(opacityBar)

        val advancedPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = card(0xff101a25.toInt())
        }
        advancedPanel.addView(TextView(this).apply {
            text = "ADVANCED TOUCHPAD AIMING"
            textSize = 10f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xff9be2ff.toInt())
            setPadding(0, dp(10), 0, dp(2))
        })
        val aimModeButton = action("AIM MODE: SWIPE TOUCHPAD", false) { }
        fun refreshAimModeLabel() {
            val mode = prefs.getString("aim_mode", "touchpad") ?: "touchpad"
            aimModeButton.text = if (mode == "right_stick") "AIM MODE: RIGHT STICK" else "AIM MODE: SWIPE TOUCHPAD"
        }
        aimModeButton.setOnClickListener {
            val next = if ((prefs.getString("aim_mode", "touchpad") ?: "touchpad") == "right_stick") "touchpad" else "right_stick"
            prefs.edit().putString("aim_mode", next).apply()
            refreshAimModeLabel()
        }
        refreshAimModeLabel()
        advancedPanel.addView(aimModeButton, LinearLayout.LayoutParams(-1, dp(38)).apply { bottomMargin = dp(4) })
        addAimSlider(advancedPanel, "HORIZONTAL SENSITIVITY", "aim_sensitivity_x", .10f, 3.00f, .86f)
        addAimSlider(advancedPanel, "VERTICAL SENSITIVITY", "aim_sensitivity_y", .10f, 3.00f, .76f)
        addAimSlider(advancedPanel, "PRECISION / TRACKING CURVE", "aim_precision_curve", .80f, 1.60f, .98f)
        addAimSlider(advancedPanel, "FLICK STRENGTH", "aim_flick_strength", 1.00f, 3.50f, 1.45f)
        addAimSlider(advancedPanel, "FLICK ACTIVATION THRESHOLD", "aim_flick_threshold", .05f, .50f, .16f)
        addAimSlider(advancedPanel, "LEFT STICK DEAD ZONE", "left_stick_deadzone", 0f, .30f, .12f)
        addIntAimSlider(advancedPanel, "AIM RECENTER DELAY (MS)", "aim_recenter_delay_ms", 20, 150, 38)
        val settingsScroll = ScrollView(this).apply {
            isFillViewport = false
            clipToPadding = false
            addView(settings)
        }

        val advancedToggle = action("AIM SETTINGS  ▾", false) { }
        val advancedScroll = ScrollView(this).apply {
            visibility = View.GONE
            isFillViewport = false
            clipToPadding = false
            addView(advancedPanel)
        }
        advancedToggle.setOnClickListener {
            val opening = advancedScroll.visibility != View.VISIBLE
            advancedScroll.visibility = if (opening) View.VISIBLE else View.GONE
            advancedToggle.text = if (opening) "AIM SETTINGS  ▴" else "AIM SETTINGS  ▾"
        }
        settings.addView(advancedToggle, LinearLayout.LayoutParams(-1, dp(36)).apply {
            topMargin = dp(6)
        })
        root.addView(settings)
        root.addView(advancedScroll, LinearLayout.LayoutParams(-1, dp(150)).apply {
            bottomMargin = dp(6)
        })


        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(action("RESET", false) { resetPreview() },
            LinearLayout.LayoutParams(0, dp(48), 1f).apply { rightMargin = dp(6) })
        actions.addView(action("CANCEL", false) { finishAndRestore(false) },
            LinearLayout.LayoutParams(0, dp(48), 1f).apply { rightMargin = dp(6) })
        actions.addView(action("SAVE LAYOUT", true) { saveLayout(); finishAndRestore(true) },
            LinearLayout.LayoutParams(0, dp(48), 1.35f))
        val editTools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val snapButton = action("SNAP: OFF", false) { }
        snapButton.setOnClickListener {
            snapToGrid = !snapToGrid
            prefs.edit().putBoolean("snap_to_grid", snapToGrid).apply()
            snapButton.text = if (snapToGrid) "SNAP: ON" else "SNAP: OFF"
        }
        editTools.addView(snapButton, LinearLayout.LayoutParams(0, dp(40), 1f).apply { rightMargin = dp(4) })
        val lockButton = action("LOCK", false) { }
        lockButton.setOnClickListener {
            if (selectedKey in lockedControls) { lockedControls.remove(selectedKey); lockButton.text = "LOCK" }
            else { lockedControls.add(selectedKey); lockButton.text = "UNLOCK" }
            prefs.edit().putStringSet("locked_controls", lockedControls.toSet()).apply()
        }
        editTools.addView(lockButton, LinearLayout.LayoutParams(0, dp(40), 1f).apply { rightMargin = dp(4) })
        editTools.addView(action("UNDO", false) { undo() }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { rightMargin = dp(4) })
        editTools.addView(action("REDO", false) { redo() }, LinearLayout.LayoutParams(0, dp(40), 1f))
        root.addView(editTools, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        root.addView(actions)
        setContentView(root)

        sizeBar.setOnSeekBarChangeListener(listener { applySelectedSize(it) })
        opacityBar.setOnSeekBarChangeListener(listener {
            if (!suppressSlider) controlViews[selectedKey]?.alpha = (it / 100f).coerceIn(.10f, 1f)
        })
        snapToGrid = prefs.getBoolean("snap_to_grid", false)
        lockedControls.addAll(prefs.getStringSet("locked_controls", emptySet()) ?: emptySet())
        preview.post { buildPreview() }
    }

    private fun addAimSlider(
        parent: LinearLayout, title: String, key: String,
        minValue: Float, maxValue: Float, defaultValue: Float
    ) {
        val scale = 100
        val current = prefs.getFloat(key, defaultValue).coerceIn(minValue, maxValue)
        val valueLabel = TextView(this).apply {
            text = "$title  ·  %.2f".format(current)
            textSize = 9f
            setTextColor(0xffaab8c7.toInt())
            setPadding(0, dp(5), 0, 0)
        }
        parent.addView(valueLabel)
        val slider = SeekBar(this).apply {
            max = ((maxValue - minValue) * scale).roundToInt()
            progress = ((current - minValue) * scale).roundToInt().coerceIn(0, max)
        }
        slider.setOnSeekBarChangeListener(listener { progress ->
            val value = (minValue + progress / scale.toFloat()).coerceIn(minValue, maxValue)
            prefs.edit().putFloat(key, value).apply()
            valueLabel.text = "$title  ·  %.2f".format(value)
        })
        parent.addView(slider)
    }

    private fun addIntAimSlider(parent: LinearLayout, title: String, key: String,
                                minValue: Int, maxValue: Int, defaultValue: Int) {
        val valueLabel = TextView(this).apply {
            text = "$title  ·  ${prefs.getInt(key, defaultValue)}"
            textSize = 9f; setTextColor(0xffaab8c7.toInt()); setPadding(0, dp(5), 0, 0)
        }
        parent.addView(valueLabel)
        val slider = SeekBar(this).apply {
            max = maxValue - minValue
            progress = prefs.getInt(key, defaultValue).coerceIn(minValue, maxValue) - minValue
        }
        slider.setOnSeekBarChangeListener(listener { progress ->
            val value = minValue + progress
            prefs.edit().putInt(key, value).apply()
            valueLabel.text = "$title  ·  $value"
        })
        parent.addView(slider)
    }
    private fun action(label: String, primary: Boolean, callback: () -> Unit) = TextView(this).apply {
        text = label; gravity = Gravity.CENTER; textSize = 11f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(if (primary) 0xff07131f.toInt() else Color.WHITE)
        background = card(if (primary) 0xff8bd5ff.toInt() else 0xff263443.toInt())
        setOnClickListener { callback() }
    }

    private fun listener(change: (Int) -> Unit) = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
            if (fromUser) change(value)
        }
        override fun onStartTrackingTouch(bar: SeekBar?) {}
        override fun onStopTrackingTouch(bar: SeekBar?) {}
    }

    private fun buildPreview() {
        if (preview.width <= 0 || preview.height <= 0) return
        previewWidth = preview.width; previewHeight = preview.height
        preview.removeAllViews()
        controlViews.clear()
        labels.forEach { (key, label) ->
            val p = placement(key)
            val view = TextView(this).apply {
                text = label
                textSize = if (key == "AIM") 10f else 11f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setTextColor(0xffe9f5ff.toInt())
                alpha = prefs.getFloat("${key}_opacity", .30f).coerceIn(.10f, 1f)
                background = card(if (key == "AIM") 0x443b91b8 else 0x66505f70)
                isClickable = true
                contentDescription = "Drag ${labels[key]} to reposition"
            }
            val w = max(dp(24), (p.w * previewWidth).roundToInt())
            val h = max(dp(22), (p.h * previewHeight).roundToInt())
            val lp = FrameLayout.LayoutParams(w, h).apply {
                leftMargin = (p.x * previewWidth).roundToInt().coerceIn(0, max(0, previewWidth - w))
                topMargin = (p.y * previewHeight).roundToInt().coerceIn(0, max(0, previewHeight - h))
                gravity = Gravity.TOP or Gravity.LEFT
            }
            view.setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        select(key)
                        if (key in lockedControls) return@setOnTouchListener true
                        recordUndo()
                        val params = v.layoutParams as FrameLayout.LayoutParams
                        v.tag = floatArrayOf(event.rawX, event.rawY, params.leftMargin.toFloat(), params.topMargin.toFloat())
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val start = v.tag as? FloatArray ?: return@setOnTouchListener true
                        val params = v.layoutParams as FrameLayout.LayoutParams
                        val rawX = (start[2] + event.rawX - start[0]).roundToInt()
                        val rawY = (start[3] + event.rawY - start[1]).roundToInt()
                        val grid = dp(12)
                        params.leftMargin = (if (snapToGrid) ((rawX + grid/2) / grid) * grid else rawX)
                            .coerceIn(0, max(0, previewWidth - params.width))
                        params.topMargin = (if (snapToGrid) ((rawY + grid/2) / grid) * grid else rawY)
                            .coerceIn(0, max(0, previewHeight - params.height))
                        v.layoutParams = params
                        if (key == selectedKey) positionResizeHandle()
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> true
                    else -> true
                }
            }
            controlViews[key] = view
            preview.addView(view, lp)
        }
        resizeHandle = TextView(this).apply {
            text = "↘"
            textSize = 18f
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xff07131f.toInt())
            background = card(0xff8bd5ff.toInt(), 0xffd8f3ff.toInt())
            elevation = dp(8).toFloat()
            contentDescription = "Drag to resize selected control"
            setOnTouchListener { handle, event ->
                val target = controlViews[selectedKey] ?: return@setOnTouchListener true
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        recordUndo()
                        val lp = target.layoutParams as FrameLayout.LayoutParams
                        handle.tag = floatArrayOf(event.rawX, event.rawY, lp.width.toFloat(), lp.height.toFloat())
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val start = handle.tag as? FloatArray ?: return@setOnTouchListener true
                        val lp = target.layoutParams as FrameLayout.LayoutParams
                        lp.width = max(dp(24), (start[2] + event.rawX - start[0]).roundToInt())
                        lp.height = max(dp(22), (start[3] + event.rawY - start[1]).roundToInt())
                        lp.width = lp.width.coerceAtMost((previewWidth - lp.leftMargin).coerceAtLeast(dp(24)))
                        lp.height = lp.height.coerceAtMost((previewHeight - lp.topMargin).coerceAtLeast(dp(22)))
                        target.layoutParams = lp
                        positionResizeHandle()
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> true
                    else -> true
                }
            }
        }
        preview.addView(resizeHandle, FrameLayout.LayoutParams(dp(36), dp(36)))
        select(selectedKey)
    }

    private fun positionResizeHandle() {
        if (!::resizeHandle.isInitialized) return
        val target = controlViews[selectedKey] ?: return
        val lp = target.layoutParams as FrameLayout.LayoutParams
        val handleLp = resizeHandle.layoutParams as? FrameLayout.LayoutParams
            ?: FrameLayout.LayoutParams(dp(36), dp(36))
        handleLp.leftMargin = (lp.leftMargin + lp.width - dp(18)).coerceIn(0, max(0, previewWidth - dp(36)))
        handleLp.topMargin = (lp.topMargin + lp.height - dp(18)).coerceIn(0, max(0, previewHeight - dp(36)))
        resizeHandle.layoutParams = handleLp
        target.bringToFront()
        resizeHandle.bringToFront()
    }

    private fun select(key: String) {
        selectedKey = key
        controlViews.forEach { (id, view) ->
            view.background = card(
                if (id == key) 0x99518fb0.toInt() else if (id == "AIM") 0x443b91b8 else 0x66505f70,
                if (id == key) 0xff8bd5ff.toInt() else 0x33ffffff
            )
        }
        selectedLabel.text = "SELECTED  ·  ${labels[key] ?: key}  ·  drag ↘ to resize"
        val p = placement(key)
        val d = defaults.getValue(key)
        val widthScale = if (d.w > 0f) p.w / d.w else 1f
        suppressSlider = true
        sizeBar.progress = ((widthScale.coerceIn(.4f, 3.4f) - .4f) / 3f * 150).roundToInt()
        opacityBar.progress = (prefs.getFloat("${key}_opacity", .30f) * 100).roundToInt().coerceIn(10, 100)
        suppressSlider = false
        if (controlViews.isNotEmpty()) positionResizeHandle()
    }

    private fun applySelectedSize(progress: Int) {
        if (suppressSlider) return
        recordUndo()
        val d = defaults.getValue(selectedKey)
        val scale = .4f + progress / 150f * 3f
        val view = controlViews[selectedKey] ?: return
        val params = view.layoutParams as FrameLayout.LayoutParams
        params.width = max(dp(24), (d.w * previewWidth * scale).roundToInt())
        params.height = max(dp(22), (d.h * previewHeight * scale).roundToInt())
        params.leftMargin = params.leftMargin.coerceIn(0, max(0, previewWidth - params.width))
        params.topMargin = params.topMargin.coerceIn(0, max(0, previewHeight - params.height))
        view.layoutParams = params
        positionResizeHandle()
    }

    private fun resetPreview() {
        recordUndo()
        defaults.keys.forEach { key ->
            prefs.edit().remove("${key}_x").remove("${key}_y")
                .remove("${key}_w").remove("${key}_h")
                .putFloat("${key}_opacity", .30f).apply()
        }
        buildPreview()
    }

    private fun saveLayout() {
        val edit = prefs.edit().putInt("layout_version", 3)
            .putLong("layout_saved_at_ms", System.currentTimeMillis())
            .putBoolean("snap_to_grid", snapToGrid)
            .putStringSet("locked_controls", lockedControls.toSet())
        controlViews.forEach { (key, view) ->
            val lp = view.layoutParams as FrameLayout.LayoutParams
            edit.putFloat("${key}_x", lp.leftMargin.toFloat() / previewWidth.coerceAtLeast(1))
            edit.putFloat("${key}_y", lp.topMargin.toFloat() / previewHeight.coerceAtLeast(1))
            edit.putFloat("${key}_w", lp.width.toFloat() / previewWidth.coerceAtLeast(1))
            edit.putFloat("${key}_h", lp.height.toFloat() / previewHeight.coerceAtLeast(1))
            edit.putFloat("${key}_opacity", view.alpha.coerceIn(.10f, 1f))
        }
        check(edit.commit()) { "Android could not save the layout" }
    }

    private fun finishAndRestore(saved: Boolean) {
        val resume = intent.getBooleanExtra(EXTRA_RESUME_OVERLAY, false)
        if (resume) startService(Intent(this, GyropadOverlayService::class.java))
        setResult(if (saved) RESULT_OK else RESULT_CANCELED)
        finish()
    }

    override fun onBackPressed() {
        finishAndRestore(false)
    }
}
