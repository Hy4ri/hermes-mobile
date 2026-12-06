package com.m57.hermescontrol.shortcuts

import android.content.ComponentName
import android.content.Context
import androidx.annotation.AnyRes
import androidx.annotation.StringRes
import com.m57.hermescontrol.MainActivity
import com.m57.hermescontrol.R

// The component names are persisted by Android across updates. Do not rename or reuse them.
internal enum class LauncherIcon(
    private val alias: String,
    @AnyRes val image: Int,
    @StringRes val label: Int,
) {
    Default("IconDefault", R.mipmap.ic_launcher, R.string.settings_launcher_icon_default),
    Glacier("IconGlacier", R.mipmap.ic_launcher_glacier, R.string.settings_launcher_icon_glacier),
    Dusk("IconDusk", R.mipmap.ic_launcher_dusk, R.string.settings_launcher_icon_dusk),
    Ember("IconEmber", R.mipmap.ic_launcher_ember, R.string.settings_launcher_icon_ember),
    ;

    fun component(context: Context): ComponentName =
        ComponentName(context.packageName, "${MainActivity::class.java.name.substringBeforeLast('.')}.launcher.$alias")
}

internal class LauncherIconSelection(
    private val enabled: () -> Set<LauncherIcon>,
    private val setEnabled: (LauncherIcon) -> Unit,
) {
    val active: LauncherIcon? get() = enabled().singleOrNull()

    fun apply(
        icon: LauncherIcon,
        entitled: Boolean,
    ): Boolean {
        if (icon != LauncherIcon.Default && !entitled) return false
        return try {
            if (active != icon) setEnabled(icon)
            active == icon
        } catch (_: RuntimeException) {
            false
        }
    }
}
