package com.hd.emojibattery.ui.statusbar

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.View
import android.widget.TextView
import android.widget.LinearLayout
import android.widget.ImageView
import android.view.ViewGroup
import android.view.Gravity
import android.graphics.drawable.GradientDrawable
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.hd.emojibattery.runtime.StatusDateFormatter
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.hd.emojibattery.R
import com.hd.emojibattery.StatusBarOverlayService
import com.hd.emojibattery.ui.common.BaseFeatureFragment
import com.hd.emojibattery.ui.common.CatalogAdapter
import com.hd.emojibattery.ui.common.CatalogEntry
import com.hd.emojibattery.ui.common.CategoryAdapter
import com.hd.emojibattery.ui.common.toCatalogEntries
import com.hd.emojibattery.ui.navigation.ScreenIds

open class StatusBarFragment<VM : StatusBarViewModel> : BaseFeatureFragment<VM>() {
    private val editorSession by lazy { androidx.lifecycle.ViewModelProvider(requireActivity())[StatusEditorViewModel::class.java] }
    @Suppress("DEPRECATION")
    override fun hasUnsavedChanges(): Boolean = if (isSelectionScreen) selectionDraft.keySet().any { key ->
        val selected = selectionDraft.get(key)
        val current: Any? = when (selected) {
            is Int -> prefs.getInt(key, Int.MIN_VALUE)
            is Boolean -> prefs.getBoolean(key, !selected)
            is String -> prefs.getString(key, null)
            else -> null
        }
        selected != current
    } else editorSession.hasChanges(com.hd.emojibattery.runtime.AppliedContent.prefs(requireContext()))
    override val prefs: android.content.SharedPreferences by lazy {
        val base = requireContext().getSharedPreferences(
            if (com.hd.emojibattery.BuildConfig.UI_TEST_MODE) "emoji_battery_preview" else "emoji_battery", 0)
        if (isExploreEmoji) base else editorSession.preferences(base)
    }
    private val isExploreEmoji: Boolean
        get() = arguments?.getBoolean("explore_emoji") == true

    private fun saveExploreEmojiSelection() {
        val edit = prefs.edit()
        selectionDraft.keySet().forEach { key ->
            @Suppress("DEPRECATION")
            when (val value = selectionDraft.get(key)) {
                is Int -> edit.putInt(key, value)
                is Boolean -> edit.putBoolean(key, value)
                is String -> edit.putString(key, value)
            }
        }
        edit.apply()
        selectionDraft.clear()
    }

    private fun prepareExploreEmojiBattery(emojiId: String) {
        if (selectedStatus(requireContext(), "battery_component") != null) return
        val current = selectedStatus(requireContext(), "battery")
        val batteries = catalog().array("battery_styles")
        val emoji = com.hd.emojibattery.runtime.AppliedContent.find(requireContext(), "only_emoji_icon", emojiId)
        val fallback = (0 until (batteries?.length() ?: 0)).mapNotNull { batteries?.optJSONObject(it) }
            .firstOrNull { it.optString("mapping_emoji") == emoji?.optString("src") }
        val battery = current ?: fallback ?: return
        val path = battery.optString("mapping_battery")
        if (path.isNotBlank()) {
            selectStatus(requireContext(), "battery_component", "only_battery", "only_battery:$path")
        } else if (current != null) {
            // Theme/custom batteries can already contain the standalone battery artwork.
            setOption("applied_battery_component", current.toString())
        }
        if (current == null) setOption("applied_battery", battery.toString())
    }
    private fun selectedStatus(context: android.content.Context, slot: String): org.json.JSONObject? {
        val selectionSlot = if (slot == "emotion" && emotionSource == "emotions") "display_emotion" else slot
        return runCatching { org.json.JSONObject(prefs.getString("applied_$selectionSlot", "").orEmpty()) }.getOrNull()
    }
    private fun selectStatus(context: android.content.Context, slot: String, key: String, id: String): Boolean {
        val item = com.hd.emojibattery.runtime.AppliedContent.find(context, key, id) ?: return false
        // Keep Display Options' emotion independent of the battery's emoji icon.
        setOption("applied_${if (key == "emotions") "display_emotion" else slot}", item.toString())
        if (key == "battery_styles") {
            listOf("mapping_battery" to "only_battery", "mapping_emoji" to "only_emoji_icon").forEach { (field, source) ->
                val path = item.optString(field)
                if (path.isNotBlank()) {
                    val mapped = com.hd.emojibattery.runtime.AppliedContent.find(context, source, "$source:$path")
                    if (mapped != null) setOption("applied_${if (source == "only_battery") "battery_component" else "emotion"}", mapped.toString())
                }
            }
            setOption("status_battery_composite", false)
        }
        if (key == "only_battery" || key == "only_emoji_icon") {
            fun currentItem(target: String): org.json.JSONObject? = runCatching {
                org.json.JSONObject(
                    if (isSelectionScreen && selectionDraft.containsKey("applied_$target"))
                        selectionDraft.getString("applied_$target").orEmpty()
                    else prefs.getString("applied_$target", "").orEmpty()
                )
            }.getOrNull()
            // Entering through either component must populate its matching
            // counterpart, even when this editor has no battery selection yet.
            val counterpart = if (key == "only_battery") "emotion" else "battery_component"
            if (currentItem(counterpart) == null) {
                val field = if (key == "only_battery") "mapping_battery" else "mapping_emoji"
                val otherField = if (key == "only_battery") "mapping_emoji" else "mapping_battery"
                val otherSource = if (key == "only_battery") "only_emoji_icon" else "only_battery"
                val styles = catalog().array("battery_styles")
                val style = (0 until (styles?.length() ?: 0)).mapNotNull { styles?.optJSONObject(it) }
                    .firstOrNull { it.optString(field) == item.optString("src") }
                val path = style?.optString(otherField).orEmpty()
                if (path.isNotBlank()) {
                    com.hd.emojibattery.runtime.AppliedContent.find(context, otherSource, "$otherSource:$path")
                        ?.let { setOption("applied_$counterpart", it.toString()) }
                }
            }
            val matched = com.hd.emojibattery.data.SourceCatalog.matchingBattery(
                catalog().array("battery_styles"),
                currentItem("battery_component")?.optString("src").orEmpty(),
                currentItem("emotion")?.optString("src").orEmpty(),
                currentItem("battery")?.optString("id")
            )
            setOption("status_battery_composite", matched == null)
            if (matched != null) {
                setOption("applied_battery", matched.toString())
                setOption("status_battery_style", matched.optString("id"))
            }
            setOption("status_part_battery", true)
        }
        if (slot == "battery") {
            setOption("status_battery_style", id)
            setOption("status_part_battery", true)
        }
        return true
    }
    private val emotionSource: String
        get() = if (arguments?.getBoolean("display_emotion_picker") == true) "emotions" else "only_emoji_icon"

    private val isShowBackgroud = false
    private val isShowEmojiIcon = true
    private val tabs = listOf("Emoji", "Battery", "Emotion", "Animation", "Background")
    private var previewListener: android.content.SharedPreferences.OnSharedPreferenceChangeListener? =
        null
    private var previewHost: android.widget.FrameLayout? = null
    private var datePreviewJob: Job? = null
    private var selectionDraft = android.os.Bundle()
    private var selectedThemeTab: Int? = null
    private var selectedIconTab: Int? = null
    private var pendingBatteryId: String? = null
    private var previewRefreshPending = false
    private val displayRefreshers = mutableListOf<() -> Unit>()
    private var contentListener: android.content.SharedPreferences.OnSharedPreferenceChangeListener? =
        null
    private var refreshPreview: (() -> Unit)? = null
    private val isSelectionScreen: Boolean
        get() = screen in setOf(
            ScreenIds.STATUS_MORE_EMOJI, ScreenIds.STATUS_MORE_BATTERY_1, ScreenIds.STATUS_MORE_BATTERY_2,
            ScreenIds.STATUS_MORE_BATTERY_3, ScreenIds.STATUS_MORE_BATTERY_4, ScreenIds.DATE_SETTINGS, ScreenIds.STATUS_SCROLL_5
        )

    private var refreshThemeColors: (() -> Unit)? = null
    private val backgroundCrop = registerForActivityResult(BackgroundCropContract()) { uri ->
        if (uri != null) {
            val context = requireContext().applicationContext
            viewLifecycleOwner.lifecycleScope.launch {
                val valid = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching {
                        val file = com.hd.emojibattery.runtime.MediaAssets.file(context, uri.toString())
                            ?: error("Unable to read image")
                        com.hd.emojibattery.runtime.MediaAssets.drawable(file)
                    }.isSuccess
                }
                if (valid) {
                    val item = org.json.JSONObject().put("id", "custom_background")
                        .put("asset_url", uri.toString())
                    prefs.edit().putString("applied_background", item.toString())
                        .putString("status_custom_background", item.toString())
                        .putBoolean("status_part_background", true).apply()
                    view?.findViewById<View>(R.id.status_custom_photo)?.isVisible = true
                    toast("Photo selected. Tap Apply to use the status bar.")
                } else toast("Unable to open this image. Choose another photo.")
            }
        }
    }
    private val backgroundPicker = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching { requireContext().contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            backgroundCrop.launch(uri)
        }
    }

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        selectionDraft =
            savedInstanceState?.getBundle("status_selection_draft") ?: android.os.Bundle()
        if (savedInstanceState == null) arguments?.getString("content_id")?.let {
            val source = arguments?.getString("content_source") ?: "battery_styles"
            val slot = when (source) { "animations" -> "animation"; "emotions", "only_emoji_icon" -> "emotion"; "only_battery" -> "battery_component"; "emojis" -> "emoji"; "themes" -> "theme"; else -> "battery" }
            if (!selectStatus(requireContext(), slot, source, it) && source == "battery_styles") {
                pendingBatteryId = it
            }
            if (source == "themes") com.hd.emojibattery.runtime.AppliedContent.find(requireContext(), source, it)?.let { theme ->
                listOf("battery_src" to "battery", "emoji_src" to "emoji").forEach { (field, target) ->
                    setOption("applied_$target", org.json.JSONObject().put("asset_url", com.hd.emojibattery.runtime.AppliedContent.url(theme, field)).toString())
                }
            }
        }
        savedInstanceState?.let { state ->
            pendingBatteryId = state.getString("status_pending_battery_id")
            if (state.containsKey("status_editor_theme_tab")) selectedThemeTab = state.getInt("status_editor_theme_tab")
            if (state.containsKey("status_editor_icon_tab")) selectedIconTab = state.getInt("status_editor_icon_tab")
        }
    }

    override fun onSaveInstanceState(outState: android.os.Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBundle("status_selection_draft", selectionDraft)
        outState.putString("status_pending_battery_id", pendingBatteryId)
        selectedThemeTab?.let { outState.putInt("status_editor_theme_tab", it) }
        selectedIconTab?.let { outState.putInt("status_editor_icon_tab", it) }
    }

    private fun optionInt(key: String, default: Int) =
        if (isSelectionScreen && selectionDraft.containsKey(key)) selectionDraft.getInt(key) else prefs.getInt(
            key,
            default
        )

    private fun setOption(key: String, value: Any) {
        if (isSelectionScreen) {
            when (value) {
                is Int -> selectionDraft.putInt(key, value)
                is Boolean -> selectionDraft.putBoolean(key, value)
                is String -> selectionDraft.putString(key, value)
            }
            refreshPreview?.invoke()
        } else {
            val edit = prefs.edit()
            when (value) {
                is Int -> edit.putInt(key, value)
                is Boolean -> edit.putBoolean(key, value)
                is String -> edit.putString(key, value)
            }
            edit.apply()
        }
    }

    private fun leaveSelection() {
        if (parentFragmentManager.backStackEntryCount > 0) com.hd.emojibattery.ui.navigation.ScreenRouter.pop(requireActivity(), this)
        else (requireActivity() as com.hd.emojibattery.MainActivity).openScreen(
            ScreenIds.STATUS_BAR,
            false
        )
    }

    private fun showSelectionDiscard() {
        if (!hasUnsavedChanges()) { selectionDraft.clear(); leaveSelection(); return }
        showDiscardChanges {
            selectionDraft.clear()
            leaveSelection()
        }
    }

    override fun initView() {
        if (prefs.getInt(
                "icon_style_2",
                0
            ) !in com.hd.emojibattery.runtime.StatusRenderer.chargeStyles.indices
        ) {
            prefs.edit().putInt("icon_style_2", 0).apply()
        }
        super.initView()
        if (isSelectionScreen) {
            binding.featureFooter.isVisible = false
            binding.featureScroll.setPadding(0, 0, 0, 0)
            view<View>(R.id.status_apply).isVisible = false
            val toolbar = binding.featureToolbar
            toolbar.removeViewAt(toolbar.childCount - 1)
            toolbar.addView(layoutInflater.inflate(R.layout.layout_status_done_button, toolbar, false).apply {
                setOnClickListener {
                    val edit = prefs.edit()
                    selectionDraft.keySet().forEach { key ->
                        @Suppress("DEPRECATION")
                        when (val value = selectionDraft.get(key)) {
                            is Int -> edit.putInt(key, value)
                            is Boolean -> edit.putBoolean(key, value)
                            is String -> edit.putString(key, value)

                            else -> Unit
                        }
                    }
                    edit.apply()
                    selectionDraft.clear()
                    leaveSelection()
                }
            })
            requireActivity().onBackPressedDispatcher.addCallback(
                viewLifecycleOwner,
                object : androidx.activity.OnBackPressedCallback(true) {
                    override fun handleOnBackPressed() = showSelectionDiscard()
                })
        }
        if (!isSelectionScreen) {
            binding.featureFooterAction.setOnClickListener { applyStatusOverlay() }
        }
        configurePinnedPreview()
    }

    private fun configurePinnedPreview() {
        if (com.hd.emojibattery.ads.BatteryAdPlacements.isCollapsible(screen)) return
        if (!view<View>(R.id.status_live_card).isVisible) return
        val scroll = view<android.widget.ScrollView>(R.id.status_controls_scroll)
        val contentBottomPadding = scroll.paddingBottom
        binding.featureFooter.addOnLayoutChangeListener { footer, _, _, _, _, _, _, _, _ ->
            scroll.setPadding(0, 0, 0, contentBottomPadding + footer.height)
        }
    }

    private fun updateDatePreview(
        target: TextView,
        pattern: String,
        locale: java.util.Locale,
        suffix: String = ""
    ) {
        datePreviewJob?.cancel()
        datePreviewJob = viewLifecycleOwner.lifecycleScope.launch {
            target.text = StatusDateFormatter.format(pattern, locale) + suffix
        }
    }

    override fun onDestroyView() {
        datePreviewJob?.cancel()
        datePreviewJob = null
        previewListener?.let { prefs.unregisterOnSharedPreferenceChangeListener(it) }
        previewListener = null; previewHost = null
        previewRefreshPending = false
        contentListener?.let {
            com.hd.emojibattery.runtime.AppliedContent.prefs(requireContext())
                .unregisterOnSharedPreferenceChangeListener(it)
        }
        contentListener = null
        displayRefreshers.clear()
        refreshThemeColors = null
        refreshPreview = null
        super.onDestroyView()
    }

    private fun scrollToSelectedBattery(
        list: androidx.recyclerview.widget.RecyclerView,
        entries: List<CatalogEntry>
    ) {
        val selected =
            selectedStatus(requireContext(), "battery_component")
                ?: return
        val selectedUrl = com.hd.emojibattery.runtime.AppliedContent.url(selected)
        val raw = catalog().array("only_battery")
        val index = entries.indexOfFirst { entry ->
            entry.id == selected.optString("id").takeIf { it.isNotBlank() } ||
                    (selectedUrl.isNotBlank() && raw != null && (0 until raw.length()).any { i ->
                        val item = raw.optJSONObject(i)
                        item?.optString("id") == entry.id && com.hd.emojibattery.runtime.AppliedContent.url(
                            item
                        ) == selectedUrl
                    })
        }
        if (index >= 0) (list.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(
            index,
            0
        )
    }

    private fun bindRuntimePreview(panel: View) {
        val label = panel.findViewById<TextView>(R.id.status_preview_value)
        previewHost = panel.findViewById(R.id.status_preview_host)
        label.visibility = View.GONE
        val selectedCatalogItems = mutableMapOf<Int, String?>()
        fun render() {
            val holder = previewHost ?: return
            if (!isAdded) return
            val height = (prefs.getInt("status_height", 45) * resources.displayMetrics.density).toInt()
            if (holder.layoutParams.height != height) {
                holder.layoutParams.height = height
                holder.requestLayout()
            }
            val previewPrefs = object : android.content.SharedPreferences by prefs {
                override fun getInt(key: String?, defValue: Int): Int =
                    if (isSelectionScreen && selectionDraft.containsKey(key)) selectionDraft.getInt(
                        key
                    ) else prefs.getInt(key, defValue)

                override fun getBoolean(key: String?, defValue: Boolean): Boolean =
                    if (isSelectionScreen && selectionDraft.containsKey(key)) selectionDraft.getBoolean(
                        key
                    ) else prefs.getBoolean(key, defValue)

                override fun getString(key: String?, defValue: String?): String? =
                    if (isSelectionScreen && selectionDraft.containsKey(key)) selectionDraft.getString(
                        key
                    ) else prefs.getString(key, defValue)
            }
            listOf(
                R.id.status_background_grid to "background",
                R.id.status_background_samples to "background",
                R.id.status_emoji_samples to "emoji",
                R.id.status_battery_samples to "battery_component",
                R.id.status_emotion_samples to "emotion",
                R.id.status_animation_samples to "animation"
            ).forEach { (id, slot) ->
                val selected = previewPrefs.getString("applied_$slot", null)
                if (!selectedCatalogItems.containsKey(id) || selectedCatalogItems[id] != selected) {
                    selectedCatalogItems[id] = selected
                    (panel.findViewById<androidx.recyclerview.widget.RecyclerView>(id).adapter as? CatalogAdapter)?.refreshSelection()
                }
            }
            val renderer = holder.getChildAt(0) as? com.hd.emojibattery.runtime.StatusRenderer
            if (renderer != null) {
                if (previewPrefs.getBoolean("battery_troll_enabled", false)) renderer.setTrollBattery(
                    com.hd.emojibattery.runtime.TrollBatteryConfig.read(previewPrefs), artworkOverride = false)
                else renderer.refreshSettings()
                return
            }
            holder.addView(
                com.hd.emojibattery.runtime.StatusRenderer(
                    requireContext(),
                    prefs = previewPrefs,
                    useLiveNetwork = true
                ).apply {
                    if (previewPrefs.getBoolean("battery_troll_enabled", false)) setTrollBattery(
                        com.hd.emojibattery.runtime.TrollBatteryConfig.read(previewPrefs), artworkOverride = false)
                }, android.widget.FrameLayout.LayoutParams(-1, -1)
            )
        }
        fun scheduleRender() {
            val holder = previewHost ?: return
            if (previewRefreshPending) return
            previewRefreshPending = true
            holder.post {
                if (previewHost === holder) {
                    previewRefreshPending = false
                    render()
                    displayRefreshers.forEach { it() }
                }
            }
        }
        refreshPreview = { scheduleRender() }
        if (previewListener == null) {
            previewListener =
                android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                    // Editor navigation is not a rendered status-bar setting.
                    if (key !in setOf("icon_tab", "status_theme_tab", "status_category") &&
                        key?.startsWith("status_picker_category_") != true &&
                        key?.startsWith("favorite:") != true &&
                        key?.startsWith("fav_") != true
                    ) scheduleRender()
                }
            prefs.registerOnSharedPreferenceChangeListener(previewListener)
            val contentPrefs = com.hd.emojibattery.runtime.AppliedContent.prefs(requireContext())
            if (contentPrefs !== prefs) {
                contentListener =
                    android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
                        scheduleRender()
                    }
                contentPrefs.registerOnSharedPreferenceChangeListener(contentListener)
            }
        }
        render()
    }

    override fun bindFeature() {
        if (selectedStatus(requireContext(), "battery_component") == null) {
            selectedStatus(requireContext(), "battery")?.optString("id")?.takeIf { it.isNotBlank() }?.let {
                selectStatus(requireContext(), "battery", "battery_styles", it)
            }
        }
        pendingBatteryId?.let { id ->
            if (selectStatus(requireContext(), "battery", "battery_styles", id)) pendingBatteryId = null
        }
        val panel = view<View>(R.id.feature_status_bar)
        val category =
            panel.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.status_categories)
        val grid = panel.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.status_grid)
        val picker = screen in setOf(
            ScreenIds.STATUS_MORE_EMOJI,
            ScreenIds.STATUS_MORE_BATTERY_1,
            ScreenIds.STATUS_MORE_BATTERY_2,
            ScreenIds.STATUS_MORE_BATTERY_3,
            ScreenIds.STATUS_MORE_BATTERY_4
        )
        val date = screen == ScreenIds.DATE_SETTINGS || screen == ScreenIds.STATUS_SCROLL_5
        val iconEditor = screen in setOf(
            ScreenIds.STATUS_SCROLL_3,
            ScreenIds.STATUS_SCROLL_4,
            ScreenIds.STATUS_SCROLL_6
        )
        panel.findViewById<android.view.ViewStub>(R.id.status_date_stub)?.let { stub ->
            if (date) stub.layoutResource = R.layout.layout_status_date_editor
            stub.inflate()
        }
        panel.findViewById<View>(R.id.status_icons).isVisible = false
        panel.findViewById<View>(R.id.status_icons)
            .setOnClickListener { navigate(ScreenIds.STATUS_SCROLL_3) }

        panel.findViewById<View>(R.id.status_editor_sections).isVisible = !picker && !date
        panel.findViewById<View>(R.id.status_live_card).isVisible = !picker
        panel.findViewById<View>(R.id.status_activation_card).isVisible = !picker && !date
        panel.findViewById<View>(R.id.status_icon_panel).isVisible = !picker && !date
        val styledPicker = screen in setOf(ScreenIds.STATUS_MORE_EMOJI, ScreenIds.STATUS_MORE_BATTERY_1, ScreenIds.STATUS_MORE_BATTERY_2)
        panel.findViewById<View>(R.id.status_enable).isVisible = (picker || date) && !styledPicker
        panel.findViewById<View>(R.id.status_picker_enable).isVisible = styledPicker
        val part = when (screen) {
            ScreenIds.STATUS_MORE_BATTERY_1 -> "battery"; ScreenIds.STATUS_MORE_BATTERY_2 -> if (emotionSource == "emotions") "display_emotion" else "emotion"; ScreenIds.STATUS_MORE_BATTERY_3 -> "animation"; ScreenIds.STATUS_MORE_BATTERY_4 -> "background"; ScreenIds.DATE_SETTINGS, ScreenIds.STATUS_SCROLL_5 -> "date"; else -> "emoji"
        }
        panel.findViewById<androidx.appcompat.widget.SwitchCompat>(if (styledPicker) R.id.status_picker_enable else R.id.status_enable).apply {
            text =
                if (date) "Enable Date" else "Enable ${if (screen == ScreenIds.STATUS_MORE_BATTERY_2) { if (emotionSource == "emotions") "Emotion" else "Emoji Icon" } else if (screen == ScreenIds.STATUS_MORE_BATTERY_3) "Animation" else "Emoji Battery"}"
            setOnCheckedChangeListener(null)
            val key = "status_part_$part"
            isChecked =
                if (isSelectionScreen && selectionDraft.containsKey(key)) selectionDraft.getBoolean(
                    key
                ) else prefs.getBoolean(key, true)
            if (isExploreEmoji) {
                text = "Enable Emoji Battery"
                isChecked = (requireActivity() as com.hd.emojibattery.MainActivity).isEmojiEnabled()
            }
            setOnCheckedChangeListener { _, checked ->
                if (isExploreEmoji) setStatusEnabled(checked) else setOption(key, checked)
            }
        }
        panel.findViewById<View>(R.id.status_date).isVisible = !picker && !date
        if (date) {
            val live = panel.findViewById<android.widget.LinearLayout>(R.id.status_live_card)
            live.layoutParams.height = resources.getDimensionPixelSize(R.dimen.status_date_preview_height)
            for (index in 3 until live.childCount) live.getChildAt(index).isVisible = false
        }
        setupDateAndIcons(panel)
        panel.findViewById<View>(R.id.status_date_panel).isVisible = date
        panel.findViewById<View>(R.id.status_categories).isVisible = picker
        panel.findViewById<View>(R.id.status_picker_title).isVisible = picker
        grid.isVisible = picker
        val sections = listOf(
            Triple(R.id.status_emoji_samples, R.id.status_more_emoji, ScreenIds.STATUS_MORE_EMOJI),
            Triple(
                R.id.status_battery_samples,
                R.id.status_more_battery,
                ScreenIds.STATUS_MORE_BATTERY_1
            ),
            Triple(
                R.id.status_emotion_samples,
                R.id.status_more_emotion,
                ScreenIds.STATUS_MORE_BATTERY_2
            ),
            Triple(
                R.id.status_animation_samples,
                R.id.status_more_animation,
                ScreenIds.STATUS_MORE_BATTERY_3
            ),
            Triple(
                R.id.status_background_samples,
                R.id.status_more_background,
                ScreenIds.STATUS_MORE_BATTERY_4
            )
        )
        sections.forEachIndexed { index, (gridId, moreId, destination) ->
            val samples = panel.findViewById<androidx.recyclerview.widget.RecyclerView>(gridId)
            if (samples.layoutManager == null) samples.layoutManager =
                LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
            val sampleAdapter = (samples.adapter as? CatalogAdapter) ?: CatalogAdapter(
                rewardGate = if (index in 1..2) ({ item, next ->
                    com.hd.emojibattery.ads.ContentRewards.status(this,
                        listOf("emojis", "only_battery", "only_emoji_icon", "stickers", "backgrounds")[index], item.id, next)
                }) else null,
                onSelected = { item ->
                    if (index == 3) {
                        navigate(ScreenIds.ADD_STICKER, android.os.Bundle().apply { putString("content_id", item.id) })
                        return@CatalogAdapter
                    }
                    selectStatus(
                        requireContext(),
                        listOf("emoji", "battery_component", "emotion", "animation", "background")[index],
                        listOf(
                            "emojis",
                            "only_battery",
                            "only_emoji_icon",
                            "stickers",
                            "backgrounds"
                        )[index],
                        item.id
                    )
                },
                cardHeight = 96,
                showFavorite = false,
                selection = {
                    selectedStatus(
                        requireContext(),
                        listOf("emoji", "battery_component", "emotion", "animation", "background")[index]
                    )?.optString("id")
                })
            if (samples.adapter !== sampleAdapter) samples.adapter = sampleAdapter
            sampleAdapter.also {
                it.submit(
                    catalog().array(
                        listOf(
                            "emojis",
                            "only_battery",
                            "only_emoji_icon",
                            "stickers",
                            "backgrounds"
                        )[index]
                    ).toCatalogEntries()
                )
            }
            panel.findViewById<View>(moreId).setOnClickListener { navigate(if (index == 3) ScreenIds.STICKER_MORE else destination) }
            val content = samples.parent as LinearLayout
            val section = content.parent as LinearLayout
            bindEditorCategories(content, samples, listOf("emojis", "only_battery", "only_emoji_icon", "stickers", "backgrounds")[index])
            if (gridId == R.id.status_battery_samples) {
                scrollToSelectedBattery(samples, catalog().array("only_battery").toCatalogEntries())
            }
            section.isVisible = when (gridId) {
                R.id.status_background_samples -> isShowBackgroud
                R.id.status_emoji_samples -> isShowEmojiIcon
                else -> true
            }
            val children = (0 until section.childCount).map { section.getChildAt(it) }
                .filter { it.tag != "collapse_header" && it.tag != "unused_sticker_size" }
            bindCollapseHeader(section, children)

        }
        bindBatteryPercentageColors(panel)
        panel.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.status_background_grid)
            .apply {
                layoutManager =
                    LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
                adapter = CatalogAdapter(
                    onSelected = { item ->
                        selectStatus(
                            requireContext(),
                            "background",
                            "backgrounds",
                            item.id
                        )
                    },
                    cardHeight = 66,
                    cardWidth = 136,
                    showFavorite = false,
                    imageScaleType = ImageView.ScaleType.FIT_XY,
                    statusBackgroundStyle = true,
                    selection = {
                        selectedStatus(
                            requireContext(),
                            "background"
                        )?.optString("id")
                    }).also { it.submit(catalog().array("backgrounds").toCatalogEntries()) }
            }
        listOf(
            R.id.status_size_emoji,
            R.id.status_size_battery,
            R.id.status_size_emotion,
            R.id.status_size_animation,
            R.id.date_size
        ).forEach { id ->
            panel.findViewById<android.widget.SeekBar>(id).apply {
                setOnSeekBarChangeListener(null)
                min = 8
                progress = optionInt(
                    "size_$id", when (id) {
                        R.id.date_size -> 15
                        R.id.status_size_battery -> 35
                        else -> 40
                    }
                ).coerceIn(min, max)
                val sizeLabel = ((parent as android.view.ViewGroup).getChildAt(
                    (parent as android.view.ViewGroup).indexOfChild(this) - 1
                ) as? TextView)
                val sizeTitle = sizeLabel?.text?.toString()?.substringBefore("  ") ?: "Size"
                sizeLabel?.text = "$sizeTitle    ${progress}dp"
                setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(
                        bar: android.widget.SeekBar?,
                        value: Int,
                        fromUser: Boolean
                    ) {
                        sizeLabel?.text =
                            "$sizeTitle    ${value}dp"; if (fromUser) setOption("size_$id", value)
                        if (id == R.id.date_size) {
                            panel.findViewById<TextView>(R.id.date_size_label).text =
                                "Size                                               ${value}dp"; panel.findViewById<TextView>(
                                R.id.status_preview_value
                            ).textSize = value.coerceAtLeast(8).toFloat()
                        }
                    }

                    override fun onStartTrackingTouch(bar: android.widget.SeekBar?) = Unit
                    override fun onStopTrackingTouch(bar: android.widget.SeekBar?) = Unit
                })
            }
        }
        val tab = when (screen) {
            ScreenIds.STATUS_MORE_EMOJI -> "Emoji"
            ScreenIds.STATUS_MORE_BATTERY_1 -> "Battery"
            ScreenIds.STATUS_MORE_BATTERY_2 -> "Emotion"
            ScreenIds.STATUS_MORE_BATTERY_3 -> "Animation"
            ScreenIds.STATUS_MORE_BATTERY_4 -> "Background"
            else -> viewModel.selectedTab.value ?: "Background"
        }
        if (category.layoutManager == null) category.layoutManager =
            LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        category.isVisible =
            false // Original emoji/battery sources are flat lists, with no category field.
        category.adapter = CategoryAdapter { value ->
            prefs.edit().putString("status_category", value).apply()
            bindFeature()
        }.also { it.submit(emptyList(), "") }
        panel.findViewById<TextView>(R.id.status_picker_title).isVisible = false
        val favoriteSource = when (tab) {
            "Battery" -> "only_battery"; "Background" -> "backgrounds"; "Animation" -> "animations"; "Emotion" -> emotionSource; else -> "emojis"
        }
        val values = when (tab) {
            "Battery" -> catalog().array("only_battery").toCatalogEntries()
            "Background" -> catalog().array("backgrounds").toCatalogEntries()
            "Animation" -> catalog().array("animations").toCatalogEntries()
            "Emotion" -> catalog().array(emotionSource).toCatalogEntries()
            else -> catalog().array("emojis").toCatalogEntries()
        }
        val columns = if (tab == "Background") 2 else 3
        val manager = (grid.layoutManager as? GridLayoutManager)
            ?: GridLayoutManager(requireContext(), columns).also { grid.layoutManager = it }
        manager.spanCount = columns
        val reusableAdapter = (grid.adapter as? CatalogAdapter).takeIf { grid.tag == tab }
        val catalogAdapter = (reusableAdapter ?: CatalogAdapter(
            nativeAdInterval = if (screen == ScreenIds.STATUS_MORE_BATTERY_1) 9 else null,
            rewardGate = if (tab == "Battery" || (tab == "Emotion" && emotionSource == "only_emoji_icon")) ({ item, next ->
                val source = when (tab) {
                    "Battery" -> "only_battery"
                    "Emotion" -> emotionSource
                    else -> "emojis"
                }
                com.hd.emojibattery.ads.ContentRewards.status(this, source, item.id, next)
            }) else null,
            selection = {
                selectionDraft.getString("applied_${when {
                    tab == "Battery" -> "battery_component"
                    tab == "Emotion" && emotionSource == "emotions" -> "display_emotion"
                    else -> tab.lowercase()
                }}")
                    ?.let { org.json.JSONObject(it).optString("id") }
                    ?: selectedStatus(
                        requireContext(),
                        (if (tab == "Battery") "battery_component" else tab.lowercase())
                    )?.optString("id")
            },
            cardHeight = if (tab == "Background") 90 else if (tab == "Animation") 174 else 109,
            showFavorite = tab !in listOf("Background", "Animation"),
            onSelected = { item ->
                if (isExploreEmoji) prepareExploreEmojiBattery(item.id)
                val source = when (tab) {
                    "Battery" -> "only_battery"; "Background" -> "backgrounds"; "Animation" -> "animations"; "Emotion" -> emotionSource; else -> "emojis"
                }
                selectStatus(requireContext(), if (tab == "Battery") "battery_component" else tab.lowercase(), source, item.id)
                when (tab) {
                    "Background" -> setOption("status_background", item.id)
                    "Animation" -> setOption("status_animation", item.id)
                    "Emotion" -> setOption("status_emotion", item.emoji)
                    else -> setOption("status_emoji", item.emoji)
                }
                panel.findViewById<TextView>(R.id.status_preview_emoji).text =
                    prefs.getString("status_emoji", item.emoji)
                if (isExploreEmoji) {
                    setOption("status_part_emotion", true)
                    saveExploreEmojiSelection()
                    (grid.adapter as? CatalogAdapter)?.refreshSelection()
                    val activity = requireActivity() as com.hd.emojibattery.MainActivity
                    if (activity.isEmojiEnabled()) setStatusEnabled(true)
                }
            },
            onFavorite = { item ->
                com.hd.emojibattery.runtime.Favorites.set(
                    prefs,
                    favoriteSource,
                    item.id,
                    !item.favorite
                )
                (grid.adapter as? CatalogAdapter)?.updateFavorite(item.id, !item.favorite)
            })).also {
            it.submit(values.map { item ->
                item.copy(
                    favorite = com.hd.emojibattery.runtime.Favorites.contains(
                        prefs,
                        favoriteSource,
                        item.id
                    )
                )
            })
        }
        if (grid.adapter !== catalogAdapter) grid.adapter = catalogAdapter
        grid.tag = tab
        if (tab == "Battery" && reusableAdapter == null) scrollToSelectedBattery(grid, values)
        if (screen == ScreenIds.STATUS_MORE_EMOJI || screen == ScreenIds.STATUS_MORE_BATTERY_1 || screen == ScreenIds.STATUS_MORE_BATTERY_2) {
            bindEmojiPickerDesign(panel, grid, favoriteSource, values)
        }
        panel.findViewById<TextView>(R.id.status_preview_emoji).text =
            prefs.getString("status_emoji", "😊")
        if (com.hd.emojibattery.BuildConfig.UI_TEST_MODE) {
            updateDatePreview(
                panel.findViewById(R.id.status_preview_value),
                if (date) "EEE, MMM dd" else "h:mm a", java.util.Locale.ENGLISH
            )
        }
        panel.findViewById<View>(R.id.status_start).setOnClickListener { applyStatusOverlay() }
        panel.findViewById<androidx.appcompat.widget.SwitchCompat>(R.id.status_enabled).apply {
            setOnCheckedChangeListener(null)
            isChecked = (requireActivity() as com.hd.emojibattery.MainActivity).isEmojiEnabled()
            setOnCheckedChangeListener { _, enabled ->
                if (enabled) applyStatusOverlay(leaveAfterApply = false) else {
                    (requireActivity() as com.hd.emojibattery.MainActivity).disableBatteryOverlay()
                    (requireActivity() as com.hd.emojibattery.MainActivity).updateEnableControls()
                }
            }
        }
        panel.findViewById<View>(R.id.status_theme_more)
            .setOnClickListener { navigate(ScreenIds.STATUS_MORE_BATTERY_4) }
        val themeTabs = listOf(R.id.status_tab_0, R.id.status_tab_1, R.id.status_tab_2)
        fun selectThemeTab(selected: Int) {
            selectedThemeTab = selected
            refreshThemeColors?.invoke()
            themeTabs.forEachIndexed { index, id ->
                panel.findViewById<TextView>(id).apply {
                    setBackgroundResource(if (index == selected) R.drawable.bg_primary_button else android.R.color.transparent)
                    setTextColor(if (index == selected) android.graphics.Color.WHITE else 0xff27205f.toInt())
                }
            }
        }
        selectThemeTab(selectedThemeTab ?: prefs.getInt("status_theme_tab", 0).coerceIn(0, 2))
        themeTabs.forEachIndexed { index, id ->
            panel.findViewById<View>(id).setOnClickListener { selectThemeTab(index) }
        }
        val colors = panel.findViewById<LinearLayout>(R.id.status_colors)
        fun colorKey() = when (selectedThemeTab ?: 0) {
            1 -> "status_percentage_color"
            2 -> "color_${R.id.date_colors}"
            else -> "status_color_0"
        }
        fun chooseColor(color: Int) {
            val edit = prefs.edit().putInt(colorKey(), color)
            if ((selectedThemeTab ?: 0) == 0) edit.remove("applied_background")
            edit.apply()
            refreshThemeColors?.invoke()
        }
        refreshThemeColors = {
            colors.removeAllViews()
            colors.addView(layoutInflater.inflate(R.layout.item_status_custom_color, colors, false).apply {
                setOnClickListener {
                    val key = colorKey()
                    StatusColorPicker.show(requireContext(), prefs.getInt(key, 0xff3b82f6.toInt())) { color ->
                        val palette = customColors(key).toMutableList().apply { remove(color); add(0, color) }
                        prefs.edit().putString("custom_palette_$key", palette.joinToString(",")).apply()
                        chooseColor(color)
                    }
                }
            })
            colors.addView(layoutInflater.inflate(R.layout.item_status_color_divider, colors, false))
            val defaults = listOf(0xff3b82f6.toInt(), 0xff26215e.toInt(), 0xffedf0fa.toInt(),
                0xfff04f61.toInt(), 0xff2eb87d.toInt(), 0xff61b8ff.toInt())
            (customColors(colorKey()) + defaults).distinct().forEach { color ->
                colors.addView(layoutInflater.inflate(R.layout.item_status_color, colors, false).apply {
                    contentDescription = "Select color #${String.format("%06X", color and 0xffffff)}"
                    isSelected = prefs.getInt(colorKey(), 0xff3b82f6.toInt()) == color
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL; setColor(color)
                        if (prefs.getInt(colorKey(), 0xff3b82f6.toInt()) == color)
                            setStroke(dp(1).coerceAtLeast(1), 0xff9c4ff5.toInt())
                    }
                    setOnClickListener { chooseColor(color) }
                })
            }
        }
        refreshThemeColors?.invoke()
        panel.findViewById<View>(R.id.status_upload_photo).setOnClickListener {
            backgroundPicker.launch(arrayOf("image/*"))
        }
        panel.findViewById<View>(R.id.status_custom_photo).apply {
            isVisible = prefs.contains("status_custom_background")
            setOnClickListener {
                prefs.getString("status_custom_background", null)?.let { photo ->
                    prefs.edit().putString("applied_background", photo)
                        .putBoolean("status_part_background", true).apply()
                }
            }
        }
        panel.findViewById<View>(R.id.status_date)
            .setOnClickListener { navigate(ScreenIds.DATE_SETTINGS) }
        panel.findViewById<View>(R.id.status_apply).setOnClickListener { applyStatusOverlay() }
        if (isSelectionScreen) panel.findViewById<View>(R.id.status_apply).isVisible = false
        bindDisplayOptions(panel, !picker && !date)
        bindRuntimePreview(panel)
        (requireActivity() as com.hd.emojibattery.MainActivity).updateEnableControls()
    }

    private fun customColors(key: String): List<Int> =
        prefs.getString("custom_palette_$key", "").orEmpty().split(",").mapNotNull { it.toIntOrNull() }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun bindBatteryPercentageColors(panel: View) {
        val row = panel.findViewById<LinearLayout>(R.id.status_battery_percentage_colors)
        val key = "status_percentage_color"
        fun render() {
            row.removeAllViews()
            row.addView(layoutInflater.inflate(R.layout.item_status_custom_color, row, false).apply {
                setOnClickListener {
                    StatusColorPicker.show(requireContext(), prefs.getInt(key, 0xff3b82f6.toInt())) { color ->
                        val palette = customColors(key).toMutableList().apply { remove(color); add(0, color) }
                        prefs.edit().putInt(key, color)
                            .putString("custom_palette_$key", palette.joinToString(",")).apply()
                        render()
                    }
                }
            })
            row.addView(layoutInflater.inflate(R.layout.item_status_color_divider, row, false))
            (customColors(key) + listOf(0xff3b82f6.toInt(), 0xff26215e.toInt(),
                0xffedf0fa.toInt(), 0xfff04f61.toInt(), 0xff2eb87d.toInt())).distinct().forEach { color ->
                row.addView(layoutInflater.inflate(R.layout.item_status_color, row, false).apply {
                    contentDescription = "Select percentage color #${String.format("%06X", color and 0xffffff)}"
                    isSelected = prefs.getInt(key, 0xff3b82f6.toInt()) == color
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(color)
                        if (isSelected) setStroke(dp(1).coerceAtLeast(1), 0xff9c4ff5.toInt())
                    }
                    setOnClickListener {
                        prefs.edit().putInt(key, color).apply()
                        refreshThemeColors?.invoke()
                        render()
                    }
                })
            }
        }
        render()
    }

    private fun bindEditorCategories(
        content: LinearLayout,
        samples: androidx.recyclerview.widget.RecyclerView,
        source: String
    ) {
        val categories = content.findViewWithTag<androidx.recyclerview.widget.RecyclerView>("status_editor_categories")
        val raw = catalog().array(source)
        val items = (0 until (raw?.length() ?: 0)).mapNotNull { raw?.optJSONObject(it) }
        val names = listOf("All") + items.map { it.optString("category") }
            .filter { it.isNotBlank() }.distinct()
        val key = "status_editor_category_$source"
        val selected = prefs.getString(key, "All").takeIf { it in names } ?: "All"
        val adapter = samples.adapter as CatalogAdapter
        lateinit var categoryAdapter: com.hd.emojibattery.ui.home.HomeCategoryAdapter
        fun select(name: String) {
            categoryAdapter.submit(names, name)
            val allowed = items.filter { name == "All" || it.optString("category") == name }
                .map { it.optString("id") }.toSet()
            adapter.submit(raw.toCatalogEntries().filter { it.id in allowed })
            samples.scrollToPosition(0)
        }
        categoryAdapter = com.hd.emojibattery.ui.home.HomeCategoryAdapter(
            displayName = { com.hd.emojibattery.ui.common.categoryDisplayName(it) }
        ) { name ->
            prefs.edit().putString(key, name).apply()
            select(name)
        }
        categories.layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        categories.adapter = categoryAdapter
        select(selected)
        categories.scrollToPosition(names.indexOf(selected))
    }

    private fun bindCollapseHeader(host: LinearLayout, content: List<View>) {
        val header = (0 until host.childCount).map { host.getChildAt(it) }
            .first { it.tag == "collapse_header" }
        val title = header.findViewWithTag<TextView>("collapse_title").text
        val arrow = header.findViewWithTag<ImageView>("collapse_arrow")
        var expanded = content.firstOrNull()?.isVisible != false
        arrow.rotation = if (expanded) 0f else 180f
        header.contentDescription = "$title, " + if (expanded) "expanded" else "collapsed"
        header.setOnClickListener {
            expanded = !expanded
            // One transition moves following sections while fading the content.
            val root = view?.findViewById<ViewGroup>(R.id.feature_status_bar) ?: host
            android.transition.TransitionManager.beginDelayedTransition(
                root,
                android.transition.TransitionSet().apply {
                    ordering = android.transition.TransitionSet.ORDERING_TOGETHER
                    addTransition(android.transition.ChangeBounds())
                    addTransition(android.transition.Fade())
                    duration = 240
                    interpolator = android.view.animation.AccelerateDecelerateInterpolator()
                })
            content.forEach { it.isVisible = expanded }
            arrow.animate().cancel()
            arrow.animate().rotation(if (expanded) 0f else 180f).setDuration(240)
                .setInterpolator(android.view.animation.AccelerateDecelerateInterpolator()).start()
            header.contentDescription = "$title, " + if (expanded) "expanded" else "collapsed"
        }
    }

    private fun bindDisplayOptions(panel: View, visible: Boolean) {
        displayRefreshers.clear()
        val host = panel.findViewById<LinearLayout>(R.id.status_icon_panel)
        val dateSection = panel.findViewById<LinearLayout>(R.id.status_date_section)
        val dateContent = panel.findViewById<View>(R.id.status_date_panel)
        val dateScreen = screen == ScreenIds.DATE_SETTINGS || screen == ScreenIds.STATUS_SCROLL_5
        panel.findViewById<View>(R.id.status_appearance).isVisible = visible
        dateSection.isVisible = dateScreen
        panel.findViewById<View>(R.id.status_date).isVisible = false
        if (dateScreen) {
            // The standalone date editor uses the same controls without the card/header.
            dateSection.setPadding(0, 0, 0, 0)
            dateSection.background = null
            (dateSection.layoutParams as LinearLayout.LayoutParams).topMargin = 0
            dateSection.findViewWithTag<View>("collapse_header").isVisible = false
        }
        if (!visible) return

        val iconContent = host.findViewById<View>(R.id.icon_editor_content)
        bindCollapseHeader(host, listOf(iconContent))
        val options = panel.findViewById<LinearLayout>(R.id.status_display_options)
        bindCollapseHeader(options, listOf(panel.findViewById(R.id.status_display_rows)))
        val keys = listOf("emotion", "animation", "date")
        val icons = listOf(R.drawable.figma_emotion, R.drawable.figma_animation, R.drawable.figma_date)
        val switches = listOf(R.id.status_display_emotion_enabled, R.id.status_display_animation_enabled, R.id.status_display_date_enabled)
        val selectedIds = listOf(R.id.status_display_emotion_selected, R.id.status_display_animation_selected, R.id.status_display_date_selected)
        val destinations = listOf(ScreenIds.STATUS_MORE_BATTERY_2, ScreenIds.STATUS_MORE_BATTERY_3, ScreenIds.DATE_SETTINGS)
        keys.forEachIndexed { index, key ->
            panel.findViewById<androidx.appcompat.widget.SwitchCompat>(switches[index]).apply {
                setOnCheckedChangeListener(null)
                val preferenceKey = "status_part_${if (key == "emotion") "display_emotion" else key}"
                isChecked = prefs.getBoolean(preferenceKey, true)
                setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean(preferenceKey, checked).apply() }
            }
            panel.findViewById<View>(selectedIds[index]).setOnClickListener {
                navigate(destinations[index], android.os.Bundle().apply {
                    putBoolean("display_emotion_picker", key == "emotion")
                })
            }
            if (key == "date") {
                val dateLabel = panel.findViewById<TextView>(R.id.status_display_date_value)
                var dateJob: Job? = null
                var renderedFormat: String? = null
                val refresh: () -> Unit = {
                    val format = prefs.getString("date_format", "EEE, MMM dd") ?: "EEE, MMM dd"
                    if (renderedFormat != format) {
                        renderedFormat = format
                        dateJob?.cancel()
                        dateJob = viewLifecycleOwner.lifecycleScope.launch {
                            dateLabel.text = StatusDateFormatter.format(format, java.util.Locale.getDefault())
                        }
                    }
                }
                displayRefreshers.add(refresh)
                refresh()
            } else {
                val selectedArt = panel.findViewById<ImageView>(if (key == "emotion") R.id.status_display_emotion_value else R.id.status_display_animation_value)
                var renderedItem: String? = null
                val refresh: () -> Unit = {
                    val item = selectedStatus(requireContext(), if (key == "emotion") "display_emotion" else key)
                    val identity = item?.toString().orEmpty()
                    if (identity != renderedItem) {
                        renderedItem = identity
                        com.hd.emojibattery.runtime.MediaAssets.clear(selectedArt)
                        selectedArt.setImageResource(icons[index])
                        val url = com.hd.emojibattery.runtime.AppliedContent.url(item)
                        if (url.isNotBlank()) com.hd.emojibattery.runtime.MediaAssets.load(selectedArt, url)
                    }
                }
                displayRefreshers.add(refresh)
                refresh()
            }
        }
        listOf(
            Triple("status_height", R.id.status_height_control, R.id.status_height_value),
            Triple("status_margin_left", R.id.status_margin_left_control, R.id.status_margin_left_value),
            Triple("status_margin_right", R.id.status_margin_right_control, R.id.status_margin_right_value)
        ).forEach { (key, controlId, valueId) ->
            val valueLabel = panel.findViewById<TextView>(valueId)
            panel.findViewById<android.widget.SeekBar>(controlId).apply {
                setOnSeekBarChangeListener(null)
                progress = prefs.getInt(key, if (key == "status_height") 45 else 12)
                valueLabel.text = "${progress}dp"
                setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: android.widget.SeekBar?, value: Int, user: Boolean) {
                        val size = if (key == "status_height") value.coerceAtLeast(24) else value
                        valueLabel.text = "${size}dp"
                        if (user) prefs.edit().putInt(key, size).apply()
                    }
                    override fun onStartTrackingTouch(bar: android.widget.SeekBar?) = Unit
                    override fun onStopTrackingTouch(bar: android.widget.SeekBar?) = Unit
                })
            }
        }
        dateContent.isVisible = false
        bindCollapseHeader(dateSection, listOf(dateContent))
    }

    private fun setupDateAndIcons(panel: View) {
        val preview = panel.findViewById<TextView>(R.id.status_preview_value)
        fun options(id: Int, labels: List<String>, key: String, selected: (Int) -> Unit) {
            val group = panel.findViewById<android.widget.GridLayout>(id)
            group.removeAllViews()
            fun render() {
                for (i in 0 until group.childCount) group.getChildAt(i).setBackgroundResource(
                    if (i == optionInt(
                            key,
                            0
                        )
                    ) R.drawable.bg_plan_selected else R.drawable.bg_catalog_card
                )
            }
            labels.forEachIndexed { index, label ->
                group.addView((layoutInflater.inflate(if (id == R.id.date_fonts) R.layout.item_status_date_font else R.layout.item_status_date_option, group, false) as TextView).apply {
                    text = label
                    if (id == R.id.date_fonts) {
                        typeface = com.hd.emojibattery.runtime.StatusDateFonts.typeface(context, index)
                        isSelected = true
                        contentDescription = label
                    }
                    setOnClickListener { setOption(key, index); selected(index); render() }
                })
            }
            render()
        }

        val formats = listOf("EEE, MMM dd", "EEE, dd", "MMM dd", "EEEE")
        options(
            R.id.date_format_options,
            listOf("Fri, Oct 23", "Fri, 23", "Oct 23", "Friday"),
            "date_format_index"
        ) {
            setOption("date_format", formats[it])
            updateDatePreview(preview, formats[it], java.util.Locale.getDefault())
        }
        options(
            R.id.date_fonts,
            com.hd.emojibattery.runtime.StatusDateFonts.names,
            "date_font_index"
        ) {
            preview.typeface = com.hd.emojibattery.runtime.StatusDateFonts.typeface(requireContext(), it)
        }
        preview.typeface = com.hd.emojibattery.runtime.StatusDateFonts.typeface(
            requireContext(), optionInt("date_font_index", 0)
        )
        // Keep existing preference indices for Wifi, Data and Charge.
        val iconTabs = listOf(R.id.icon_wifi, R.id.icon_data, R.id.icon_charge,
            R.id.icon_ringer, R.id.icon_hotspot, R.id.icon_airplane, R.id.icon_signal)
        fun iconTab(index: Int) {
            selectedIconTab = index
            val selectedTab = panel.findViewById<View>(iconTabs[index]).parent as View
            panel.findViewById<android.widget.HorizontalScrollView>(R.id.icon_tab_scroll).post {
                panel.findViewById<android.widget.HorizontalScrollView>(R.id.icon_tab_scroll)
                    .smoothScrollTo((selectedTab.left - dp(10)).coerceAtLeast(0), 0)
            }
            iconTabs.forEachIndexed { i, id ->
                panel.findViewById<View>(id).let { target ->
                    val tab = (target.parent as? View)?.takeIf { it.tag == "icon_tab" } ?: target
                    target.background = null
                    tab.background = if (i == index) android.graphics.drawable.LayerDrawable(
                        arrayOf(
                            android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT),
                            androidx.core.content.ContextCompat.getDrawable(
                                requireContext(),
                                R.drawable.bg_primary_button
                            )!!
                        )
                    ).apply {
                        setLayerHeight(1, dp(3)); setLayerGravity(
                        1,
                        Gravity.BOTTOM
                    )
                    } else null
                }
            }
            val group = panel.findViewById<android.widget.GridLayout>(R.id.icon_styles)
            group.removeAllViews()
            // Only Data and Charge have style grids; the other tabs share Wifi controls.
            group.isVisible = index == 1 || index == 2
            panel.findViewById<View>(R.id.icon_style_label).isVisible = index == 1 || index == 2
            val styles = if (index == 1) intArrayOf(
                R.drawable.figma_data_style_0,
                R.drawable.figma_data_style_1,
                R.drawable.figma_data_style_2,
                R.drawable.figma_data_style_3,
                R.drawable.figma_data_style_4,
                R.drawable.figma_data_style_5,
                R.drawable.figma_data_style_6,
                R.drawable.figma_data_style_7
            ) else intArrayOf(
                R.drawable.figma_charge_style_0,
                R.drawable.figma_charge_style_1,
                R.drawable.figma_charge_style_2,
                R.drawable.figma_charge_style_3,
                R.drawable.figma_charge_style_4,
                R.drawable.figma_charge_style_5,
                R.drawable.figma_charge_style_6,
                R.drawable.figma_charge_style_7
            )
            if (index == 1 || index == 2) styles.forEachIndexed { i, drawable ->
                group.addView(
                    (layoutInflater.inflate(if (index == 1) R.layout.item_status_data_style else R.layout.item_status_icon_style, group, false) as ImageView).apply {
                        setImageResource(drawable)
                        contentDescription = if (index == 1) "${i + 2}G" else "Charge style ${i + 1}"
                        isSelected = prefs.getInt("icon_style_$index", 0) == i
                        setOnClickListener {
                            val selected = i
                            prefs.edit().putInt("icon_style_$index", selected).apply()
                            for (child in 0 until group.childCount) group.getChildAt(child).isSelected =
                                child == selected
                        }
                    })
            }
        }

        iconTabs.forEachIndexed { index, id ->
            val text = panel.findViewById<TextView>(id)
            (text.parent as View).setOnClickListener { iconTab(index) }
            text.setOnClickListener { iconTab(index) }
        }
        iconTab(selectedIconTab ?: when (screen) {
            ScreenIds.STATUS_SCROLL_3 -> 1
            ScreenIds.STATUS_SCROLL_4, ScreenIds.STATUS_SCROLL_6 -> 2
            else -> iconTabs.indexOf(R.id.icon_ringer)
        })
        listOf(R.id.date_colors, R.id.icon_colors).forEach { id ->
            fun colorKey() = if (id == R.id.icon_colors) {
                "status_icon_color_${selectedIconTab ?: 0}"
            } else "color_$id"
            val row = panel.findViewById<android.widget.LinearLayout>(id)
            row.removeAllViews()
            if (id == R.id.icon_colors) {
                row.addView((layoutInflater.inflate(R.layout.item_status_custom_color, row, false) as ImageView).apply {
                        setImageResource(R.drawable.figma_color_picker)
                        contentDescription = "Choose custom icon color"
                        setOnClickListener {
                            val input = (layoutInflater.inflate(R.layout.dialog_status_icon_color, null) as android.widget.EditText).apply {
                                setText(
                                    String.format(
                                        "#%06X",
                                        prefs.getInt(colorKey(), 0xff26215e.toInt()) and 0xffffff
                                    )
                                )
                            }
                            val dialog =
                                androidx.appcompat.app.AlertDialog.Builder(requireContext())
                                    .setTitle("Icon color").setView(input)
                                    .setNegativeButton("Cancel", null)
                                    .setPositiveButton("Apply", null).create()
                            dialog.setOnShowListener {
                                dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)
                                    .setOnClickListener {
                                        val color = runCatching {
                                            android.graphics.Color.parseColor(
                                                input.text.toString().trim()
                                            )
                                        }.getOrNull()
                                        if (color == null) input.error =
                                            "Enter a color such as #3B82F6"
                                        else {
                                            prefs.edit().putInt(colorKey(), color)
                                                .apply(); dialog.dismiss()
                                        }
                                    }
                            }
                            dialog.show()
                        }
                    })
                row.addView(layoutInflater.inflate(R.layout.item_status_color_divider, row, false))
            }
            listOf(
                0xff3b82f6,
                0xff26215e,
                0xffedf0fa,
                0xfff04f61,
                0xff2eb87d,
                0xff61b8ff
            ).forEach { color ->
                row.addView(layoutInflater.inflate(R.layout.item_status_color, row, false).apply {
                    contentDescription = "Select color ${color.toString(16)}"
                    background = android.graphics.drawable.GradientDrawable().apply {
                        shape =
                            android.graphics.drawable.GradientDrawable.OVAL; setColor(color.toInt())
                    }
                    setOnClickListener {
                        setOption(
                            colorKey(),
                            color.toInt()
                        ); preview.setTextColor(color.toInt())
                    }
                })
            }
        }
        panel.findViewById<android.widget.SeekBar>(R.id.icon_size).apply {
            progress = prefs.getInt("icon_size", 15)
            panel.findViewById<TextView>(R.id.icon_size_label).text = "${progress}dp"
            setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(
                    bar: android.widget.SeekBar?,
                    value: Int,
                    user: Boolean
                ) {
                    panel.findViewById<TextView>(R.id.icon_size_label).text =
                        "${value}dp"; if (user) prefs.edit().putInt("icon_size", value).apply()
                }

                override fun onStartTrackingTouch(bar: android.widget.SeekBar?) = Unit
                override fun onStopTrackingTouch(bar: android.widget.SeekBar?) = Unit
            })
        }
    }

    private fun bindEmojiPickerDesign(
        panel: View,
        grid: androidx.recyclerview.widget.RecyclerView,
        source: String,
        values: List<CatalogEntry>
    ) {
        binding.featureTitle.text = when (source) {
            "only_battery" -> "Battery"
            "emotions" -> "Emotion"
            else -> if (arguments?.getBoolean("explore_emoji") == true) "Emoji" else "Emoji Icon"
        }
        binding.featureTitle.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,
            resources.getDimension(R.dimen.status_picker_title_size))
        panel.setPadding(
            resources.getDimensionPixelSize(R.dimen.status_picker_padding_left),
            resources.getDimensionPixelSize(R.dimen.status_picker_padding_top),
            resources.getDimensionPixelSize(R.dimen.status_picker_padding_right), 0)
        panel.findViewById<android.widget.ScrollView>(R.id.status_controls_scroll).apply {
            isFillViewport = false
            setPadding(0, 0, 0, resources.getDimensionPixelSize(R.dimen.status_picker_padding_bottom))
        }
        val sizeId = when (source) {
            "only_battery" -> R.id.status_size_battery
            "only_emoji_icon", "emotions" -> R.id.status_size_emotion
            else -> R.id.status_size_emoji
        }
        val sizeKey = "size_$sizeId"
        val sizeTitle = when (source) {
            "only_battery" -> "Battery size"
            "emotions" -> "Emotion size"
            else -> "Emoji icon size"
        }
        panel.findViewById<View>(R.id.status_picker_size_controls).isVisible = true
        val sizeLabel = panel.findViewById<TextView>(R.id.status_picker_size_label)
        panel.findViewById<android.widget.SeekBar>(R.id.status_picker_size_slider).apply {
            setOnSeekBarChangeListener(null)
            progress = optionInt(sizeKey, if (source == "only_battery") 35 else 40).coerceIn(min, max)
            contentDescription = sizeTitle
            sizeLabel.text = "$sizeTitle    ${progress}dp"
            setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: android.widget.SeekBar?, value: Int, fromUser: Boolean) {
                    sizeLabel.text = "$sizeTitle    ${value}dp"
                    if (fromUser) setOption(sizeKey, value)
                }
                override fun onStartTrackingTouch(bar: android.widget.SeekBar?) = Unit
                override fun onStopTrackingTouch(bar: android.widget.SeekBar?) = Unit
            })
        }
        val showCategories = source != "emotions"
        panel.findViewById<View>(R.id.status_picker_categories).isVisible = showCategories
        val categories = panel.findViewById<LinearLayout>(R.id.status_picker_category_items)
        categories.removeAllViews()
        val legacyNames = listOf("Naruto", "BTS", "One Piece", "Halloween", "Undertale", "Pokemon", "Mario", "Sonic", "LOL", "Character", "Marvel", "Attach on Titan", "SpongerBob", "Rick & Morty", "Anime Star", "Stitch", "Bleach", "Geshin Impact", "Horror and Creppypasta", "Loopy")
        val raw = catalog().array(source)
        val categoryById = (0 until (raw?.length() ?: 0)).mapNotNull { raw?.optJSONObject(it) }
            .associate { it.optString("id") to it.optString("category") }
        val names = categoryById.values.filter { it.isNotBlank() }.distinct().ifEmpty { legacyNames }
        val selected = prefs.getString("status_picker_category_$source", names.first()) ?: names.first()
        fun showCategory(name: String, alphabetical: Boolean = false) {
            val matches = if (showCategories) values.filter { categoryById[it.id].equals(name, true) } else values
            // Legacy battery sources have no category metadata; retain their available artwork.
            val items = matches.ifEmpty { values }
            (grid.adapter as? CatalogAdapter)?.submit((if (alphabetical) items.sortedBy { it.name.lowercase() } else items).map {
                it.copy(favorite = com.hd.emojibattery.runtime.Favorites.contains(prefs, source, it.id))
            })
            for (i in 0 until categories.childCount) {
                val chip = categories.getChildAt(i) as TextView
                chip.isSelected = chip.tag == name
                chip.background = null
                val indicator = androidx.core.content.ContextCompat.getDrawable(
                    requireContext(), R.drawable.figma_home_category_indicator
                )?.mutate()?.apply {
                    setBounds(0, 0, (chip.paint.measureText(chip.text.toString()) - dp(5)).toInt().coerceAtLeast(1), dp(2).coerceAtLeast(1))
                    alpha = if (chip.isSelected) 255 else 0
                }
                chip.compoundDrawablePadding = dp(2)
                chip.setCompoundDrawables(null, null, null, indicator)
            }
        }
        names.forEach { name ->
            categories.addView((layoutInflater.inflate(R.layout.item_status_picker_category, categories, false) as TextView).apply {
                text = com.hd.emojibattery.ui.common.categoryDisplayName(name)
                tag = name
                setOnClickListener {
                    prefs.edit().putString("status_picker_category_$source", name).apply()
                    showCategory(name)
                }
            })
        }
        panel.findViewById<View>(R.id.status_picker_sort).apply {
            setOnClickListener {
                val dialog = com.hd.emojibattery.ui.common.createCategoryDialog(requireContext(), names) { name ->
                    prefs.edit().putString("status_picker_category_$source", name).apply()
                    showCategory(name)
                }
                trackDialog(dialog)
                dialog.show()
            }
        }
        if (grid.itemDecorationCount == 0) grid.addItemDecoration(object : androidx.recyclerview.widget.RecyclerView.ItemDecoration() {
            override fun getItemOffsets(outRect: android.graphics.Rect, view: View, parent: androidx.recyclerview.widget.RecyclerView, state: androidx.recyclerview.widget.RecyclerView.State) {
                outRect.bottom = dp(6)
            }
        })
        showCategory(selected)
    }

    fun setStatusEnabled(enabled: Boolean) {
        if (isExploreEmoji && enabled) {
            saveExploreEmojiSelection()
            val activity = requireActivity() as com.hd.emojibattery.MainActivity
            activity.requestEmojiEnable(enableBattery = true, onAccepted = {
                if (isAdded && _binding != null) bindFeature()
            })
            if (isAdded && _binding != null) bindFeature()
            return
        }
        if (enabled) applyStatusOverlay(leaveAfterApply = false) else {
            (requireActivity() as com.hd.emojibattery.MainActivity).disableBatteryOverlay()
            (requireActivity() as com.hd.emojibattery.MainActivity).updateEnableControls()
            if (isExploreEmoji && _binding != null) bindFeature()
        }
    }

    private fun applyStatusOverlay(leaveAfterApply: Boolean = true) {
        if (com.hd.emojibattery.BuildConfig.UI_TEST_MODE) {
            editorSession.commit(requireContext().getSharedPreferences("emoji_battery_preview", 0)) {
                requireContext().getSharedPreferences("emoji_battery_preview", 0).edit()
                    .putBoolean("status_overlay_enabled", true).apply()
                true
            }
            (requireActivity() as com.hd.emojibattery.MainActivity).updateEnableControls()
            toast("Preview applied")
            if (leaveAfterApply) finishFeature()
            return
        }
        requireAccessibilityUsageAccepted {
            val committed = com.hd.emojibattery.runtime.AppliedContent.prefs(requireContext())
            if (editorSession.commit(committed) { com.hd.emojibattery.runtime.FeatureApply.status(requireActivity()) }) {
                toast("Status bar applied")
                if (leaveAfterApply) finishFeature()
            }
        }
    }
}
