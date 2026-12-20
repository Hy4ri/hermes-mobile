package com.m57.hermescontrol.ui.chat.components

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.m57.hermescontrol.data.model.FreeTierNotice
import com.m57.hermescontrol.data.model.FreeTierNoticePlacement
import com.m57.hermescontrol.data.model.FreeTierNoticeTone
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.ThemePreference

private val sampleTrayNotice =
    FreeTierNotice(
        id = "trial-low",
        placement = FreeTierNoticePlacement.TRAY,
        tone = FreeTierNoticeTone.WARNING,
        badge = "Free tier",
        title = "20 messages left today",
        compactTitle = "20 left today",
        body = "Sign in to Nous Portal to keep going when your daily allowance resets.",
        ctaLabel = "Upgrade",
        ctaUrl = "https://portal.nousresearch.com/billing",
        dismissible = true,
    )

private val sampleLimitCard =
    FreeTierNotice(
        id = "trial-ended",
        placement = FreeTierNoticePlacement.LIMIT_CARD,
        tone = FreeTierNoticeTone.DANGER,
        badge = "Limit reached",
        title = "Daily free-tier limit reached",
        body = "Your composer is paused until the window resets or you connect a plan.",
        ctaLabel = "Open Portal",
        ctaUrl = "https://portal.nousresearch.com/plans",
        secondaryCtaLabel = "Learn more",
        secondaryCtaUrl = "https://portal.nousresearch.com/docs",
        dismissible = false,
    )

@Preview(name = "Free Tier Light", widthDp = 360, showBackground = true)
@Composable
private fun FreeTierNoticeCardLightPreview() {
    HermesControlTheme(themePreference = ThemePreference.LIGHT) {
        Surface {
            Column {
                FreeTierNoticeCard(notice = sampleTrayNotice, compact = true, onDismiss = {})
                FreeTierNoticeCard(notice = sampleLimitCard, compact = false, onDismiss = null)
            }
        }
    }
}

@Preview(name = "Free Tier Dark", widthDp = 360, showBackground = true)
@Composable
private fun FreeTierNoticeCardDarkPreview() {
    HermesControlTheme(themePreference = ThemePreference.DARK) {
        Surface {
            Column {
                FreeTierNoticeCard(notice = sampleTrayNotice, compact = true, onDismiss = {})
                FreeTierNoticeCard(notice = sampleLimitCard, compact = false, onDismiss = null)
            }
        }
    }
}

@Preview(
    name = "Free Tier Compact 320dp 1.5x RTL",
    widthDp = 320,
    fontScale = 1.5f,
    locale = "ar",
    showBackground = true,
)
@Composable
private fun FreeTierNoticeCardCompactRtlPreview() {
    HermesControlTheme(themePreference = ThemePreference.DARK) {
        Surface {
            Column {
                FreeTierNoticeCard(notice = sampleTrayNotice, compact = true, onDismiss = {})
                FreeTierNoticeCard(notice = sampleLimitCard, compact = false, onDismiss = null)
            }
        }
    }
}
