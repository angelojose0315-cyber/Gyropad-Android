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
import android.widget.PopupMenu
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
    private lateinit var widthBar: SeekBar
    private lateinit var heightBar: SeekBar
    private lateinit var roundnessBar: SeekBar
    private lateinit var opacityBar: SeekBar
    private lateinit var aimPositionGroup: LinearLayout
    private lateinit var aimXBar: SeekBar
    private lateinit var aimYBar: SeekBar
    private val sliderValueLabels = mutableMapOf<String, TextView>()
    private val controlViews = linkedMapOf<String, View>()
    private val labels = linkedMapOf(
        "AIM" to "AIM", "LEFT_STICK" to "L-STICK",
        "A" to "A", "B" to "B", "X" to "X", "Y" to "Y",
        "LB" to "LB", "RB" to "RB", "LT" to "LT", "RT" to "RT",
        "SELECT" to "SELECT", "START" to "START", "L3" to "L3", "R3" to "R3",
        "UP" to "▲", "DOWN" to "▼", "LEFT" to "◀", "RIGHT" to "▶"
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
    private lateinit var advancedAimPanel: LinearLayout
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
        val root = FrameLayout(this).apply { setBackgroundColor(0xff0b1018.toInt()) }
        val editorPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(4), dp(8), dp(6))
            background = card(0xf015202d.toInt(), 0x667edbff)
            elevation = dp(18).toFloat()
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(5))
        }
        val controlPicker = action("BUTTON  ▾", false) { }
        header.addView(controlPicker, LinearLayout.LayoutParams(0, dp(32), 1f).apply {
            rightMargin = dp(4)
        })
        controlPicker.setOnClickListener { anchor ->
            val menu = PopupMenu(this, anchor)
            labels.forEach { (key, label) ->
                menu.menu.add(0, key.hashCode(), 0, label).setOnMenuItemClickListener {
                    select(key, revealAimSettings = key == "AIM")
                    controlPicker.text = "$label  ▾"
                    true
                }
            }
            menu.show()
        }
        header.addView(TextView(this).apply {
            text = "×"; textSize = 28f; gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setOnClickListener { finishAndRestore(false) }
        }, LinearLayout.LayoutParams(dp(34), dp(34)))
        editorPanel.addView(header)
        val panelContent = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val panelScroll = ScrollView(this).apply {
            isFillViewport = false
            clipToPadding = false
            addView(panelContent)
        }
        editorPanel.addView(panelScroll, LinearLayout.LayoutParams(-1, 0, 1f))

        preview = FrameLayout(this).apply {
            background = card(0xff111c29.toInt(), 0x557edbff)
            clipChildren = true
            clipToPadding = true
        }
        root.addView(preview, FrameLayout.LayoutParams(-1, -1))

        val settings = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(9), dp(4), dp(9), dp(3))
            background = card(0xff141e2a.toInt())
        }
        val positionStyleSection = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val aimSection = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(3), 0, dp(4))
        }
        fun selectEditorTab(tab: Int) {
            positionStyleSection.visibility = if (tab == 0) View.VISIBLE else View.GONE
            aimSection.visibility = if (tab == 1) View.VISIBLE else View.GONE
            advancedAimPanel.visibility = if (tab == 1) View.VISIBLE else View.GONE
            for (i in 0 until tabRow.childCount) {
                val item = tabRow.getChildAt(i) as? TextView ?: continue
                item.alpha = if (i == tab) 1f else .58f
                item.background = card(if (i == tab) 0xff31516a.toInt() else 0xff202d3b.toInt())
            }
        }
        listOf("POSITION & STYLE", "AIM").forEachIndexed { index, title ->
            val tab = TextView(this).apply {
                text = title
                gravity = Gravity.CENTER
                textSize = 9f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                background = card(0xff202d3b.toInt())
                setPadding(dp(3), dp(7), dp(3), dp(7))
                setOnClickListener { selectEditorTab(index) }
            }
            tabRow.addView(tab, LinearLayout.LayoutParams(0, dp(30), 1f).apply {
                if (index < 2) rightMargin = dp(4)
            })
        }
        settings.addView(tabRow)
        fun geometryBar(parent: LinearLayout, title: String): SeekBar {
            val valueLabel = TextView(this).apply {
                text = "$title  ·  50"; textSize = 8f
                setTextColor(0xff8d9cad.toInt()); setPadding(0, dp(2), 0, 0)
            }
            sliderValueLabels[title] = valueLabel
            parent.addView(valueLabel)
            return SeekBar(this).apply { max = 100; progress = 50 }.also { parent.addView(it) }
        }
        widthBar = geometryBar(positionStyleSection, "WIDTH")
        heightBar = geometryBar(positionStyleSection, "HEIGHT")
        aimPositionGroup = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        aimXBar = geometryBar(aimPositionGroup, "AIM ZONE X POSITION")
        aimYBar = geometryBar(aimPositionGroup, "AIM ZONE Y POSITION")
        positionStyleSection.addView(aimPositionGroup)
        roundnessBar = geometryBar(positionStyleSection, "BUTTON ROUNDNESS")
        val roundnessValueLabel = TextView(this).apply {
            text = "BUTTON ROUNDNESS  ·  50%"; textSize = 9f
            setTextColor(0xff8d9cad.toInt()); setPadding(0, dp(4), 0, 0)
        }
        sliderValueLabels["BUTTON ROUNDNESS"] = roundnessValueLabel
        positionStyleSection.addView(roundnessValueLabel)
        val opacityValueLabel = TextView(this).apply {
            text = "OPACITY  ·  30%"; textSize = 9f
            setTextColor(0xff8d9cad.toInt()); setPadding(0, dp(4), 0, 0)
        }
        sliderValueLabels["OPACITY"] = opacityValueLabel
        positionStyleSection.addView(opacityValueLabel)
        opacityBar = SeekBar(this).apply { max = 100; progress = 30 }
        positionStyleSection.addView(opacityBar)

        advancedAimPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = card(0xff101a25.toInt())
        }
        val advancedPanel = advancedAimPanel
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
        addAimSlider(advancedPanel, "HIP-FIRE HORIZONTAL SENSITIVITY", "aim_sensitivity_x", .10f, 4.00f, .86f)
        addAimSlider(advancedPanel, "HIP-FIRE VERTICAL SENSITIVITY", "aim_sensitivity_y", .10f, 4.00f, .76f)
        addAimSlider(advancedPanel, "ADS HORIZONTAL SENSITIVITY", "aim_ads_sensitivity_x", .10f, 4.00f, .48f)
        addAimSlider(advancedPanel, "ADS VERTICAL SENSITIVITY", "aim_ads_sensitivity_y", .10f, 4.00f, .42f)
        advancedPanel.addView(TextView(this).apply {
            text = "ADS sensitivity is used while holding LT (aim down sights)."
            textSize = 8f; setTextColor(0xff8d9cad.toInt()); setPadding(0, dp(2), 0, dp(6))
        })

        val deadzoneCompensationButton = action("RIGHT STICK DEADZONE COMPENSATION: OFF", false) { }
        fun refreshDeadzoneCompensationLabel() {
            val enabled = prefs.getBoolean("aim_right_stick_deadzone_compensation", false)
            deadzoneCompensationButton.text = if (enabled)
                "RIGHT STICK DEADZONE COMPENSATION: ON"
            else "RIGHT STICK DEADZONE COMPENSATION: OFF"
        }
        refreshDeadzoneCompensationLabel()
        deadzoneCompensationButton.setOnClickListener {
            val enabled = !prefs.getBoolean("aim_right_stick_deadzone_compensation", false)
            prefs.edit().putBoolean("aim_right_stick_deadzone_compensation", enabled).apply()
            refreshDeadzoneCompensationLabel()
        }
        advancedPanel.addView(deadzoneCompensationButton, LinearLayout.LayoutParams(-1, dp(36)).apply {
            topMargin = dp(5); bottomMargin = dp(4)
        })
        addAimSlider(advancedPanel, "PRECISION / TRACKING CURVE", "aim_precision_curve", .80f, 1.60f, .98f)
        addAimSlider(advancedPanel, "FLICK ACCELERATION", "aim_acceleration", 1.00f, 3.50f, 1.45f)
        addAimSlider(advancedPanel, "FLICK THRESHOLD", "aim_flick_threshold", .05f, .50f, .14f)
        addAimSlider(advancedPanel, "LEFT STICK DEAD ZONE", "left_stick_deadzone", 0f, .30f, .12f)
        addAimSlider(advancedPanel, "RIGHT STICK DEADZONE LEVEL", "aim_right_stick_deadzone", 0f, .30f, .08f)
        addIntAimSlider(advancedPanel, "AIM RECENTER DELAY (MS)", "aim_recenter_delay_ms", 20, 180, 55)
        val invertYButton = action("INVERT VERTICAL: OFF", false) { }
        fun refreshInvertY() {
            invertYButton.text = if (prefs.getBoolean("aim_invert_y", false)) "INVERT VERTICAL: ON" else "INVERT VERTICAL: OFF"
        }
        refreshInvertY()
        invertYButton.setOnClickListener {
            prefs.edit().putBoolean("aim_invert_y", !prefs.getBoolean("aim_invert_y", false)).apply()
            refreshInvertY()
        }
        advancedPanel.addView(invertYButton, LinearLayout.LayoutParams(-1, dp(34)).apply { topMargin = dp(4) })
        settings.addView(positionStyleSection)
        settings.addView(aimSection)
        aimSection.addView(advancedAimPanel, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(2); bottomMargin = dp(2)
        })
        selectEditorTab(0)
        panelContent.addView(settings)


        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(action("RESET", false) { resetPreview() },
            LinearLayout.LayoutParams(0, dp(38), 1f).apply { rightMargin = dp(6) })
        actions.addView(action("CANCEL", false) { finishAndRestore(false) },
            LinearLayout.LayoutParams(0, dp(48), 1f).apply { rightMargin = dp(6) })
        actions.addView(action("SAVE LAYOUT", true) { saveLayout(); finishAndRestore(true) },
            LinearLayout.LayoutParams(0, dp(38), 1.35f))
        val editTools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val snapButton = action("SNAP: OFF", false) { }
        snapButton.setOnClickListener {
            snapToGrid = !snapToGrid
            prefs.edit().putBoolean("snap_to_grid", snapToGrid).apply()
            snapButton.text = if (snapToGrid) "SNAP: ON" else "SNAP: OFF"
        }
        editTools.addView(snapButton, LinearLayout.LayoutParams(0, dp(32), 1f).apply { rightMargin = dp(4) })
        val lockButton = action("LOCK", false) { }
        lockButton.setOnClickListener {
            if (selectedKey in lockedControls) { lockedControls.remove(selectedKey); lockButton.text = "LOCK" }
            else { lockedControls.add(selectedKey); lockButton.text = "UNLOCK" }
            prefs.edit().putStringSet("locked_controls", lockedControls.toSet()).apply()
        }
        editTools.addView(lockButton, LinearLayout.LayoutParams(0, dp(40), 1f).apply { rightMargin = dp(4) })
        editTools.addView(action("UNDO", false) { undo() }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { rightMargin = dp(4) })
        editTools.addView(action("REDO", false) { redo() }, LinearLayout.LayoutParams(0, dp(40), 1f))
        panelContent.addView(editTools, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        panelContent.addView(actions)
        val grip = TextView(this).apply {
            text = "━━━━━━━━"
            gravity = Gravity.CENTER
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xffb9d9ee.toInt())
            setPadding(0, dp(4), 0, dp(8))
            contentDescription = "Drag to move editor"
        }
        editorPanel.addView(grip, 0, LinearLayout.LayoutParams(-1, dp(34)))
        val screenWidth = resources.displayMetrics.widthPixels
        val screenHeight = resources.displayMetrics.heightPixels
        // Compact floating editor window; the full-screen preview remains behind it.
        val panelWidth = (screenWidth * .46f).roundToInt()
        val panelHeight = (screenHeight * .72f).roundToInt()
        editorPanel.background = card(0xf0182635.toInt(), 0x997edbff.toInt())
        editorPanel.elevation = dp(24).toFloat()
        root.addView(editorPanel, FrameLayout.LayoutParams(panelWidth, panelHeight,
            Gravity.END or Gravity.CENTER_VERTICAL).apply {
            rightMargin = dp(12)
        })
        preview.setBackgroundColor(Color.TRANSPARENT)
        setContentView(root)
        val minimizedButton = TextView(this).apply {
            text = "⚙"
            textSize = 27f
            gravity = Gravity.CENTER
            setTextColor(0xffeaf6ff.toInt())
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xff20384b.toInt())
                setStroke(dp(2), 0xff8bd5ff.toInt())
            }
            elevation = dp(22).toFloat()
            visibility = View.GONE
            contentDescription = "Open Edit Controls"
        }
        root.addView(minimizedButton, FrameLayout.LayoutParams(dp(58), dp(58),
            Gravity.END or Gravity.CENTER_VERTICAL).apply { rightMargin = dp(18) })
        var panelExpanded = true
        fun setPanelExpanded(expanded: Boolean) {
            panelExpanded = expanded
            editorPanel.visibility = if (expanded) View.VISIBLE else View.GONE
            minimizedButton.visibility = if (expanded) View.GONE else View.VISIBLE
        }
        var settingsDownX = 0f
        var settingsDownY = 0f
        var settingsStartTx = 0f
        var settingsStartTy = 0f
        var settingsMoved = false
        minimizedButton.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    settingsDownX = event.rawX
                    settingsDownY = event.rawY
                    settingsStartTx = view.translationX
                    settingsStartTy = view.translationY
                    settingsMoved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - settingsDownX
                    val dy = event.rawY - settingsDownY
                    if (kotlin.math.abs(dx) > dp(5) || kotlin.math.abs(dy) > dp(5)) settingsMoved = true
                    if (settingsMoved) {
                        val minX = -view.left.toFloat()
                        val maxX = (root.width - view.right).toFloat()
                        val minY = -view.top.toFloat()
                        val maxY = (root.height - view.bottom).toFloat()
                        view.translationX = (settingsStartTx + dx).coerceIn(minX, maxX)
                        view.translationY = (settingsStartTy + dy).coerceIn(minY, maxY)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!settingsMoved) setPanelExpanded(true)
                    true
                }
                MotionEvent.ACTION_CANCEL -> true
                else -> true
            }
        }
        var dragStartX = 0f
        var dragStartY = 0f
        var panelStartX = 0f
        var panelStartY = 0f
        var handleMoved = false
        grip.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragStartX = event.rawX
                    dragStartY = event.rawY
                    panelStartX = editorPanel.translationX
                    panelStartY = editorPanel.translationY
                    handleMoved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - dragStartX
                    val dy = event.rawY - dragStartY
                    if (kotlin.math.abs(dx) > dp(5) || kotlin.math.abs(dy) > dp(5)) handleMoved = true
                    if (handleMoved) {
                        val maxX = (root.width - editorPanel.width).coerceAtLeast(0).toFloat()
                        val maxY = (root.height - dp(54)).coerceAtLeast(0).toFloat()
                        val hidden = (editorPanel.height - dp(54)).coerceAtLeast(0).toFloat()
                        editorPanel.translationX = (panelStartX + dx).coerceIn(-editorPanel.left.toFloat(), maxX - editorPanel.left)
                        editorPanel.translationY = (panelStartY + dy).coerceIn(0f, maxY.coerceAtMost(hidden))
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!handleMoved) setPanelExpanded(false)
                    true
                }
                MotionEvent.ACTION_CANCEL -> true
                else -> true
            }
        }
        // Open immediately on entry; the handle is a one-tap collapse/expand target
        // and can be dragged horizontally or vertically to reposition the panel.
        editorPanel.post { setPanelExpanded(true) }

        widthBar.setOnSeekBarChangeListener(listener {
            sliderValueLabels["WIDTH"]?.text =
                if (selectedKey == "LEFT_STICK") "JOYSTICK SIZE  ·  ${it.coerceAtLeast(1)}%"
                else "WIDTH  ·  $it%"
            applySelectedGeometry(width = it)
        })
        fun updateAimPosition(x: Int? = null, y: Int? = null) {
            if (selectedKey != "AIM") return
            val view = controlViews["AIM"] ?: return
            val lp = view.layoutParams as FrameLayout.LayoutParams
            val centerX = x?.let { it / 100f } ?: ((lp.leftMargin + lp.width / 2f) / previewWidth)
            val centerY = y?.let { it / 100f } ?: ((lp.topMargin + lp.height / 2f) / previewHeight)
            x?.let { sliderValueLabels["AIM ZONE X POSITION"]?.text = "AIM ZONE X POSITION  ·  $it%" }
            y?.let { sliderValueLabels["AIM ZONE Y POSITION"]?.text = "AIM ZONE Y POSITION  ·  $it%" }
            lp.leftMargin = ((centerX * previewWidth) - lp.width / 2f).roundToInt().coerceIn(0, max(0, previewWidth - lp.width))
            lp.topMargin = ((centerY * previewHeight) - lp.height / 2f).roundToInt().coerceIn(0, max(0, previewHeight - lp.height))
            view.layoutParams = lp
            saveLayout()
        }
        aimXBar.setOnSeekBarChangeListener(listener { updateAimPosition(x = it) })
        aimYBar.setOnSeekBarChangeListener(listener { updateAimPosition(y = it) })
        heightBar.setOnSeekBarChangeListener(listener {
            sliderValueLabels["HEIGHT"]?.text = "HEIGHT  ·  $it%"
            if (selectedKey != "LEFT_STICK") applySelectedGeometry(height = it)
        })
        roundnessBar.setOnSeekBarChangeListener(listener { applySelectedRoundness(it) })
        opacityBar.setOnSeekBarChangeListener(listener {
            if (!suppressSlider) {
                val opacity = it.coerceIn(1, 100) / 100f
                controlViews[selectedKey]?.alpha = opacity
                prefs.edit().putFloat("${selectedKey}_opacity", opacity).apply()
                sliderValueLabels["OPACITY"]?.text = "OPACITY  ·  ${it.coerceIn(1, 100)}%"
            }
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
            val view: View = if (key == "LEFT_STICK") {
                FrameLayout(this).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(0x554b6176)
                        setStroke(dp(2), 0x99d9efff.toInt())
                    }
                    val knob = View(this@LayoutEditorActivity).apply {
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(0xbbd9efff.toInt())
                            setStroke(dp(1), 0xfff4fbff.toInt())
                        }
                    }
                    addView(knob, FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER))
                    isClickable = true
                    contentDescription = "Analog left joystick"
                }
            } else {
                TextView(this).apply {
                    text = when (key) {
                        "UP" -> "▲"; "DOWN" -> "▼"; "LEFT" -> "◀"; "RIGHT" -> "▶"
                        "SELECT" -> "▤"; "START" -> "☰"
                        else -> label
                    }
                    textSize = when (key) {
                        "AIM" -> 10f
                        "UP", "DOWN", "LEFT", "RIGHT" -> 27f
                        "SELECT", "START" -> 17f
                        else -> 11f
                    }
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setTextColor(previewTint(key))
                    background = previewBackground(key)
                    isClickable = true
                    contentDescription = "Drag ${labels[key]} to reposition"
                }
            }
            view.alpha = prefs.getFloat("${key}_opacity", .30f).coerceIn(.01f, 1f)
            val rawW = max(dp(24), (p.w * previewWidth).roundToInt())
            val rawH = max(dp(22), (p.h * previewHeight).roundToInt())
            val stickSize = min(rawW, rawH)
            val w = if (key == "LEFT_STICK") stickSize else rawW
            val h = if (key == "LEFT_STICK") stickSize else rawH
            val lp = FrameLayout.LayoutParams(w, h).apply {
                leftMargin = (p.x * previewWidth).roundToInt().coerceIn(0, max(0, previewWidth - w))
                topMargin = (p.y * previewHeight).roundToInt().coerceIn(0, max(0, previewHeight - h))
                gravity = Gravity.TOP or Gravity.LEFT
            }
            view.setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        select(key, revealAimSettings = key == "AIM")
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
                        true
                    }
                    MotionEvent.ACTION_UP -> { saveLayout(); true }
                    MotionEvent.ACTION_CANCEL -> { saveLayout(); true }
                    else -> true
                }
            }
            controlViews[key] = view
            preview.addView(view, lp)
        }
        select(selectedKey)
    }

    private fun select(key: String, revealAimSettings: Boolean = false) {
        selectedKey = key
        if (key == "AIM" && revealAimSettings) {
            advancedAimPanel.visibility = View.VISIBLE
        }
        controlViews.forEach { (id, view) ->
            if (id == "LEFT_STICK") {
                (view.background as? GradientDrawable)?.setStroke(dp(2),
                    if (id == key) 0xff8bd5ff.toInt() else 0x99d9efff.toInt())
            } else if (view is TextView) {
                view.background = previewBackground(id).apply {
                    setStroke(dp(1), if (id == key) 0xff8bd5ff.toInt() else 0x33ffffff)
                    if (id == key) setColor(0x99518fb0.toInt())
                }
            }
        }
        // Selected control is shown in the compact dropdown.
        aimPositionGroup.visibility = if (key == "AIM") View.VISIBLE else View.GONE
        val p = placement(key)
        val d = defaults.getValue(key)
        suppressSlider = true
        widthBar.progress = if (key == "LEFT_STICK") {
            ((p.w * previewWidth / min(previewWidth, previewHeight).coerceAtLeast(1) / .60f) * 100f)
                .roundToInt().coerceIn(1, 100)
        } else (((p.w / d.w).coerceIn(.4f, 3.4f) - .4f) / 3f * 100).roundToInt()
        heightBar.progress = if (key == "LEFT_STICK") widthBar.progress
            else (((p.h / d.h).coerceIn(.4f, 3.4f) - .4f) / 3f * 100).roundToInt()
        sliderValueLabels["WIDTH"]?.text = if (key == "LEFT_STICK")
            "JOYSTICK SIZE  ·  ${widthBar.progress}%" else "WIDTH  ·  ${widthBar.progress}%"
        heightBar.visibility = if (key == "LEFT_STICK") View.GONE else View.VISIBLE
        aimXBar.progress = ((p.x + p.w / 2f) * 100).roundToInt().coerceIn(0, 100)
        aimYBar.progress = ((p.y + p.h / 2f) * 100).roundToInt().coerceIn(0, 100)
        sliderValueLabels["AIM ZONE X POSITION"]?.text = "AIM ZONE X POSITION  ·  ${aimXBar.progress}%"
        sliderValueLabels["AIM ZONE Y POSITION"]?.text = "AIM ZONE Y POSITION  ·  ${aimYBar.progress}%"
        roundnessBar.progress = prefs.getInt("${key}_roundness", 50).coerceIn(0, 100)
        opacityBar.progress = (prefs.getFloat("${key}_opacity", .30f) * 100).roundToInt().coerceIn(1, 100)
        sliderValueLabels["WIDTH"]?.text = if (key == "LEFT_STICK")
            "JOYSTICK SIZE  ·  ${widthBar.progress}%" else "WIDTH  ·  ${widthBar.progress}%"
        sliderValueLabels["HEIGHT"]?.text = "HEIGHT  ·  ${heightBar.progress}%"
        sliderValueLabels["BUTTON ROUNDNESS"]?.text = "BUTTON ROUNDNESS  ·  ${roundnessBar.progress}%"
        sliderValueLabels["OPACITY"]?.text = "OPACITY  ·  ${opacityBar.progress}%"
        suppressSlider = false
    }

    private fun applySelectedGeometry(width: Int? = null, height: Int? = null) {
        if (suppressSlider) return
        recordUndo()
        val d = defaults.getValue(selectedKey)
        val view = controlViews[selectedKey] ?: return
        val params = view.layoutParams as FrameLayout.LayoutParams
        if (selectedKey == "LEFT_STICK") {
            width?.let {
                val fraction = it.coerceIn(1, 100) / 100f
                val diameter = max(dp(24), (min(previewWidth, previewHeight) * .60f * fraction).roundToInt())
                params.width = diameter
                params.height = diameter
                sliderValueLabels["WIDTH"]?.text = "JOYSTICK SIZE  ·  ${it.coerceIn(1, 100)}%"
            }
        } else {
            width?.let { params.width = max(dp(24), (d.w * previewWidth * (.4f + it / 100f * 3f)).roundToInt()) }
            height?.let { params.height = max(dp(22), (d.h * previewHeight * (.4f + it / 100f * 3f)).roundToInt()) }
        }
        params.leftMargin = params.leftMargin.coerceIn(0, max(0, previewWidth - params.width))
        params.topMargin = params.topMargin.coerceIn(0, max(0, previewHeight - params.height))
        view.layoutParams = params
        saveLayout()
    }

    private fun applySelectedRoundness(progress: Int) {
        if (suppressSlider) return
        prefs.edit().putInt("${selectedKey}_roundness", progress.coerceIn(0, 100)).apply()
        sliderValueLabels["BUTTON ROUNDNESS"]?.text = "BUTTON ROUNDNESS  ·  ${progress.coerceIn(0, 100)}%"
        controlViews[selectedKey]?.let { applyPreviewRoundness(selectedKey, it) }
    }

    private fun previewTint(key: String): Int = android.graphics.Color.WHITE

    private fun previewBackground(key: String): GradientDrawable {
        val radius = prefs.getInt("${key}_roundness", 50).coerceIn(0, 100) / 100f
        val fill = when (key) {
            "A", "B", "X", "Y" -> 0x66505b68
            "LB", "RB", "LT", "RT" -> 0x554b6274
            else -> 0x66505f70
        }
        return GradientDrawable().apply {
            setColor(fill)
            setStroke(dp(1), 0x55ffffff)
            cornerRadius = dp(30).toFloat() * radius
        }
    }

    private fun applyPreviewRoundness(key: String, view: View) {
        if (key == "LEFT_STICK") return
        if (view is TextView) view.background = previewBackground(key)
    }

    private fun resetPreview() {
        recordUndo()
        defaults.keys.forEach { key ->
            prefs.edit().remove("${key}_x").remove("${key}_y")
                .remove("${key}_w").remove("${key}_h")
                .putFloat("${key}_opacity", .30f)
                .putInt("${key}_roundness", if (key == "LEFT_STICK") 100 else 50).apply()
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
            edit.putFloat("${key}_opacity", view.alpha.coerceIn(.01f, 1f))
            edit.putInt("${key}_roundness", prefs.getInt("${key}_roundness", if (key == "LEFT_STICK") 100 else 50))
        }
        check(edit.commit()) { "Android could not save the layout" }
    }

    private fun finishAndRestore(saved: Boolean) {
        if (controlViews.isNotEmpty()) saveLayout()
        val resume = intent.getBooleanExtra(EXTRA_RESUME_OVERLAY, false)
        if (resume) startService(Intent(this, GyropadOverlayService::class.java).setAction(GyropadOverlayService.ACTION_RELOAD_LAYOUT))
        setResult(if (saved) RESULT_OK else RESULT_CANCELED)
        finish()
    }

    override fun onPause() {
        if (controlViews.isNotEmpty()) runCatching { saveLayout() }
        super.onPause()
    }

    override fun onDestroy() {
        if (controlViews.isNotEmpty()) runCatching { saveLayout() }
        super.onDestroy()
    }

    override fun onBackPressed() {
        finishAndRestore(false)
    }
}
