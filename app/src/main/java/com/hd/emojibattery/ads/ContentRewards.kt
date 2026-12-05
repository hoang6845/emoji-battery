package com.hd.emojibattery.ads

import androidx.fragment.app.Fragment
import com.hd.emojibattery.MainActivity
import com.hd.emojibattery.data.AppContentRepository
import org.json.JSONObject

/** Durable entitlements for source data, shared by mapped component views. */
object ContentRewards {
    private const val PREFIX = "content_reward:"
    @Volatile private var earnedKeys: Set<String>? = null
    private fun prefs(context: android.content.Context) = context.applicationContext
        .getSharedPreferences("content_rewards", android.content.Context.MODE_PRIVATE)
    private fun keys(context: android.content.Context): Set<String> = earnedKeys ?: synchronized(this) {
        earnedKeys ?: prefs(context).all.filterValues { it == true }.keys.toSet().also { earnedKeys = it }
    }
    fun contains(context: android.content.Context, key: String) = key in keys(context)
    @Synchronized fun record(context: android.content.Context, key: String) {
        if (!key.startsWith(PREFIX)) return
        val added = mutableSetOf(key)
        val current = keys(context)
        val edit = prefs(context).edit().putBoolean(key, true)
        if (key.startsWith(PREFIX + "troll_entry:")) {
            val ids = org.json.JSONArray(key.removePrefix(PREFIX + "troll_entry:"))
            for (i in 0 until ids.length()) {
                val itemKey = trollKey(ids.getString(i))
                edit.putBoolean(itemKey, true)
                added.add(itemKey)
            }
        }
        edit.apply()
        earnedKeys = current + added
    }
    private fun statusKey(id: String) = PREFIX + "status:" + id
    fun status(fragment: Fragment, source: String, id: String, next: () -> Unit) {
        if (source !in setOf("battery_styles", "only_battery", "only_emoji_icon")) { next(); return }
        val context = fragment.requireContext()
        val repo = AppContentRepository.get(context)
        val raw = repo.array("battery_styles")
        val styles = (0 until (raw?.length() ?: 0)).mapNotNull { raw?.optJSONObject(it) }
        val candidates = if (source == "battery_styles") styles.filter { it.optString("id") == id }
            else {
                val field = if (source == "only_battery") "mapping_battery" else "mapping_emoji"
                val path = id.removePrefix("$source:")
                styles.filter { it.optString(field) == path }
            }
        // A component can occur in several data rows; any earned row grants it.
        val keys = candidates.map { statusKey(it.optString("id")) }
        if (keys.any { contains(context, it) }) { next(); return }
        val key = keys.firstOrNull() ?: statusKey(id)
        unlock(fragment, key, next)
    }
    fun troll(fragment: Fragment, emoji: JSONObject?, battery: JSONObject?, next: () -> Unit) {
        if (emoji == null || battery == null) {
            android.widget.Toast.makeText(fragment.requireContext(), "This pair is no longer available", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val ids = listOf(emoji.optString("id"), battery.optString("id"))
        if (ids.all { contains(fragment.requireContext(), trollKey(it)) }) { next(); return }
        val key = PREFIX + "troll_entry:" + org.json.JSONArray(ids).toString()
        unlock(fragment, key, next)
    }
    private fun trollKey(id: String) = PREFIX + "troll_item:" + id
    fun trollItem(fragment: Fragment, id: String, next: () -> Unit) = unlock(fragment, trollKey(id), next)
    private fun unlock(fragment: Fragment, key: String, next: () -> Unit) {
        val owner = fragment.viewLifecycleOwnerLiveData.value ?: return
        (fragment.requireActivity() as MainActivity).batteryAds.unlock(fragment, key) {
            if (fragment.isAdded && fragment.viewLifecycleOwnerLiveData.value === owner &&
                !fragment.parentFragmentManager.isStateSaved) next()
        }
    }
}
