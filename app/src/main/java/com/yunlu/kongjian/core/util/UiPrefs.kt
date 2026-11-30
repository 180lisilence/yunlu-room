package com.yunlu.kongjian.core.util

import android.content.Context

/**
 * Small UI preferences that must be readable from @Composable code without a
 * ViewModel (theme switches). Backed by SharedPreferences, kept in Compose
 * state so flipping a switch recolours the app immediately.
 */
object UiPrefs {
    private const val PREFS = "yunlu_settings"
    private const val KEY_DYNAMIC_COLOR = "dynamic_color"
    private const val KEY_COMPACT_ROWS = "compact_rows"

    private var prefs: android.content.SharedPreferences? = null

    fun init(context: Context) {
        val store = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = store
        _dynamicColor.value = store.getBoolean(KEY_DYNAMIC_COLOR, false)
        _compactRows.value = store.getBoolean(KEY_COMPACT_ROWS, false)
    }

    private val _dynamicColor = androidx.compose.runtime.mutableStateOf(false)
    /** Material You wallpaper colours; off by default (see AppManagerTheme note). */
    val dynamicColor: Boolean get() = _dynamicColor.value

    fun setDynamicColor(enabled: Boolean) {
        _dynamicColor.value = enabled
        prefs?.edit()?.putBoolean(KEY_DYNAMIC_COLOR, enabled)?.apply()
    }

    private val _compactRows = androidx.compose.runtime.mutableStateOf(false)
    /** Denser list rows (smaller icon, tighter padding). */
    val compactRows: Boolean get() = _compactRows.value

    fun setCompactRows(enabled: Boolean) {
        _compactRows.value = enabled
        prefs?.edit()?.putBoolean(KEY_COMPACT_ROWS, enabled)?.apply()
    }
}
