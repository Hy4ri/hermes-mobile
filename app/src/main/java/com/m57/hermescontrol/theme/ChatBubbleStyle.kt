package com.m57.hermescontrol.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import kotlinx.serialization.Serializable

@Serializable
enum class ChatBubbleStyle { SOLID, SOFT, NEUTRAL }

internal val LocalChatBubbleStyle = staticCompositionLocalOf { ChatBubbleStyle.SOLID }

internal val UserMessageBubbleShape =
    RoundedCornerShape(
        topStart = 16.dp,
        topEnd = 16.dp,
        bottomStart = 16.dp,
        bottomEnd = 4.dp,
    )

internal data class UserBubbleColors(
    val container: Color,
    val content: Color,
)

/** Used by the actual sent message and both Appearance previews; never modifies the app scheme. */
internal fun userBubbleColors(
    scheme: ColorScheme,
    style: ChatBubbleStyle,
): UserBubbleColors {
    val container =
        when (style) {
            ChatBubbleStyle.SOLID -> scheme.primary
            ChatBubbleStyle.SOFT -> scheme.primary.copy(alpha = 0.20f).compositeOver(scheme.surface)
            ChatBubbleStyle.NEUTRAL -> scheme.surfaceContainerHighest
        }
    val preferred = if (style == ChatBubbleStyle.SOLID) scheme.onPrimary else scheme.onSurface
    val content =
        if (luminanceContrast(preferred.luminance(), container.luminance()) >= 4.5f) {
            preferred
        } else {
            accentOnColor(container)
        }
    return UserBubbleColors(container, content)
}
