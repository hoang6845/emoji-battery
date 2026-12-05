package com.hd.emojibattery.ui.stickers

import android.os.Bundle
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.hd.emojibattery.R
import com.hd.emojibattery.runtime.Favorites
import com.hd.emojibattery.ui.common.BaseFeatureFragment
import com.hd.emojibattery.ui.common.CatalogEntry
import com.hd.emojibattery.ui.common.toCatalogEntries
import com.hd.emojibattery.ui.navigation.ScreenIds

/** Native controls over the artwork exported from Figma 870:3717 / 3821 / 4032. */
open class LibraryFragment<VM : StickerViewModel> : BaseFeatureFragment<VM>() {
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner,
            object : androidx.activity.OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (editing) { editing = false; selected.clear(); render() }
                    else finishFeature()
                }
            })
    }
    private data class SavedItem(val source: String, val entry: CatalogEntry) {
        val key get() = Favorites.key(source, entry.id)
    }
    private var tab = 0
    private var editing = false
    private val selected = mutableSetOf<String>()
    private var items = emptyList<SavedItem>()
    private var panel: LinearLayout? = null
    private var deleteDialog: android.app.Dialog? = null
    private var pendingDelete = false
    private var renderedTab = -1
    private val selectionPayload = Any()
    private var deleteButton: TextView? = null
    private var allSelection: CheckBox? = null
    private var updatingSelection = false
    private var savedFavorites: Map<String, *>? = null
    private var renderedNativeAds = false
    private var renderedPremium = false
    private fun favoritesState() = prefs.all.filterKeys { it.startsWith("favorite:") || it.startsWith("fav_") }
    private val sources = listOf(listOf("battery_styles", "themes", "animations", "charging_animations", "wallpapers"), listOf("only_emoji_icon", "emojis", "emotions"), listOf("stickers"), listOf("pets"))
    private fun px(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun shape(color: String, radius: Int) = GradientDrawable().apply { setColor(Color.parseColor(color)); cornerRadius = px(radius).toFloat() }
    private fun label(value: String, size: Float = 16f, color: String = "#27205F") = TextView(requireContext()).apply {
        text = value; textSize = size; setTextColor(Color.parseColor(color)); gravity = Gravity.CENTER
        typeface = ResourcesCompat.getFont(context, R.font.nunito_family)
        includeFontPadding = false
    }
    private fun icon(resource: Int, description: String) = ImageButton(requireContext()).apply {
        setImageResource(resource); contentDescription = description; background = null; scaleType = ImageView.ScaleType.FIT_CENTER
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tab = savedInstanceState?.getInt("library_tab") ?: if (screen == ScreenIds.FAVORITES) 0 else 2
        editing = savedInstanceState?.getBoolean("library_edit") ?: (screen != ScreenIds.FAVORITES)
        selected.addAll(savedInstanceState?.getStringArrayList("library_selected").orEmpty())
        pendingDelete = savedInstanceState?.getBoolean("library_delete_pending") ?: (screen == ScreenIds.FAVORITES_DELETE)
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("library_tab", tab); outState.putBoolean("library_edit", editing)
        outState.putStringArrayList("library_selected", ArrayList(selected))
        outState.putBoolean("library_delete_pending", pendingDelete || deleteDialog?.isShowing == true)
        super.onSaveInstanceState(outState)
    }
    override fun onResume() {
        super.onResume()
        if (panel != null && (savedFavorites != favoritesState() || renderedPremium !=
                tpt.dev.monetization.common.premium.PremiumManager.INSTANCE.isSubscribed())) render()
    }
    override fun onDestroyView() {
        panel?.findViewWithTag<RecyclerView>("library_grid")?.adapter = null
        panel = null; deleteDialog = null; deleteButton = null; allSelection = null
        savedFavorites = null; renderedTab = -1
        super.onDestroyView()
    }
    override fun bindFeature() {
        binding.featureToolbar.isVisible = false
        binding.featureScroll.isVisible = false
        if (panel == null) {
            panel = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
            (binding.featureScroll.parent as ViewGroup).addView(panel, 0, ViewGroup.LayoutParams(-1, -1))
        }
        render()
    }
    private fun render() {
        val root = panel ?: return
        savedFavorites = favoritesState()
        renderedPremium = tpt.dev.monetization.common.premium.PremiumManager.INSTANCE.isSubscribed()
        renderedNativeAds = tab in listOf(0, 3) && !renderedPremium
        deleteButton = null
        allSelection = null
        items = sources[tab].flatMap { source -> catalog().array(source).toCatalogEntries { Favorites.contains(prefs, source, it) }
            .filter { it.favorite }.map { SavedItem(source, it) } }
        selected.retainAll(items.map { it.key }.toSet())
        val oldGrid = root.findViewWithTag<RecyclerView>("library_grid")
        val scrollState = if (renderedTab == tab) oldGrid?.layoutManager?.onSaveInstanceState() else null
        oldGrid?.adapter = null // Recycle holders and cancel pending artwork requests.
        renderedTab = tab
        root.removeAllViews()
        val header = FrameLayout(requireContext()).apply {
            background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadii = floatArrayOf(0f,0f,0f,0f,px(35).toFloat(),px(35).toFloat(),px(35).toFloat(),px(35).toFloat()) }
            clipToOutline = true
        }
        root.addView(header, LinearLayout.LayoutParams(-1, px(219)))
        header.addView(ImageView(requireContext()).apply { setImageResource(R.drawable.figma_library_banner); scaleType = ImageView.ScaleType.CENTER_CROP }, FrameLayout.LayoutParams(-1,-1))
        header.addView(icon(R.drawable.figma_library_back, "Back").apply {
            setPadding(px(16), px(12), px(17), px(13)); setOnClickListener { requireActivity().onBackPressedDispatcher.onBackPressed() }
        }, FrameLayout.LayoutParams(px(44),px(44)).apply { leftMargin=px(7); topMargin=px(22) })
        header.addView(icon(if(editing) R.drawable.figma_library_close else R.drawable.figma_library_edit, if(editing) "Finish selection" else "Select favorites").apply {
            setPadding(px(7),px(7),px(7),px(7)); setOnClickListener { editing = !editing; selected.clear(); render() }
        }, FrameLayout.LayoutParams(px(44),px(44),Gravity.TOP or Gravity.END).apply { rightMargin=px(16); topMargin=px(22) })
        header.addView(label("Favorite",24f).apply { gravity=Gravity.START; setTypeface(typeface, android.graphics.Typeface.BOLD) }, FrameLayout.LayoutParams(-2,px(33)).apply { leftMargin=px(23);topMargin=px(84) })
        header.addView(label("All your picks in one place").apply { gravity=Gravity.START or Gravity.CENTER_VERTICAL }, FrameLayout.LayoutParams(-2,px(42)).apply { leftMargin=px(23);topMargin=px(110) })
        // Extend the header background into the status bar, keeping artwork and controls below it.
        // The Activity omits its top inset only for this Favourite screen family.
        val headerTopMargins = (0 until header.childCount).associateWith {
            (header.getChildAt(it).layoutParams as FrameLayout.LayoutParams).topMargin
        }
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(header) { _, insets ->
            val top = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.statusBars() or
                androidx.core.view.WindowInsetsCompat.Type.displayCutout()).top
            val height = px(219) + top
            if (header.layoutParams.height != height) {
                header.layoutParams = header.layoutParams.apply { this.height = height }
            }
            headerTopMargins.forEach { (index, margin) ->
                header.getChildAt(index).apply {
                    val params = layoutParams as FrameLayout.LayoutParams
                    if (params.topMargin != margin + top) {
                        params.topMargin = margin + top
                        layoutParams = params
                    }
                }
            }
            insets
        }
        androidx.core.view.ViewCompat.requestApplyInsets(header)
        val tabs = LinearLayout(requireContext())
        root.addView(tabs,LinearLayout.LayoutParams(-1,px(68)))
        listOf("Battery","Emoji","Sticker","Pet").forEachIndexed { index, title ->
            val cell=LinearLayout(requireContext()).apply { orientation=LinearLayout.VERTICAL }
            tabs.addView(cell,LinearLayout.LayoutParams(0,-1,1f))
            cell.addView(label(title,14f).apply { setPadding(0,px(10),0,0); isSelected=index==tab; setOnClickListener { tab=index;selected.clear();render() } },LinearLayout.LayoutParams(-1,0,1f))
            cell.addView(View(requireContext()).apply { if(index==tab) setBackgroundResource(R.drawable.bg_primary_button) else setBackgroundColor(Color.WHITE) },LinearLayout.LayoutParams(-1,px(3)))
        }
        if(items.isEmpty()) {
            val empty=LinearLayout(requireContext()).apply { orientation=LinearLayout.VERTICAL; gravity=Gravity.CENTER_HORIZONTAL }
            val space=FrameLayout(requireContext())
            root.addView(space,LinearLayout.LayoutParams(-1,0,1f))
            space.addView(empty,FrameLayout.LayoutParams(-1,-2,Gravity.CENTER).apply { bottomMargin=px(53) })
            empty.addView(ImageView(requireContext()).apply {setImageResource(R.drawable.figma_library_empty)},LinearLayout.LayoutParams(px(109),px(109)))
            empty.addView(label("Nothing Saved Yet"),LinearLayout.LayoutParams(-1,px(22)).apply {topMargin=px(31)})
            empty.addView(label("Add items to your collection",15f,"#9E9E9E"),LinearLayout.LayoutParams(-1,px(20)).apply {topMargin=px(12)})
            // Emoji discovery uses the mapping_emoji catalog, with its own screen title.
            empty.addView(label("Explore",16f,"#FFFFFF").apply {
                setBackgroundResource(R.drawable.bg_primary_button)
                setOnClickListener {
                    val args = Bundle().apply { if (tab == 1) putBoolean("explore_emoji", true) }
                    navigate(listOf(ScreenIds.STATUS_MORE_BATTERY_1,ScreenIds.STATUS_MORE_BATTERY_2,ScreenIds.STICKER_MORE,ScreenIds.PET_MORE)[tab], args)
                }
            },LinearLayout.LayoutParams(px(153),px(46)).apply {topMargin=px(12)})
            return
        }
        if(editing) {
            val row=LinearLayout(requireContext()).apply { gravity=Gravity.CENTER_VERTICAL;setPadding(px(18),0,px(18),0) }
            root.addView(row,LinearLayout.LayoutParams(-1,px(42)).apply {topMargin=px(17);bottomMargin=px(13)})
            fun action(title:String, res:Int, width:Int, red:Boolean, click:()->Unit) = label(title,16f,if(red) "#FFFFFF" else "#27205F").apply {
                background=shape(if(red) "#EE413A" else "#FFFFFF",38)
                val d=ResourcesCompat.getDrawable(resources,res,null)!!; d.setBounds(0,0,px(if(red)19 else 23),px(19))
                setCompoundDrawables(d,null,null,null);compoundDrawablePadding=px(6);setPadding(px(if(red)15 else 22),0,px(15),0)
                setOnClickListener {click()}; row.addView(this,LinearLayout.LayoutParams(px(width),-1))
            }
            row.addView(CheckBox(requireContext()).apply {
                text = "All"
                textSize = 16f
                setTextColor(Color.parseColor("#27205F"))
                typeface = ResourcesCompat.getFont(context, R.font.nunito_medium)
                includeFontPadding = false
                background = shape("#FFFFFF",38)
                buttonDrawable = null
                val checklist = ResourcesCompat.getDrawable(resources, R.drawable.figma_library_all, null)!!.mutate()
                checklist.setBounds(0, 0, px(23), px(17))
                setCompoundDrawables(checklist, null, null, null)
                compoundDrawablePadding = px(6)
                gravity = Gravity.CENTER_VERTICAL
                minWidth = 0
                minHeight = 0
                setPadding(px(22),0,px(20),0)
                isSaveEnabled = false
                isChecked = items.isNotEmpty() && items.all { it.key in selected }
                setOnCheckedChangeListener { _, checked ->
                    if (updatingSelection) return@setOnCheckedChangeListener
                    val previous = selected.toSet()
                    if (checked) selected.addAll(items.map { it.key }) else selected.clear()
                    updateSelection(previous)
                }
                allSelection = this
            },LinearLayout.LayoutParams(px(93),-1))
            row.addView(View(requireContext()),LinearLayout.LayoutParams(0,1,1f))
            deleteButton = action("Delete (${selected.size})",R.drawable.figma_library_trash,128,true) {showDelete()}.apply { isEnabled=selected.isNotEmpty();alpha=if(isEnabled)1f else .5f }
        }
        val nativeAds = renderedNativeAds
        fun isAd(position: Int) = nativeAds && position >= 3 && (position - 3) % 10 == 0
        val grid=RecyclerView(requireContext()).apply {
            tag = "library_grid"
            layoutManager=GridLayoutManager(context,3).apply {
                spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                    override fun getSpanSize(position: Int) = if (isAd(position)) 3 else 1
                }
            };setPadding(px(14),0,px(14),px(14));clipToPadding=false
            adapter=object:RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                override fun getItemCount()=items.size + if (nativeAds && items.size >= 3) 1 + (items.size - 3) / 9 else 0
                override fun getItemViewType(position: Int) = if (isAd(position)) 1 else 0
                override fun onCreateViewHolder(parent:ViewGroup, type:Int):RecyclerView.ViewHolder {
                    if (type == 1) return object : RecyclerView.ViewHolder(com.hd.emojibattery.ads.CatalogNativeSlot(parent.context)) {}
                    val card=FrameLayout(parent.context).apply {background=shape("#F8F7FD",15);clipToOutline=true;layoutParams=RecyclerView.LayoutParams(-1,px(109)).apply {setMargins(px(4),px(4),px(4),px(10))} }
                    return LibraryHolder(card)
                }
                override fun onBindViewHolder(holder:RecyclerView.ViewHolder,position:Int) {
                    if (holder is LibraryFragment<*>.LibraryHolder) {
                        val adsBefore = if (nativeAds && position > 3) 1 + (position - 4) / 10 else 0
                        items.getOrNull(position - adsBefore)?.let { holder.bind(it) }
                    }
                }
                override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int, payloads: MutableList<Any>) {
                    if (holder is LibraryFragment<*>.LibraryHolder && payloads.isNotEmpty() && payloads.all { it === selectionPayload }) {
                        val adsBefore = if (nativeAds && position > 3) 1 + (position - 4) / 10 else 0
                        items.getOrNull(position - adsBefore)?.let { holder.bindSelection(it) }
                    } else onBindViewHolder(holder, position)
                }
                override fun onViewRecycled(holder:RecyclerView.ViewHolder) {
                    if (holder is LibraryFragment<*>.LibraryHolder) com.hd.emojibattery.data.RemoteImageLoader.clear(holder.art)
                }
            }
        }
        root.addView(grid,LinearLayout.LayoutParams(-1,0,1f).apply {if(!editing)topMargin=px(17)})
        if (scrollState != null) grid.layoutManager?.onRestoreInstanceState(scrollState)
        if(pendingDelete) {
            pendingDelete = false
            showDelete()
        }
    }
    private fun updateSelection(previous: Set<String>) {
        val grid = panel?.findViewWithTag<RecyclerView>("library_grid")
        val ads = renderedNativeAds
        items.forEachIndexed { index, item ->
            if ((item.key in previous) != (item.key in selected)) {
                val before = if (ads && index >= 3) 1 + (index - 3) / 9 else 0
                grid?.adapter?.notifyItemChanged(index + before, selectionPayload)
            }
        }
        deleteButton?.apply { text = "Delete (${selected.size})"; isEnabled = selected.isNotEmpty(); alpha = if (isEnabled) 1f else .5f }
        updatingSelection = true
        allSelection?.isChecked = items.isNotEmpty() && items.all { it.key in selected }
        updatingSelection = false
    }
    private inner class LibraryHolder(val card:FrameLayout):RecyclerView.ViewHolder(card) {
        val art=ImageView(requireContext()).apply {scaleType=ImageView.ScaleType.FIT_CENTER}
        val mark=ImageView(requireContext())
        init { card.addView(art,FrameLayout.LayoutParams(-1,-1));card.addView(mark,FrameLayout.LayoutParams(px(23),px(23),Gravity.TOP or Gravity.END).apply {topMargin=px(9);rightMargin=px(9)}) }
        fun bind(item:SavedItem) {
            com.hd.emojibattery.data.RemoteImageLoader.clear(art)
            if(item.entry.imageUrl.isNotBlank())com.hd.emojibattery.data.RemoteImageLoader.load(card.context,item.entry.imageUrl,art,null)
            bindSelection(item)
            card.setOnClickListener {if(editing){val previous = selected.toSet();if(!selected.add(item.key))selected.remove(item.key);updateSelection(previous)} else open(item)}
        }
        fun bindSelection(item: SavedItem) {
            mark.isVisible=editing
            mark.setImageResource(if(item.key in selected)R.drawable.figma_library_checked else 0)
            mark.background=if(item.key in selected)null else shape("#E5D9FF",5)
            card.isSelected=item.key in selected
            card.contentDescription=item.entry.name + if(editing) if(card.isSelected) ", selected" else ", not selected" else ""
        }
    }
    private fun open(item:SavedItem) {
        val args=Bundle().apply {putString("content_id",item.entry.id);putString("content_source",item.source);putString("pet_id",item.entry.id);putString("pet_name",item.entry.name)}
        when(item.source) {
            "battery_styles"->navigate(ScreenIds.STATUS_BAR,args)
            "stickers"->navigate(ScreenIds.ADD_STICKER,args)
            "pets"->navigate(ScreenIds.PET_MORE,args.apply { putString("preselected_pet_id",item.entry.id) })
            "animations","themes"->navigate(ScreenIds.STATUS_BAR,args)
            "charging_animations","wallpapers"->{com.hd.emojibattery.runtime.AppliedContent.select(requireContext(),if(item.source=="charging_animations")"charging" else "wallpaper",item.source,item.entry.id);navigate(if(item.source=="charging_animations")ScreenIds.ANIMATION else ScreenIds.WALLPAPER,args)}
            else->navigate(ScreenIds.STATUS_BAR,args)
        }
    }
    private fun showDelete() {
        if(selected.isEmpty() || deleteDialog?.isShowing==true)return
        val targets=items.filter {it.key in selected}
        val dialog=android.app.Dialog(requireContext())
        val body=LinearLayout(requireContext()).apply {orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER_HORIZONTAL;background=shape("#FFFFFF",26);setPadding(px(15),px(25),px(15),px(18))}
        body.addView(label("Delete Item?",18f),LinearLayout.LayoutParams(-1,px(28)))
        body.addView(label("This action can’t be undone",16f,"#8F85B5"),LinearLayout.LayoutParams(-1,px(37)).apply {topMargin=px(3)})
        val buttons=LinearLayout(requireContext())
        body.addView(buttons,LinearLayout.LayoutParams(-1,px(58)).apply {topMargin=px(12)})
        buttons.addView(label("Exit",17f).apply {background=shape("#EDE9FD",29);setOnClickListener {dialog.dismiss()}},LinearLayout.LayoutParams(0,-1,1f))
        buttons.addView(label("Delete",16f,"#FFFFFF").apply {background=shape("#EE413A",29);setOnClickListener {
            val edit=prefs.edit();targets.forEach {edit.putBoolean(it.key,false)};edit.apply();selected.clear();dialog.dismiss();render()
        }},LinearLayout.LayoutParams(0,-1,1f).apply {leftMargin=px(10)})
        dialog.setContentView(body);dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.show();dialog.window?.setLayout(minOf(px(369),resources.displayMetrics.widthPixels-px(44)),-2)
        deleteDialog=dialog;trackDialog(dialog)
    }
}
