package com.m57.hermescontrol.ui.chat.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.model.FreeTierNotice
import com.m57.hermescontrol.data.model.FreeTierNoticeTone
import com.m57.hermescontrol.theme.LocalHermesStatusColors
import com.m57.hermescontrol.ui.common.HermesTooltip
import com.m57.hermescontrol.ui.common.StatusBadge
import com.m57.hermescontrol.ui.common.ExpressiveButton as Button
import com.m57.hermescontrol.ui.common.ExpressiveIconButton as IconButton
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

/**
 * Renders a backend-authored `free_tier.status.notices` entry (`tray` banner or `limit_card`
 * paused-composer replacement, v1.0.8 #167739). CTA URLs are pre-validated to the Portal origin.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FreeTierNoticeCard(
    notice: FreeTierNotice,
    compact: Boolean,
    onDismiss: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val uriHandler = LocalUriHandler.current
    val statusColors = LocalHermesStatusColors.current
    val accentColor =
        when (notice.tone) {
            FreeTierNoticeTone.DANGER -> MaterialTheme.colorScheme.error
            FreeTierNoticeTone.WARNING -> statusColors.warning
            FreeTierNoticeTone.SUCCESS -> statusColors.success
            FreeTierNoticeTone.NEUTRAL, null -> MaterialTheme.colorScheme.primary
        }
    val headline = (if (compact) notice.compactTitle else null) ?: notice.title
    val body = (if (compact) notice.compactBody else null) ?: notice.body

    Surface(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .testTag(if (compact) "free_tier_tray_notice" else "free_tier_limit_card"),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    notice.badge?.let { badge ->
                        StatusBadge(text = badge)
                    }
                    Text(
                        text = headline,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                if (notice.dismissible == true && onDismiss != null) {
                    val dismissLabel = stringResource(R.string.free_tier_notice_dismiss)
                    HermesTooltip(dismissLabel) {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.size(48.dp).testTag("free_tier_notice_dismiss"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = dismissLabel,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            if (!body.isNullOrBlank()) {
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val primaryUrl = notice.safeCtaUrl
            val primaryLabel = notice.ctaLabel?.takeIf { it.isNotBlank() }
            val secondaryUrl = notice.safeSecondaryCtaUrl
            val secondaryLabel = notice.secondaryCtaLabel?.takeIf { it.isNotBlank() }
            if ((primaryUrl != null && primaryLabel != null) || (secondaryUrl != null && secondaryLabel != null)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (primaryUrl != null && primaryLabel != null) {
                        Button(onClick = { uriHandler.openUri(primaryUrl) }) {
                            Text(primaryLabel)
                        }
                    }
                    if (secondaryUrl != null && secondaryLabel != null) {
                        TextButton(onClick = { uriHandler.openUri(secondaryUrl) }) {
                            Text(secondaryLabel)
                        }
                    }
                }
            }
        }
    }
}
