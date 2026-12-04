package com.hd.emojibattery

import android.widget.*
import com.hd.emojibattery.runtime.*
import org.json.JSONArray

/** Independent small windows: transparent full-screen surfaces never intercept other apps. */
class DecorationService : OverlayService() {
    companion object {
        private val mutableRunning = androidx.lifecycle.MutableLiveData(false)
        val running: androidx.lifecycle.LiveData<Boolean> get() = mutableRunning
        private var active: DecorationService? = null
        private var previewOwner: Any? = null
        private var preview: android.os.Bundle? = null

        /** Same-type overlay windows stack by insertion order. Keep notch above status/troll. */
        fun bringNotchToFront() {
            active?.raiseNotch()
        }

        fun previewNotch(owner: Any, activity: MainActivity, config: android.os.Bundle) {
            if (BuildConfig.UI_TEST_MODE || GestureAccessibilityService.active == null ||
                !activity.hasAcceptedAccessibilityUsage()) return
            previewOwner = owner
            preview = android.os.Bundle(config)
            val service = active
            if (service != null) service.refreshPreview()
            else if (!FeatureApply.decorations(activity)) clearNotchPreview(owner)
        }

        fun clearNotchPreview(owner: Any) {
            if (previewOwner !== owner) return
            previewOwner = null
            preview = null
            active?.refreshPreview()
        }
    }
    override fun onCreate() {
        super.onCreate()
        active = this
    }
    private fun refreshPreview() {
        if (GestureAccessibilityService.active == null) return
        renderNotch()
    }
    override val usesAccessibilityHost = true
    private var notchView: ImageView? = null
    private val raiseNotchWindow = Runnable {
        val image = notchView ?: return@Runnable
        if (!image.isAttachedToWindow || GestureAccessibilityService.active == null) return@Runnable
        val params = image.layoutParams as android.view.WindowManager.LayoutParams
        runCatching {
            windows.removeViewImmediate(image)
            // Detaching unregisters the window from restricted-app visibility tracking.
            RestrictedApps.watch(image, requiresAccessibility = true)
            windows.addView(image, params)
        }.onFailure { stopSelf() }
    }

    private fun raiseNotch() {
        // addView attaches asynchronously. Wait until the new notch and status windows
        // have attached before restoring their order, including during preview rendering.
        handler.removeCallbacks(raiseNotchWindow)
        handler.post(raiseNotchWindow)
    }

    override fun clearWindows() {
        notchView = null
        super.clearWindows()
    }
    override fun onStopRequested() {
        previewOwner = null
        preview = null
        prefs.edit().putBoolean("notch_enabled", false).putBoolean("stickers_enabled", false).apply()
    }
    override fun onDestroy() {
        if (active === this) active = null
        mutableRunning.value = false
        super.onDestroy()
    }
    private fun renderNotch(): Boolean {
        val draft = preview
        fun size(id: Int, default: Int): Int {
            val key = "custom_size_$id"
            return if (draft?.containsKey(key) == true) draft.getInt(key) else prefs.getInt(key, default)
        }
        val style = draft?.getInt("notch_style") ?: prefs.getInt("notch_style", 0)
        val notchActive = prefs.getBoolean("notch_enabled", false) && (draft == null || style != 0)
        if (notchActive) {
            val image = notchView ?: ImageView(this)
            val height = dp(size(R.id.notch_height, 16).coerceAtLeast(1))
            val width = if (style == 3) height else dp(size(R.id.notch_width, 120).coerceAtLeast(1))
            image.scaleType = ImageView.ScaleType.FIT_XY
            val x = (resources.displayMetrics.widthPixels - width) / 2 + dp(size(R.id.notch_horizontal, 0))
            val y = dp(size(R.id.notch_vertical, 0))
            val params = if (notchView == null) {
                add(image, width, height, x, y, false, unrestricted = true)
            } else {
                (image.layoutParams as android.view.WindowManager.LayoutParams).apply {
                    this.width = width
                    this.height = height
                    this.x = x
                    this.y = y
                }
            }
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                params.setFitInsetsTypes(0)
            }
            move(image, params)
            notchView = image
            if (style in 1..3) {
                image.setImageDrawable(android.graphics.drawable.GradientDrawable().apply {
                    setColor(android.graphics.Color.BLACK)
                    when (style) {
                        1 -> cornerRadius = height / 2f
                        2 -> {
                            val radius = height / 2f
                            cornerRadii = floatArrayOf(0f, 0f, 0f, 0f, radius, radius, radius, radius)
                        }
                        3 -> shape = android.graphics.drawable.GradientDrawable.OVAL
                    }
                })
            } else {
                // Preserve older saves until the user chooses one of the fixed style cards.
                MediaAssets.load(image, AppliedContent.url(AppliedContent.selected(this, "notch")))
            }
        } else {
            notchView?.let { remove(it) }
            notchView = null
        }
        return notchActive
    }

    override fun render() {
        val notchActive = renderNotch()
        if (prefs.getBoolean("stickers_enabled", false) && prefs.getBoolean("stickers_applied", false)) {
            val items = runCatching { JSONArray(prefs.getString("applied_stickers", "[]")) }.getOrDefault(JSONArray())
            repeat(items.length()) { index ->
                val item = items.optJSONObject(index) ?: return@repeat
                if (StickerEditPreview.active && StickerState.instanceId(item) == StickerEditPreview.editingId) return@repeat
                val image = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER; rotation = item.optInt("overlay_rotation", 0).toFloat() }
                image.scaleX = item.optDouble("overlay_flip", 1.0).toFloat()
                val size = StickerState.sizePixels(this, item)
                val x = item.optDouble("overlay_x", 0.0).toInt()
                val y = StickerState.screenY(this, item).toInt()
                add(image, size, size, x, y, touch = false, unrestricted = true)
                MediaAssets.load(image, AppliedContent.url(item))
            }
        }
        val enabled = notchActive || prefs.getBoolean("stickers_enabled", false)
        mutableRunning.value = enabled
        if (!enabled && preview == null) stopSelf()
    }
}
