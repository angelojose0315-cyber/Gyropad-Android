package com.gyropad.android

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import org.json.JSONArray
import org.json.JSONObject
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import com.iadb.Iadb

class MainActivity : Activity() {
    private val layoutPrefs by lazy { getSharedPreferences("gamepad_layout", MODE_PRIVATE) }
    private val EXPORT_LAYOUT_REQUEST = 5101
    private val IMPORT_LAYOUT_REQUEST = 5102
    private lateinit var statusText: TextView
    private val statusHandler = Handler(Looper.getMainLooper())
    private val statusRefresh = object : Runnable {
        override fun run() {
            if (!isFinishing) {
                refreshStatus()
                statusHandler.postDelayed(this, 1500L)
            }
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun surface(radius: Int, color: Int, stroke: Int = 0x22ffffff): GradientDrawable =
        GradientDrawable().apply {
            cornerRadius = dp(radius).toFloat()
            setColor(color)
            setStroke(dp(1), stroke)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = 0xff0b1018.toInt()
        window.navigationBarColor = 0xff0b1018.toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(26), dp(22), dp(22))
            setBackgroundColor(0xff0b1018.toInt())
        }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(22))
        }
        val mark = TextView(this).apply {
            text = "G"
            textSize = 25f
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xffe8f4ff.toInt())
            background = surface(16, 0xff1b2b3c.toInt(), 0x667edbff)
        }
        brand.addView(mark, LinearLayout.LayoutParams(dp(52), dp(52)))
        val brandText = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, 0, 0)
        }
        brandText.addView(TextView(this).apply {
            text = "TOUCHPAD"
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xfff4f7fb.toInt())
            letterSpacing = .12f
        })
        brandText.addView(TextView(this).apply {
            text = "VIRTUAL CONTROLLER  /  GEFORCE NOW"
            textSize = 10f
            setTextColor(0xff8c9aaa.toInt())
            letterSpacing = .08f
        })
        brand.addView(brandText)
        content.addView(brand)
        content.addView(sectionLabel("CONNECTION"))
        val statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = surface(18, 0xff141d28.toInt())
        }
        statusText = TextView(this).apply {
            text = "Checking iAdb…"
            textSize = 13f
            setTextColor(0xffb9c7d6.toInt())
        }
        statusCard.addView(statusText)
        content.addView(statusCard, matchWrap())
        content.addView(actionButton("OPEN iAdb", "Launch the wireless debugging helper") {
            val launch = packageManager.getLaunchIntentForPackage("com.iadb.helper")
            if (launch != null) startActivity(launch)
            else statusText.text = "iAdb is not installed. Install it and start its service."
        })
        content.addView(actionButton("CONNECT CONTROLLER", "Reconnect the virtual Xbox controller") {
            statusText.text = "Connecting to iAdb…"
            GamepadBridge.connect(this)
            refreshStatus()
        })
        content.addView(actionButton("RUN CONNECTION DIAGNOSTICS", "Check overlay permission, Android version, iAdb and controller state") {
            val overlay = if (Settings.canDrawOverlays(this)) "Granted" else "Not granted"
            val iadb = try { if (Iadb.pingBinder()) "Running" else "Not running" } catch (t: Throwable) { "Unavailable" }
            val report = "Touchpad diagnostics\nAndroid ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})\nOverlay permission: $overlay\niAdb service: $iadb\nVirtual controller: ${GamepadBridge.status}"
            AlertDialog.Builder(this).setTitle("Connection diagnostics").setMessage(report)
                .setPositiveButton("COPY REPORT") { _, _ ->
                    val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Touchpad diagnostics", report))
                    statusText.text = "Diagnostic report copied."
                }.setNegativeButton("CLOSE", null).show()
        })
        content.addView(actionButton("PRIVACY & PERMISSIONS", "What Touchpad accesses and why") {
            AlertDialog.Builder(this).setTitle("Privacy & permissions")
                .setMessage("Touch input is processed locally to control the virtual gamepad. Overlay permission displays the controls over other apps. iAdb creates the virtual controller through its shell service. Settings and profiles are stored locally on this device. No gameplay recordings are required.")
                .setPositiveButton("OK", null).show()
        })
        content.addView(sectionLabel("ON-SCREEN CONTROLS"))
        content.addView(actionButton("ALLOW OVERLAY PERMISSION", "Required to show controls over GeForce NOW") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        })
        content.addView(actionButton("EDIT CONTROLLER LAYOUT", "Open the new full-screen layout studio", true) {
            val wasRunning = stopService(Intent(this, GyropadOverlayService::class.java))
            GamepadBridge.publishNeutral()
            startActivity(Intent(this, LayoutEditorActivity::class.java)
                .putExtra(LayoutEditorActivity.EXTRA_RESUME_OVERLAY, wasRunning))
        })
        content.addView(actionButton("START TOUCH CONTROLS", "Show your saved controller layout", true) {
            if (Settings.canDrawOverlays(this)) startService(Intent(this, GyropadOverlayService::class.java))
            else statusText.text = "Allow display-over-other-apps permission first."
        })
        content.addView(actionButton("STOP CONTROLS", "Hide the overlay and release all inputs") {
            stopService(Intent(this, GyropadOverlayService::class.java))
            GamepadBridge.publishNeutral()
        })
        content.addView(sectionLabel("GAME PROFILES"))
        content.addView(actionButton("SAVE CURRENT AS PROFILE", "Save layout and aiming calibration") { saveProfileDialog() })
        content.addView(actionButton("LOAD PROFILE", "Apply a saved game configuration") { loadProfileDialog() })
        content.addView(actionButton("ENABLE AUTO PROFILE SWITCHING", "Open Android Accessibility settings to enable app-aware profiles") {
            startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        content.addView(actionButton("SAVE GEFORCE NOW PROFILE", "Save the current configuration as your GFN profile") {
            try { saveProfile("GeForce NOW"); statusText.text = "GeForce NOW profile saved." }
            catch (t: Throwable) { statusText.text = t.message ?: "Profile save failed." }
        })
        content.addView(sectionLabel("PROFILES & BACKUP"))
        content.addView(actionButton("EXPORT SETTINGS", "Back up layouts, profiles and aiming calibration") {
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/json"
                putExtra(Intent.EXTRA_TITLE, "Touchpad-settings.json")
            }
            startActivityForResult(intent, EXPORT_LAYOUT_REQUEST)
        })
        content.addView(actionButton("IMPORT SETTINGS", "Restore a previously exported Touchpad configuration") {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/json"
            }
            startActivityForResult(intent, IMPORT_LAYOUT_REQUEST)
        })
        val note = TextView(this).apply {
            text = "TIP  ·  Open EDIT CONTROLLER LAYOUT to arrange your controls in the full-screen Layout Studio. The floating gamepad icon now only shows or hides controls and can be dragged."
            textSize = 11f
            setTextColor(0xff8190a1.toInt())
            setPadding(dp(4), dp(20), dp(4), dp(8))
        }
        content.addView(note)
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        if (!layoutPrefs.getBoolean("onboarding_seen", false)) {
            AlertDialog.Builder(this).setTitle("Welcome to Touchpad")
                .setMessage("1. Start iAdb and connect the virtual controller.\n2. Grant display-over-other-apps permission.\n3. Open Layout Studio to position and tune controls.\n4. Start Touch Controls, then open GeForce NOW.\n\nYour layout and profiles are saved locally.")
                .setPositiveButton("GET STARTED") { _, _ -> layoutPrefs.edit().putBoolean("onboarding_seen", true).apply() }
                .setCancelable(false).show()
        }
    }

    private fun matchWrap() = LinearLayout.LayoutParams(-1, -2)

    private fun sectionLabel(label: String) = TextView(this).apply {
        text = label
        textSize = 10f
        typeface = Typeface.DEFAULT_BOLD
        letterSpacing = .14f
        setTextColor(0xff7c9ab5.toInt())
        setPadding(dp(2), dp(22), 0, dp(9))
    }

    private fun actionButton(title: String, subtitle: String, primary: Boolean = false, action: () -> Unit) =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15), dp(13), dp(15), dp(13))
            background = surface(15,
                if (primary) 0xff17364a.toInt() else 0xff141d28.toInt(),
                if (primary) 0x667edbff else 0x22ffffff)
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
            addView(TextView(this@MainActivity).apply {
                text = title
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(if (primary) 0xffdff5ff.toInt() else 0xffe6edf5.toInt())
                letterSpacing = .04f
            })
            addView(TextView(this@MainActivity).apply {
                text = subtitle
                textSize = 10f
                setTextColor(0xff8999aa.toInt())
                setPadding(0, dp(3), 0, 0)
            })
        }.also { it.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) } }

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

    @Deprecated("Uses the document picker for Android compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            when (requestCode) {
                EXPORT_LAYOUT_REQUEST -> {
                    val snapshot = JSONObject()
                    layoutPrefs.all.forEach { (key, value) ->
                        when (value) {
                            is Set<*> -> snapshot.put(key, JSONArray(value.map { it.toString() }))
                            else -> snapshot.put(key, value)
                        }
                    }
                    contentResolver.openOutputStream(uri)?.use { it.write(snapshot.toString(2).toByteArray(Charsets.UTF_8)) }
                        ?: throw IllegalStateException("Unable to open the selected backup file")
                    statusText.text = "Touchpad settings exported successfully."
                }
                IMPORT_LAYOUT_REQUEST -> {
                    val json = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        ?: throw IllegalStateException("Unable to read the selected backup file")
                    val snapshot = JSONObject(json)
                    val edit = layoutPrefs.edit()
                    val keys = snapshot.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val value = snapshot.get(key)
                        when (value) {
                            is Boolean -> edit.putBoolean(key, value)
                            is Int -> edit.putInt(key, value)
                            is Long -> edit.putLong(key, value)
                            is Number -> edit.putFloat(key, value.toFloat())
                            is String -> edit.putString(key, value)
                            is JSONArray -> {
                                val values = mutableSetOf<String>()
                                for (index in 0 until value.length()) values.add(value.getString(index))
                                edit.putStringSet(key, values)
                            }
                            JSONObject.NULL -> edit.remove(key)
                        }
                    }
                    if (!edit.commit()) throw IllegalStateException("Android could not save the imported settings")
                    statusText.text = "Settings imported. Restart Touchpad controls to apply the restored layout."
                }
            }
        } catch (t: Throwable) {
            statusText.text = "Settings backup error: ${t.message ?: t.javaClass.simpleName}"
        }
    }

    private fun profileStore(): JSONObject = try { JSONObject(layoutPrefs.getString("profile_store", "{}") ?: "{}") } catch (_: Throwable) { JSONObject() }

    private fun saveProfile(name: String) {
        val safeName = name.trim().take(40)
        require(safeName.isNotBlank()) { "Enter a profile name." }
        val snapshot = JSONObject()
        layoutPrefs.all.forEach { (key, value) -> if (key != "profile_store") snapshot.put(key, value) }
        val store = profileStore().put(safeName, snapshot)
        check(layoutPrefs.edit().putString("profile_store", store.toString()).commit()) { "Could not save profile." }
    }

    private fun saveProfileDialog() {
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0) }
        val name = EditText(this).apply { hint = "Profile name" }
        val packageName = EditText(this).apply { hint = "Optional game app package name" }
        panel.addView(name)
        panel.addView(packageName)
        AlertDialog.Builder(this).setTitle("Save game profile").setView(panel)
            .setMessage("Add the exact Android package name to enable automatic switching when that app opens.")
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("SAVE") { _, _ ->
                try {
                    val profileName = name.text.toString().trim()
                    saveProfile(profileName)
                    val packageId = packageName.text.toString().trim()
                    if (packageId.isNotBlank()) {
                        val map = JSONObject(layoutPrefs.getString("profile_package_map", "{}") ?: "{}")
                        map.put(packageId, profileName)
                        layoutPrefs.edit().putString("profile_package_map", map.toString()).apply()
                    }
                    statusText.text = "Profile saved."
                } catch (t: Throwable) { statusText.text = t.message ?: "Profile save failed." }
            }.show()
    }

    private fun loadProfileDialog() {
        val store = profileStore()
        val names = mutableListOf<String>()
        val keys = store.keys()
        while (keys.hasNext()) names.add(keys.next())
        if (names.isEmpty()) { statusText.text = "No saved profiles yet."; return }
        AlertDialog.Builder(this).setTitle("Load game profile").setItems(names.toTypedArray()) { _, which ->
            try {
                val snapshot = store.getJSONObject(names[which])
                val edit = layoutPrefs.edit()
                val keysInProfile = snapshot.keys()
                while (keysInProfile.hasNext()) {
                    val key = keysInProfile.next()
                    when (val value = snapshot.get(key)) {
                        is Boolean -> edit.putBoolean(key, value)
                        is Int -> edit.putInt(key, value)
                        is Long -> edit.putLong(key, value)
                        is Number -> edit.putFloat(key, value.toFloat())
                        is String -> edit.putString(key, value)
                        JSONObject.NULL -> edit.remove(key)
                    }
                }
                check(edit.commit()) { "Could not apply profile." }
                statusText.text = "Profile applied. Restart touch controls to use its layout."
            } catch (t: Throwable) { statusText.text = "Profile error: ${t.message}" }
        }.show()
    }
    private fun refreshStatus() {
        val server = try { if (Iadb.pingBinder()) "running" else "not running" }
            catch (_: Throwable) { "unavailable" }
        statusText.text = "iAdb service: $server\nVirtual controller: ${GamepadBridge.status}"
    }
}
