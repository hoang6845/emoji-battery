package com.hd.emojibattery

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

/** No screen content access. Window package names control overlay restrictions; explicit gestures dispatch global actions. */
class GestureAccessibilityService : AccessibilityService() {
    companion object {
        var active: GestureAccessibilityService? = null; private set
        val connected = androidx.lifecycle.MutableLiveData(false)
        // A token, never an Activity/Fragment, keeps the preview ready if connection finishes after onResume.
        private var previewOwner: Any? = null
        private var preview: com.hd.emojibattery.runtime.TrollBatteryConfig? = null
        fun previewTroll(owner: Any, config: com.hd.emojibattery.runtime.TrollBatteryConfig) {
            previewOwner = owner
            preview = config
            active?.refreshTroll()
        }
        fun clearTrollPreview(owner: Any) {
            if (previewOwner !== owner) return
            previewOwner = null
            preview = null
            active?.refreshTroll()
        }
    }
    private val trollOverlay by lazy { com.hd.emojibattery.runtime.TrollBatteryOverlay(this) }
    private val statusOverlay by lazy { com.hd.emojibattery.runtime.StatusBarAccessibilityOverlay(this) }
    private val prefs by lazy { com.hd.emojibattery.runtime.AppliedContent.prefs(this) }
    private val preferenceListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "battery_troll_enabled" || key == "applied_troll" || key == "fake_percentage" ||
            key?.startsWith("troll_") == true || key == "custom_size_${R.id.troll_size}") refreshTroll()
    }
    override fun onServiceConnected() {
        active = this
        com.hd.emojibattery.runtime.RestrictedApps.connection(this, true)
        prefs.registerOnSharedPreferenceChangeListener(preferenceListener)
        refreshTroll()
        refreshStatus()
        restoreEnabledFeatures()
        connected.value = true
    }
    /** Restore persisted selections once Android has reconnected the accessibility host. */
    fun restoreEnabledFeatures() {
        if (!prefs.getBoolean("accessibility_usage_accepted", false)) return
        fun start(type: Class<out android.app.Service>) {
            // A background start can be restricted; MainActivity retries when resumed.
            runCatching {
                androidx.core.content.ContextCompat.startForegroundService(this, android.content.Intent(this, type))
            }
        }
        if (prefs.getBoolean("status_overlay_enabled", false)) start(AppliedStatusService::class.java)
        if (prefs.getBoolean("notch_enabled", false) ||
            (prefs.getBoolean("stickers_enabled", false) && prefs.getBoolean("stickers_applied", false))) {
            start(DecorationService::class.java)
        }
    }
    fun refreshStatus() {
        if (preview != null || prefs.getBoolean("battery_troll_enabled", false)) statusOverlay.close()
        else statusOverlay.refresh()
    }
    fun refreshTroll() {
        val config = preview ?: if (prefs.getBoolean("battery_troll_enabled", false))
            com.hd.emojibattery.runtime.TrollBatteryConfig.read(prefs) else null
        if (config != null) statusOverlay.close()
        trollOverlay.show(config)
        if (config == null) refreshStatus()
    }
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        refreshTroll()
        refreshStatus()
    }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString() ?: return
            // Our overlay windows must not masquerade as the foreground Activity.
            if (pkg == packageName && event.className?.toString() != MainActivity::class.java.name) return
            com.hd.emojibattery.runtime.RestrictedApps.foreground(this, pkg)
        }
    }
    override fun onInterrupt() = Unit
    override fun onDestroy() {
        stopService(android.content.Intent(this, DecorationService::class.java))
        stopService(android.content.Intent(this, AppliedStatusService::class.java))
        prefs.unregisterOnSharedPreferenceChangeListener(preferenceListener)
        trollOverlay.close()
        statusOverlay.close()
        com.hd.emojibattery.runtime.RestrictedApps.connection(this, false)
        active = null
        connected.value = false
        super.onDestroy()
    }
}
