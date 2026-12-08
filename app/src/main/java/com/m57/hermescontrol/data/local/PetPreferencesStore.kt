package com.m57.hermescontrol.data.local

import android.content.Context
import android.content.SharedPreferences

data class PetPositionFraction(
    val xFraction: Float,
    val yFraction: Float,
)

/**
 * Device-local preferences for the in-app Petdex companion.
 *
 * Gateway profile config (`display.pet.*`) remains the source of truth for
 * enabled state, active pet slug, and scale. Only device-local presentation
 * choices live here.
 */
interface PetPreferencesStore {
    fun isShowOnDevice(): Boolean

    fun setShowOnDevice(show: Boolean)

    fun isShowBubble(): Boolean

    fun setShowBubble(show: Boolean)

    fun isRoamEnabled(): Boolean

    fun setRoamEnabled(enabled: Boolean)

    fun getPosition(isLandscape: Boolean): PetPositionFraction?

    fun setPosition(
        isLandscape: Boolean,
        position: PetPositionFraction,
    )
}

class SharedPreferencesPetPreferencesStore(
    context: Context,
) : PetPreferencesStore {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun isShowOnDevice(): Boolean = prefs.getBoolean(KEY_SHOW_ON_DEVICE, true)

    override fun setShowOnDevice(show: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_ON_DEVICE, show).apply()
    }

    override fun isShowBubble(): Boolean = prefs.getBoolean(KEY_SHOW_BUBBLE, true)

    override fun setShowBubble(show: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_BUBBLE, show).apply()
    }

    override fun isRoamEnabled(): Boolean = prefs.getBoolean(KEY_ROAM_ENABLED, false)

    override fun setRoamEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ROAM_ENABLED, enabled).apply()
    }

    override fun getPosition(isLandscape: Boolean): PetPositionFraction? {
        val xKey = if (isLandscape) KEY_LANDSCAPE_X else KEY_PORTRAIT_X
        val yKey = if (isLandscape) KEY_LANDSCAPE_Y else KEY_PORTRAIT_Y
        if (!prefs.contains(xKey) || !prefs.contains(yKey)) return null
        val x = prefs.getFloat(xKey, 1f).coerceIn(0f, 1f)
        val y = prefs.getFloat(yKey, 1f).coerceIn(0f, 1f)
        return PetPositionFraction(x, y)
    }

    override fun setPosition(
        isLandscape: Boolean,
        position: PetPositionFraction,
    ) {
        val xKey = if (isLandscape) KEY_LANDSCAPE_X else KEY_PORTRAIT_X
        val yKey = if (isLandscape) KEY_LANDSCAPE_Y else KEY_PORTRAIT_Y
        prefs
            .edit()
            .putFloat(xKey, position.xFraction.coerceIn(0f, 1f))
            .putFloat(yKey, position.yFraction.coerceIn(0f, 1f))
            .apply()
    }

    private companion object {
        const val PREFS_NAME = "hermes_pet_prefs"
        const val KEY_SHOW_ON_DEVICE = "show_on_device"
        const val KEY_SHOW_BUBBLE = "show_bubble"
        const val KEY_ROAM_ENABLED = "roam_enabled"
        const val KEY_PORTRAIT_X = "portrait_x"
        const val KEY_PORTRAIT_Y = "portrait_y"
        const val KEY_LANDSCAPE_X = "landscape_x"
        const val KEY_LANDSCAPE_Y = "landscape_y"
    }
}

class InMemoryPetPreferencesStore(
    private var showOnDevice: Boolean = true,
    private var showBubble: Boolean = true,
    private var roamEnabled: Boolean = false,
    private var portraitPosition: PetPositionFraction? = null,
    private var landscapePosition: PetPositionFraction? = null,
) : PetPreferencesStore {
    override fun isShowOnDevice(): Boolean = showOnDevice

    override fun setShowOnDevice(show: Boolean) {
        showOnDevice = show
    }

    override fun isShowBubble(): Boolean = showBubble

    override fun setShowBubble(show: Boolean) {
        showBubble = show
    }

    override fun isRoamEnabled(): Boolean = roamEnabled

    override fun setRoamEnabled(enabled: Boolean) {
        roamEnabled = enabled
    }

    override fun getPosition(isLandscape: Boolean): PetPositionFraction? =
        if (isLandscape) landscapePosition else portraitPosition

    override fun setPosition(
        isLandscape: Boolean,
        position: PetPositionFraction,
    ) {
        if (isLandscape) {
            landscapePosition = position
        } else {
            portraitPosition = position
        }
    }
}
