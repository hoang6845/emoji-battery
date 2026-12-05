package com.hd.emojibattery.ui.common

import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListUpdateCallback
import org.junit.Assert.*
import org.junit.Test

class CatalogRowsTest {
    private fun entries(size: Int) = List(size) { CatalogEntry("$it", "Pet $it", "", "url/$it") }

    @Test fun repeatedAdsPreserveDataAcrossBoundarySizes() {
        for (size in 0..100) {
            val data = entries(size)
            val rows = CatalogRows.build(data, 3, 9)
            assertEquals(data, rows.mapNotNull { it.entry })
            assertEquals(if (size < 3) 0 else 1 + (size - 3) / 9, rows.count { it.entry == null })
            rows.forEachIndexed { position, row ->
                assertEquals(position >= 3 && (position - 3) % 10 == 0, row.entry == null)
            }
        }
    }

    private fun diff(old: List<CatalogRow>, new: List<CatalogRow>, payload: Any): List<String> {
        val callback = CatalogRows.diff(payload)
        val events = mutableListOf<String>()
        DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize() = old.size
            override fun getNewListSize() = new.size
            override fun areItemsTheSame(a: Int, b: Int) = callback.areItemsTheSame(old[a], new[b])
            override fun areContentsTheSame(a: Int, b: Int) = callback.areContentsTheSame(old[a], new[b])
            override fun getChangePayload(a: Int, b: Int) = callback.getChangePayload(old[a], new[b])
        }).dispatchUpdatesTo(object : ListUpdateCallback {
            override fun onInserted(position: Int, count: Int) { events.add("insert:$position:$count") }
            override fun onRemoved(position: Int, count: Int) { events.add("remove:$position:$count") }
            override fun onMoved(fromPosition: Int, toPosition: Int) { events.add("move:$fromPosition:$toPosition") }
            override fun onChanged(position: Int, count: Int, value: Any?) {
                assertSame(payload, value)
                events.add("change:$position:$count")
            }
        })
        return events
    }

    @Test fun favoriteChangesOnlyOneCardAcrossAllPlacementModes() {
        val data = entries(30)
        for ((first, interval) in listOf(0 to null, 2 to null, 3 to null, 3 to 9)) {
            val old = CatalogRows.build(data, first, interval)
            val new = CatalogRows.build(data.mapIndexed { i, entry -> if (i == 15) entry.copy(favorite = true) else entry }, first, interval)
            val position = new.indexOfFirst { it.entry?.id == "15" }
            assertEquals(listOf("change:$position:1"), diff(old, new, Any()))
            assertTrue(diff(new, new, Any()).isEmpty())
        }
    }

    @Test fun premiumRemovesOnlyAdsWithoutRebindingCards() {
        val data = entries(30)
        val events = diff(CatalogRows.build(data, 3, 9), CatalogRows.build(data, 0, 9), Any())
        assertTrue(events.isNotEmpty())
        assertTrue(events.all { it.startsWith("remove:") })
    }

    @Test fun appendingAcrossAdBoundaryInsertsOnlyNewRows() {
        val events = diff(CatalogRows.build(entries(11), 3, 9), CatalogRows.build(entries(12), 3, 9), Any())
        assertEquals(listOf("insert:12:2"), events)
    }
}
