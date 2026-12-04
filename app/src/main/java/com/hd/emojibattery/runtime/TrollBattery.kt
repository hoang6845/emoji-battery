package com.hd.emojibattery.runtime

import android.content.Context
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.PixelFormat
import android.os.Build
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import com.hd.emojibattery.R
import androidx.annotation.Keep
import com.google.gson.annotations.SerializedName

/** The editor owns a draft; only Apply writes it to the active configuration. */
@Keep
data class TrollBatteryConfig(
    @SerializedName("artwork")
    val artwork: String = "",
    @SerializedName("batteryArtwork")
    val batteryArtwork: String = "",
    @SerializedName("size")
    val size: Int = 30,
    @SerializedName("textSize")
    val textSize: Int = 15,
    @SerializedName("number")
    val number: Int = 999,
    @SerializedName("emoji")
    val emoji: Boolean = true,
    @SerializedName("showNumber")
    val showNumber: Boolean = true,
    @SerializedName("random")
    val random: Boolean = false,
    @SerializedName("real")
    val real: Boolean = false
) : java.io.Serializable {
    fun save(prefs: SharedPreferences) {
        syncStatusArtwork(prefs)
        prefs.edit().putString("applied_troll", artwork)
            .putString("applied_troll_battery", batteryArtwork)
            .putInt("custom_size_${R.id.troll_size}", size).putInt("troll_text_size", textSize)
            .putInt("fake_percentage", number).putBoolean("troll_emoji_enabled", emoji)
            .putBoolean("troll_show_percentage", showNumber).putBoolean("troll_random", random)
            .putBoolean("troll_edit_real", real).putBoolean("battery_troll_enabled", true).apply()
    }

    /** Both editors modify the same applied battery layers. */
    fun syncStatusArtwork(prefs: SharedPreferences) {
        prefs.edit().putString("applied_battery", batteryArtwork.ifBlank { artwork })
            .putString("applied_battery_component", batteryArtwork.ifBlank { artwork })
            .putString("applied_emotion", artwork)
            .putBoolean("status_battery_composite", batteryArtwork.isNotBlank())
            .putBoolean("status_part_battery", emoji).putBoolean("status_part_emotion", emoji)
            .putBoolean("status_show_percentage", showNumber)
            .putInt("size_${R.id.status_size_battery}", size)
            .putInt("size_${R.id.status_size_emotion}", size)
            .putInt("icon_size", textSize).putBoolean("troll_shared_status", true)
            .putBoolean("status_overlay_enabled", true).apply()
    }

    companion object {
        fun read(prefs: SharedPreferences) = TrollBatteryConfig(
            artwork = prefs.getString("applied_troll", "").orEmpty(),
            batteryArtwork = prefs.getString("applied_troll_battery", "").orEmpty(),
            size = prefs.getInt("custom_size_${R.id.troll_size}", 30).coerceIn(15, 120),
            textSize = prefs.getInt("troll_text_size", 15).coerceIn(8, 32),
            number = prefs.getInt("fake_percentage", 999),
            emoji = prefs.getBoolean("troll_emoji_enabled", true),
            showNumber = prefs.getBoolean("troll_show_percentage", true),
            random = prefs.getBoolean("troll_random", false),
            real = prefs.getBoolean("troll_edit_real", false)
        )
    }
}

/** Owned by the connected AccessibilityService, so this window is above system status icons. */
class TrollBatteryOverlay(private val context: Context) {
    private val windows = context.getSystemService(WindowManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var view: StatusRenderer? = null
    private var config: TrollBatteryConfig? = null
    private var charging = false
    private var batteryReceiverRegistered = false
    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val nextCharging = isCharging(intent)
            if (charging == nextCharging) return
            charging = nextCharging
            if (config == null) return
            view?.let { windows.updateViewLayout(it, position()) }
        }
    }
    private fun isCharging(intent: Intent?): Boolean {
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        return status == BatteryManager.BATTERY_STATUS_CHARGING ||
            (status == BatteryManager.BATTERY_STATUS_FULL &&
                (intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0)
    }
    private val ticker = object : Runnable {
        override fun run() {
            config?.let { view?.update() }
            handler.postDelayed(this, 3000)
        }
    }
    fun show(next: TrollBatteryConfig?) {
        if (next == null) { close(); return }
        config = next
        if (!batteryReceiverRegistered) {
            val battery = context.registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            batteryReceiverRegistered = true
            charging = isCharging(battery)
        }
        val content = view ?: StatusRenderer(context, prefs = statusPreferences(), useLiveNetwork = true)
        content.setTrollBattery(next)
        val params = position()
        if (view == null) {
            RestrictedApps.watch(content)
            windows.addView(content, params)
            view = content
            handler.postDelayed(ticker, 3000)
        } else windows.updateViewLayout(content, params)
    }
    // Preview and Apply must read the same saved background and animation.
    private fun statusPreferences(): SharedPreferences = AppliedContent.prefs(context)

    private fun position(): WindowManager.LayoutParams {
        val density = context.resources.displayMetrics.density
        fun systemDimen(name: String, fallback: Int): Int {
            val id = context.resources.getIdentifier(name, "dimen", "android")
            return if (id != 0) context.resources.getDimensionPixelSize(id) else (fallback * density).toInt()
        }
        val insets = if (Build.VERSION.SDK_INT >= 30) windows.currentWindowMetrics.windowInsets else null
        val barHeight = insets?.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars())?.top
            ?.takeIf { it > 0 } ?: systemDimen("status_bar_height", 24)
        val size = (AppliedContent.prefs(context).getInt("status_height", 45).coerceIn(24, 100) * density).toInt().coerceAtLeast(barHeight)
        return WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, size, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = 0
            y = 0
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            if (Build.VERSION.SDK_INT >= 30) setFitInsetsTypes(0)
            setTitle("Battery Troll")
        }
    }
    fun close() {
        handler.removeCallbacksAndMessages(null)
        if (batteryReceiverRegistered) {
            context.unregisterReceiver(batteryReceiver)
            batteryReceiverRegistered = false
        }
        view?.let { windows.removeView(it) }
        view = null
        config = null
    }
}
