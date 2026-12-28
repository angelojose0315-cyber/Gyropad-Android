package com.gyropad.android

import android.accessibilityservice.AccessibilityService
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import org.json.JSONObject

/** Optional app-foreground profile switcher. User enables it in Android Accessibility settings. */
class ProfileAutoSwitchService : AccessibilityService() {
    private var lastPackage: String? = null
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                event.eventType != AccessibilityEvent.TYPE_WINDOWS_CHANGED)) return
        val packageName = event.packageName?.toString()?.takeIf { it.isNotBlank() } ?: return
        if (packageName == lastPackage) return
        lastPackage = packageName
        try {
            val prefs = getSharedPreferences("gamepad_layout", MODE_PRIVATE)
            val mapping = JSONObject(prefs.getString("profile_package_map", "{}") ?: "{}")
            val profileName = mapping.optString(packageName, "")
            if (profileName.isBlank()) return
            val profiles = JSONObject(prefs.getString("profile_store", "{}") ?: "{}")
            if (!profiles.has(profileName)) return
            val snapshot = profiles.getJSONObject(profileName)
            val edit = prefs.edit()
            val keys = snapshot.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                when (val value = snapshot.get(key)) {
                    is Boolean -> edit.putBoolean(key, value)
                    is Int -> edit.putInt(key, value)
                    is Long -> edit.putLong(key, value)
                    is Number -> edit.putFloat(key, value.toFloat())
                    is String -> edit.putString(key, value)
                    JSONObject.NULL -> edit.remove(key)
                }
            }
            if (!edit.commit()) Log.e("TouchpadProfiles", "Could not apply profile $profileName")
            else {
                Log.i("TouchpadProfiles", "Applied $profileName for $packageName")
                runCatching {
                    startService(android.content.Intent(this, GyropadOverlayService::class.java)
                        .setAction(GyropadOverlayService.ACTION_RELOAD_LAYOUT))
                }.onFailure { Log.w("TouchpadProfiles", "Could not refresh running overlay", it) }
            }
        } catch (t: Throwable) {
            Log.e("TouchpadProfiles", "Automatic profile switch failed", t)
        }
    }
    override fun onInterrupt() { lastPackage = null }
}
