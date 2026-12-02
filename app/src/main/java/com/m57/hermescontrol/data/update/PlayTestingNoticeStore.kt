package com.m57.hermescontrol.data.update

import android.content.Context

object PlayTestingNoticeStore {
    const val SIGNUP_URL = "https://hy4ri.github.io/hermes-mobile/testing.html"

    private const val PREFS_NAME = "play_testing_notice"
    private const val KEY_DISMISSED = "dismissed_v1"

    fun isDismissed(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_DISMISSED, false)

    fun dismiss(context: Context) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DISMISSED, true)
            .apply()
    }

    fun shouldShow(
        isPlayDistribution: Boolean,
        isDismissed: Boolean,
        hasUpdateNotice: Boolean,
    ): Boolean = !isPlayDistribution && !isDismissed && !hasUpdateNotice
}
