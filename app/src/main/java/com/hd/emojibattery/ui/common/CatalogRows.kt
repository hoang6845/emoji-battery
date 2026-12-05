package com.hd.emojibattery.ui.common

import androidx.recyclerview.widget.DiffUtil

internal data class CatalogRow(val entry: CatalogEntry? = null, val adIndex: Int = -1)

internal object CatalogRows {
    fun build(entries: List<CatalogEntry>, firstAdAfter: Int, interval: Int?): List<CatalogRow> = buildList {
        require(interval == null || interval > 0)
        var adIndex = 0
        entries.forEachIndexed { index, entry ->
            add(CatalogRow(entry))
            val count = index + 1
            if (firstAdAfter > 0 && count >= firstAdAfter && (count == firstAdAfter ||
                    interval != null && (count - firstAdAfter) % interval == 0)) {
                add(CatalogRow(adIndex = adIndex++))
            }
        }
        if (firstAdAfter > 0 && interval == null && entries.size < firstAdAfter) add(CatalogRow(adIndex = 0))
    }

    fun diff(favoritePayload: Any) = object : DiffUtil.ItemCallback<CatalogRow>() {
        override fun areItemsTheSame(old: CatalogRow, new: CatalogRow) =
            if (old.entry != null && new.entry != null) old.entry.id == new.entry.id
            else old.entry == null && new.entry == null && old.adIndex == new.adIndex
        override fun areContentsTheSame(old: CatalogRow, new: CatalogRow) = old == new
        override fun getChangePayload(old: CatalogRow, new: CatalogRow): Any? =
            if (old.entry != null && new.entry != null && old.entry.copy(favorite = new.entry.favorite) == new.entry)
                favoritePayload else null
    }
}
