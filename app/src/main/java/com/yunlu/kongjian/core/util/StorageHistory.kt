package com.yunlu.kongjian.core.util

import android.content.Context
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One daily snapshot of the device's used storage. */
data class StoragePoint(val day: String, val usedBytes: Long)

/**
 * Keeps the last 30 daily device-usage snapshots so the storage page can draw a
 * 7/30-day trend. Purely local, no permission needed. One record per day: when
 * the page is opened again the same day we overwrite that day's value.
 */
object StorageHistory {
    private const val PREFS = "yunlu_history"
    private const val KEY = "storage_points"
    private const val MAX_POINTS = 30

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun record(context: Context, usedBytes: Long) {
        if (usedBytes <= 0) return
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val points = read(context).filterNot { it.day == day }
        val updated = (points + StoragePoint(day, usedBytes))
            .sortedBy { it.day }
            .takeLast(MAX_POINTS)
        val array = JSONArray()
        updated.forEach { array.put(JSONArray().put(it.day).put(it.usedBytes)) }
        prefs(context).edit().putString(KEY, array.toString()).apply()
    }

    fun read(context: Context): List<StoragePoint> = runCatching {
        val raw = prefs(context).getString(KEY, null) ?: return emptyList()
        val array = JSONArray(raw)
        (0 until array.length()).mapNotNull { i ->
            val item = runCatching { array.getJSONArray(i) }.getOrNull() ?: return@mapNotNull null
            StoragePoint(item.getString(0), item.getLong(1))
        }
    }.getOrDefault(emptyList())

    /** Last [days] points (oldest first). */
    fun lastDays(context: Context, days: Int): List<StoragePoint> =
        read(context).takeLast(days)
}
