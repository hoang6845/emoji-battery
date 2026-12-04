package com.hd.emojibattery.ui.common

import androidx.recyclerview.widget.GridLayoutManager
import com.hd.emojibattery.R

fun createCategoryDialog(
    context: android.content.Context,
    categories: List<String>,
    onSelected: (String) -> Unit
): android.app.Dialog {
    val density = context.resources.displayMetrics.density
    fun dp(value: Int) = (value * density).toInt()
    fun rounded(color: Int, radius: Int) = android.graphics.drawable.GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    val dialog = android.app.Dialog(context)
    val container = android.widget.LinearLayout(context).apply {
        orientation = android.widget.LinearLayout.VERTICAL
        gravity = android.view.Gravity.CENTER_HORIZONTAL
    }
    val list = androidx.recyclerview.widget.RecyclerView(context).apply {
        layoutManager = GridLayoutManager(context, 3)
        setPadding(dp(10), dp(24), dp(9), dp(25))
        // Clip scrolling rows at both the padded edges and the rounded panel outline.
        clipToPadding = true
        clipToOutline = true
        overScrollMode = android.view.View.OVER_SCROLL_NEVER
        background = rounded(android.graphics.Color.WHITE, 26)
        adapter = CategoryAdapter(pillGrid = true) { category ->
            dialog.dismiss()
            onSelected(category)
        }.also { it.submit(categories.filterNot { name -> name == "All" }, "") }
    }
    // Keep the seven-row Figma panel; allow scrolling on smaller displays.
    val height =
        minOf(dp(441), context.resources.displayMetrics.heightPixels - dp(160)).coerceAtLeast(dp(112))
    container.addView(list, android.widget.LinearLayout.LayoutParams(-1, height))
    val close = androidx.appcompat.widget.AppCompatImageButton(context).apply {
        setImageResource(R.drawable.ic_home_category_close)
        scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
        setPadding(dp(6), dp(6), dp(6), dp(6))
        background = rounded(0xffbfbfbf.toInt(), 43)
        contentDescription = context.getString(R.string.home_category_close)
        setOnClickListener { dialog.dismiss() }
    }
    container.addView(close, android.widget.LinearLayout.LayoutParams(dp(30), dp(30)).apply {
        topMargin = dp(20)
    })
    dialog.setContentView(container)
    dialog.setOnShowListener {
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setLayout(minOf(dp(391), context.resources.displayMetrics.widthPixels - dp(22)), -2)
            setGravity(android.view.Gravity.CENTER)
            addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.6f)
        }
    }
    return dialog
}
