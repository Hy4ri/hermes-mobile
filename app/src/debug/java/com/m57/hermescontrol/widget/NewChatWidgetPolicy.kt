package com.m57.hermescontrol.widget

import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.shortcuts.shortcutScopeId
import com.m57.hermescontrol.supporter.SupporterAccess

internal data class NewChatWidgetChoice(
    val connectionKey: String,
    val profile: String,
) {
    fun belongsTo(owner: DataScope): Boolean = connectionKey == key(owner)

    companion object {
        fun forProfile(
            owner: DataScope,
            profile: String,
        ) = NewChatWidgetChoice(key(owner), profile)

        private fun key(owner: DataScope) = shortcutScopeId(owner.copy(activeProfileId = ""))
    }
}

internal enum class NewChatWidgetAction {
    Start,
    ChooseProfile,
    UseOriginalConnection,
    SignIn,
    Locked,
    SupporterRequired,
    Restore,
}

internal data class NewChatWidgetEnvironment(
    val access: SupporterAccess,
    val locked: Boolean,
    val owner: DataScope?,
    val hidden: List<String>,
) {
    /** Null roster means not yet checked, never a successful empty roster. */
    fun action(
        choice: NewChatWidgetChoice?,
        visibleProfiles: Set<String>? = null,
    ): NewChatWidgetAction =
        when {
            locked -> NewChatWidgetAction.Locked
            access == SupporterAccess.NotOwned -> NewChatWidgetAction.SupporterRequired
            access != SupporterAccess.Granted -> NewChatWidgetAction.Restore
            owner == null -> NewChatWidgetAction.SignIn
            choice == null || choice.profile in hidden -> NewChatWidgetAction.ChooseProfile
            !choice.belongsTo(owner) -> NewChatWidgetAction.UseOriginalConnection
            visibleProfiles != null && choice.profile !in visibleProfiles -> NewChatWidgetAction.ChooseProfile
            else -> NewChatWidgetAction.Start
        }
}
