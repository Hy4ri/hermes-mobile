package com.m57.hermescontrol.shortcuts

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

internal class LauncherIconStore(
    private val context: Context,
) {
    private val pm = context.packageManager
    private val aliases = LauncherIcon.entries.associateWith { it.component(context) }

    // Missing from shipping manifests by design while #1052 is pending. Check all aliases to
    // avoid attempting a partial switch on a build that cannot preserve a launcher entry.
    val available: Boolean by lazy {
        aliases.values.all {
            try {
                pm.getActivityInfo(it, PackageManager.MATCH_DISABLED_COMPONENTS)
                true
            } catch (_: PackageManager.NameNotFoundException) {
                false
            }
        }
    }

    val selection = LauncherIconSelection(::enabled, ::switch)

    private fun enabled(): Set<LauncherIcon> {
        if (!available) return emptySet()
        val launchers =
            pm
                .queryIntentActivities(
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(context.packageName),
                    0,
                ).map { it.activityInfo.name }
                .toSet()
        return aliases.filterValues { it.className in launchers }.keys
    }

    private fun switch(icon: LauncherIcon) {
        check(available)
        val before = enabled()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.setComponentEnabledSettings(
                aliases.map { (choice, component) ->
                    PackageManager.ComponentEnabledSetting(component, enabledState(choice == icon), SWITCH_FLAGS)
                },
            )
        } else {
            // Enable first so the app is never left without a launcher if the operation fails.
            // If an OEM rejects a later write, try to restore the previous sole launcher.
            try {
                switchSequentially(icon)
            } catch (failure: RuntimeException) {
                before.singleOrNull()?.let { runCatching { switchSequentially(it) } }
                throw failure
            }
        }
        ShortcutRefreshEvents.refresh()
    }

    private fun switchSequentially(icon: LauncherIcon) {
        pm.setComponentEnabledSetting(aliases.getValue(icon), enabledState(true), SWITCH_FLAGS)
        aliases.filterKeys { it != icon }.values.forEach {
            pm.setComponentEnabledSetting(it, enabledState(false), SWITCH_FLAGS)
        }
    }

    private fun enabledState(enabled: Boolean): Int =
        if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED

    private companion object {
        // Flush the component settings before returning so process death or reboot is not
        // allowed to lose a selection that the UI already reported as applied. SYNCHRONOUS
        // is available from API 30; older Android persists component settings asynchronously.
        val SWITCH_FLAGS =
            PackageManager.DONT_KILL_APP or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) PackageManager.SYNCHRONOUS else 0
    }
}
