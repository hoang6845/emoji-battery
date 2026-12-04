package com.hd.emojibattery

import com.hd.emojibattery.runtime.OverlayService

/** Keeps the applied Battery Troll alive independently of notch/sticker previews. */
class AppliedTrollService : OverlayService() {
    override val usesAccessibilityHost = true

    override fun onStopRequested() {
        prefs.edit().putBoolean("battery_troll_enabled", false)
            .putBoolean("status_overlay_enabled", false).putBoolean("gesture_enabled", false).apply()
        GestureAccessibilityService.active?.refreshTroll()
    }

    override fun render() {
        if (!prefs.getBoolean("battery_troll_enabled", false)) { stopSelf(); return }
        GestureAccessibilityService.active?.refreshTroll()
    }
}
