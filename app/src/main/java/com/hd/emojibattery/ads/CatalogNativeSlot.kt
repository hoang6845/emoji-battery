package com.hd.emojibattery.ads

import android.graphics.Rect
import android.view.View
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.findViewTreeLifecycleOwner
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAd
import com.hd.emojibattery.MainActivity
import tpt.dev.monetization.ads.AdsManager
import tpt.dev.monetization.ads.nativeAd.view.ViewNativeAd
import tpt.dev.monetization.common.premium.PremiumManager
import kotlin.math.roundToInt

/** A visible visit owns one creative; leaving the viewport releases that ownership. */
class CatalogNativeSlot(context: android.content.Context) : FrameLayout(context), DefaultLifecycleObserver {
    private val manager get() = AdsManager.getInstance()
    private val key = "emoji_native_list_data_custom"
    private var ad: NativeAd? = null
    private var callback: ((NativeAd?) -> Unit)? = null
    private var owner: LifecycleOwner? = null
    private var visibleVisit = false
    private var generation = 0
    private var startScheduled = false
    private var adView: ViewNativeAd? = null
    private var visibilityScheduled = false
    private val visibilityCheck = Runnable {
        visibilityScheduled = false
        checkVisibility()
    }
    private val startVisibleVisit = Runnable {
        startScheduled = false
        checkVisibility(startLoad = true)
    }
    private val deferStart = Runnable { if (startScheduled) post(startVisibleVisit) }
    private val rect = Rect()
    private fun scheduleVisibilityCheck() {
        if (!visibilityScheduled) {
            visibilityScheduled = true
            postOnAnimation(visibilityCheck)
        }
    }
    private val scroll = ViewTreeObserver.OnScrollChangedListener { scheduleVisibilityCheck() }
    private val layout = ViewTreeObserver.OnGlobalLayoutListener { scheduleVisibilityCheck() }
    private fun allowed() = !com.hd.emojibattery.BuildConfig.UI_TEST_MODE &&
        manager.canRequestAds && manager.isGlobalAdsEnabled() && manager.isConfiguredPlacementEnabled(key) &&
        !PremiumManager.INSTANCE.isSubscribed()

    init {
        layoutParams = androidx.recyclerview.widget.RecyclerView.LayoutParams(-1, heightPx())
    }

    private fun heightPx() = (212 * resources.displayMetrics.density).roundToInt()
    private fun skeleton() {
        val view = adView ?: run {
            val created = ViewNativeAd(context)
            created.setLayoutNativeAd(tpt.dev.monetization.R.layout.battery_native_list)
            this@CatalogNativeSlot.addView(created, LayoutParams(-1, -1))
            adView = created
            created
        }
        view.visibility = View.VISIBLE
        view.showLoading()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        owner = findViewTreeLifecycleOwner()
        owner?.lifecycle?.addObserver(this)
        viewTreeObserver.addOnScrollChangedListener(scroll)
        viewTreeObserver.addOnGlobalLayoutListener(layout)
        scheduleVisibilityCheck()
    }

    private fun checkVisibility(startLoad: Boolean = false) {
        val enabled = allowed()
        val reservedHeight = if (enabled) heightPx() else 0
        if (layoutParams.height != reservedHeight) layoutParams = layoutParams.apply { height = reservedHeight }

        val active = isAttachedToWindow && isShown && getGlobalVisibleRect(rect) && rect.height() > 0 &&
            owner?.lifecycle?.currentState?.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) == true
        if (!active || !enabled) {
            removeCallbacks(startVisibleVisit)
            startScheduled = false
            if (visibleVisit) release()
            return
        }
        if (visibleVisit) return
        val recycler = generateSequence(parent) { it.parent }
            .filterIsInstance<androidx.recyclerview.widget.RecyclerView>().firstOrNull()
        if (recycler != null && recycler.scrollState != androidx.recyclerview.widget.RecyclerView.SCROLL_STATE_IDLE) {
            removeCallbacks(startVisibleVisit)
            startScheduled = true
            postDelayed(startVisibleVisit, 80L)
            return
        }
        // Let RecyclerView draw its data before inflating the ad layout or calling the SDK.
        if (!startLoad) {
            if (!startScheduled) {
                startScheduled = true
                postOnAnimation(deferStart)
            }
            return
        }
        visibleVisit = true
        skeleton()
        val host = generateSequence(context) { (it as? android.content.ContextWrapper)?.baseContext }
            .filterIsInstance<MainActivity>().firstOrNull() ?: return
        val token = ++generation
        val result: (NativeAd?) -> Unit = result@{
            if (token != generation || !visibleVisit || !allowed()) return@result
            val creative = manager.preloadNativeManagement.getNativeAd(key, removeAfterGet = true) ?: return@result
            ad = creative
            adView?.populate(creative)
        }
        callback = result
        // Consuming transfers ownership. Do not cancel the shared placement request:
        // another visible slot may already be waiting for it.
        owner?.let { manager.preloadNativeManagement.loadForOwner(host, key, it, result) }
    }

    private fun release() {
        removeCallbacks(deferStart)
        removeCallbacks(startVisibleVisit)
        startScheduled = false
        visibleVisit = false
        generation++
        callback?.let { manager.preloadNativeManagement.cancelLoadCallback(key, it) }
        callback = null
        ad?.destroy()
        ad = null
        adView?.visibility = View.INVISIBLE
    }

    override fun onResume(owner: LifecycleOwner) { checkVisibility() }
    override fun onPause(owner: LifecycleOwner) { release() }
    override fun onDestroy(owner: LifecycleOwner) { release() }
    override fun onDetachedFromWindow() {
        removeCallbacks(visibilityCheck)
        visibilityScheduled = false
        if (viewTreeObserver.isAlive) {
            viewTreeObserver.removeOnScrollChangedListener(scroll)
            viewTreeObserver.removeOnGlobalLayoutListener(layout)
        }
        owner?.lifecycle?.removeObserver(this)
        owner = null
        // Children are already being detached by ViewGroup. Removing them here would
        // dispatch a second detach to the same child hierarchy.
        release()
        super.onDetachedFromWindow()
    }
}
