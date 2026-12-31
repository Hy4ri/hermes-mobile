package com.m57.hermescontrol.plugins

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Local Android preferences governing plugin UI execution:
 * - Global Safe Mode kill switch (`safeModeEnabled`) disables all desktop and dashboard WebViews.
 * - Per-plugin UI enable/disable state mirrors Desktop's opt-in contract for unified packages
 *   (packages carrying `.hermes-package.json` stay off until toggled on; standalone desktop
 *   plugins default on unless toggled off).
 */
object PluginUiPreferences {
    private const val PREFS_NAME = "hermes_plugin_ui_prefs"
    private const val KEY_SAFE_MODE = "safe_mode"
    private const val KEY_ENABLED_PREFIX = "ui_enabled_"

    private var prefs: SharedPreferences? = null

    private val _safeModeEnabled = MutableStateFlow(false)
    val safeModeEnabled: StateFlow<Boolean> = _safeModeEnabled.asStateFlow()

    private val _pluginUiOverrides = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val pluginUiOverrides: StateFlow<Map<String, Boolean>> = _pluginUiOverrides.asStateFlow()

    fun initialize(context: Context) {
        if (prefs != null) return
        val store = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = store
        _safeModeEnabled.value = store.getBoolean(KEY_SAFE_MODE, false)
        val overrides =
            buildMap {
                store.all.forEach { (k, v) ->
                    if (k.startsWith(KEY_ENABLED_PREFIX) && v is Boolean) {
                        put(k.removePrefix(KEY_ENABLED_PREFIX), v)
                    }
                }
            }
        _pluginUiOverrides.value = overrides
    }

    fun setSafeMode(enabled: Boolean) {
        _safeModeEnabled.value = enabled
        prefs?.edit()?.putBoolean(KEY_SAFE_MODE, enabled)?.apply()
    }

    fun isPluginUiEnabled(
        pluginId: String,
        isUnifiedPackageHalf: Boolean = false,
    ): Boolean {
        if (_safeModeEnabled.value) return false
        val override = _pluginUiOverrides.value[pluginId]
        if (override != null) return override
        // Standalone desktop plugins default enabled; unified package desktop halves are opt-in,
        // matching Desktop's `.hermes-package.json` gate, unless explicitly enabled.
        return !isUnifiedPackageHalf
    }

    fun setPluginUiEnabled(
        pluginId: String,
        enabled: Boolean,
    ) {
        _pluginUiOverrides.value = _pluginUiOverrides.value + (pluginId to enabled)
        prefs?.edit()?.putBoolean("$KEY_ENABLED_PREFIX$pluginId", enabled)?.apply()
    }
}
