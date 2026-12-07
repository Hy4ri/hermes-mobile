package com.m57.hermescontrol.ui.settings

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.m57.hermescontrol.NavigationController
import com.m57.hermescontrol.R
import com.m57.hermescontrol.SettingsAppearance
import com.m57.hermescontrol.supporter.BillingFailureKind
import com.m57.hermescontrol.supporter.SupporterAccess
import com.m57.hermescontrol.supporter.SupporterPackManager
import com.m57.hermescontrol.supporter.SupporterPackUiState
import com.m57.hermescontrol.supporter.SupporterPurchaseStatus
import com.m57.hermescontrol.supporter.SupporterStoreAvailability
import com.m57.hermescontrol.theme.LocalHermesStatusColors
import com.m57.hermescontrol.theme.LocalSpacing
import com.m57.hermescontrol.ui.common.HermesScaffold
import com.m57.hermescontrol.ui.common.NavIcon
import com.m57.hermescontrol.ui.common.ExpressiveButton as Button
import com.m57.hermescontrol.ui.common.ExpressiveCircularProgressIndicator as CircularProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveOutlinedButton as OutlinedButton

@Composable
internal fun SettingsSupporterPackPage(onBack: () -> Unit) {
    val state by SupporterPackManager.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        SupporterPackManager.refreshOnForeground()
    }

    HermesScaffold(
        title = { Text(stringResource(R.string.supporter_pack_title)) },
        navigationIcon = NavIcon.Back(onBack),
        drawerGesturesEnabled = false,
    ) {
        SupporterPackContent(
            state = state,
            onBuy = {
                context.findHostActivity()?.let { activity ->
                    SupporterPackManager.buy(activity)
                }
            },
            onRestore = SupporterPackManager::restore,
            onRetry = SupporterPackManager::retryLoad,
            onOpenAppearance = { NavigationController.navigateTo(SettingsAppearance) },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SupporterPackContent(
    state: SupporterPackUiState,
    onBuy: () -> Unit,
    onRestore: () -> Unit,
    onRetry: () -> Unit,
    onOpenAppearance: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LocalSpacing.current
    val statusColors = LocalHermesStatusColors.current

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = spacing.lg, top = spacing.sm, end = spacing.lg, bottom = spacing.xl),
        verticalArrangement = Arrangement.spacedBy(spacing.lg),
    ) {
        SectionCard {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                verticalArrangement = Arrangement.spacedBy(spacing.xs),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.supporter_pack_title),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                )
                SupporterStatusBadge(state = state)
            }

            Spacer(modifier = Modifier.height(spacing.sm))

            Text(
                text = stringResource(R.string.supporter_pack_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(modifier = Modifier.height(spacing.xs))

            Text(
                text = stringResource(R.string.supporter_pack_free_guarantee),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            SupporterFeedbackBanner(state = state)

            if (state.isEntitled && !state.orderId.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(spacing.md))
                InfoRow(
                    label = stringResource(R.string.supporter_pack_order_label),
                    value = state.orderId,
                )
            }

            if (state.availability !is SupporterStoreAvailability.NotSupportedInBuild) {
                Spacer(modifier = Modifier.height(spacing.lg))
                SupporterActionButtons(
                    state = state,
                    onBuy = onBuy,
                    onRestore = onRestore,
                    onRetry = onRetry,
                    onOpenAppearance = onOpenAppearance,
                )
            }
        }

        SectionCard {
            Text(
                text = stringResource(R.string.supporter_pack_included_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            )
            Spacer(modifier = Modifier.height(spacing.sm))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(modifier = Modifier.height(spacing.md))

            Column(verticalArrangement = Arrangement.spacedBy(spacing.md)) {
                SupporterFeatureRow(
                    icon = Icons.Filled.Palette,
                    tint = if (state.isEntitled) statusColors.success else MaterialTheme.colorScheme.primary,
                    title = stringResource(R.string.supporter_pack_feature_accent_title),
                    description = stringResource(R.string.supporter_pack_feature_accent_desc),
                )
                SupporterFeatureRow(
                    icon = Icons.Filled.Apps,
                    tint = if (state.isEntitled) statusColors.success else MaterialTheme.colorScheme.primary,
                    title = stringResource(R.string.supporter_pack_feature_icons_title),
                    description = stringResource(R.string.supporter_pack_feature_icons_desc),
                )
                SupporterFeatureRow(
                    icon = Icons.Filled.Widgets,
                    tint = if (state.isEntitled) statusColors.success else MaterialTheme.colorScheme.primary,
                    title = stringResource(R.string.supporter_pack_feature_widgets_title),
                    description = stringResource(R.string.supporter_pack_feature_widgets_desc),
                )
            }

            Spacer(modifier = Modifier.height(spacing.md))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(modifier = Modifier.height(spacing.sm))

            Text(
                text = stringResource(R.string.supporter_pack_restore_footnote),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SupporterStatusBadge(state: SupporterPackUiState) {
    val statusColors = LocalHermesStatusColors.current
    val (labelRes, containerColor, contentColor) =
        when {
            state.isEntitled -> {
                Triple(
                    R.string.supporter_pack_badge_active,
                    statusColors.success,
                    statusColors.onSuccess,
                )
            }

            state.isPendingPayment -> {
                Triple(
                    R.string.supporter_pack_badge_pending,
                    statusColors.warning,
                    statusColors.onWarning,
                )
            }

            state.access == SupporterAccess.RestoreRequired -> {
                Triple(
                    R.string.supporter_pack_badge_restore,
                    statusColors.warning,
                    statusColors.onWarning,
                )
            }

            else -> {
                Triple(
                    R.string.supporter_pack_badge_one_time,
                    MaterialTheme.colorScheme.secondaryContainer,
                    MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = containerColor,
        contentColor = contentColor,
    ) {
        Text(
            text = stringResource(labelRes),
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun SupporterFeedbackBanner(state: SupporterPackUiState) {
    val statusColors = LocalHermesStatusColors.current
    val spacing = LocalSpacing.current

    val banner: Triple<ImageVector, Color, String>? =
        when {
            state.availability is SupporterStoreAvailability.NotSupportedInBuild -> {
                Triple(
                    Icons.Filled.Info,
                    statusColors.info,
                    stringResource(R.string.supporter_pack_status_not_supported),
                )
            }

            state.purchaseStatus == SupporterPurchaseStatus.Pending -> {
                Triple(
                    Icons.Filled.Schedule,
                    statusColors.warning,
                    stringResource(R.string.supporter_pack_status_pending),
                )
            }

            state.purchaseStatus == SupporterPurchaseStatus.PendingCleared -> {
                Triple(
                    Icons.Filled.Info,
                    statusColors.info,
                    stringResource(R.string.supporter_pack_status_pending_cleared),
                )
            }

            state.purchaseStatus == SupporterPurchaseStatus.Purchased -> {
                Triple(
                    Icons.Filled.CheckCircle,
                    statusColors.success,
                    stringResource(R.string.supporter_pack_status_purchased),
                )
            }

            state.purchaseStatus == SupporterPurchaseStatus.Restored -> {
                Triple(
                    Icons.Filled.CheckCircle,
                    statusColors.success,
                    stringResource(R.string.supporter_pack_status_restored),
                )
            }

            state.purchaseStatus == SupporterPurchaseStatus.Cancelled -> {
                Triple(
                    Icons.Filled.Info,
                    statusColors.info,
                    stringResource(R.string.supporter_pack_status_cancelled),
                )
            }

            state.purchaseStatus == SupporterPurchaseStatus.NothingToRestore -> {
                Triple(
                    Icons.Filled.Info,
                    statusColors.info,
                    stringResource(R.string.supporter_pack_status_nothing_to_restore),
                )
            }

            state.purchaseStatus == SupporterPurchaseStatus.Revoked -> {
                Triple(
                    Icons.Filled.ErrorOutline,
                    statusColors.warning,
                    stringResource(R.string.supporter_pack_status_revoked),
                )
            }

            state.purchaseStatus is SupporterPurchaseStatus.AcknowledgmentPending -> {
                Triple(
                    Icons.Filled.ErrorOutline,
                    statusColors.warning,
                    stringResource(R.string.supporter_pack_status_ack_pending),
                )
            }

            state.purchaseStatus is SupporterPurchaseStatus.Error -> {
                Triple(
                    Icons.Filled.ErrorOutline,
                    statusColors.error,
                    billingFailureMessage(state.purchaseStatus.reason),
                )
            }

            state.access == SupporterAccess.RestoreRequired -> {
                Triple(
                    Icons.Filled.ErrorOutline,
                    statusColors.warning,
                    stringResource(R.string.supporter_pack_status_restore_required),
                )
            }

            state.availability is SupporterStoreAvailability.Unavailable && !state.isEntitled -> {
                Triple(
                    Icons.Filled.ErrorOutline,
                    statusColors.error,
                    billingFailureMessage(state.availability.reason),
                )
            }

            else -> {
                null
            }
        }

    banner ?: return

    val (icon, tint, message) = banner
    Spacer(modifier = Modifier.height(spacing.md))
    Surface(
        modifier =
            Modifier
                .fillMaxWidth()
                .semantics { liveRegion = LiveRegionMode.Polite },
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(spacing.md),
            horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun SupporterActionButtons(
    state: SupporterPackUiState,
    onBuy: () -> Unit,
    onRestore: () -> Unit,
    onRetry: () -> Unit,
    onOpenAppearance: () -> Unit,
) {
    val spacing = LocalSpacing.current

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        when {
            state.isEntitled -> {
                Button(
                    onClick = onOpenAppearance,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.supporter_pack_action_appearance))
                }
                OutlinedButton(
                    onClick = onRestore,
                    enabled = !state.isBusy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    if (state.purchaseStatus == SupporterPurchaseStatus.Restoring) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(spacing.sm))
                        Text(stringResource(R.string.supporter_pack_action_restoring))
                    } else {
                        Text(stringResource(R.string.supporter_pack_action_refresh))
                    }
                }
            }

            state.access == SupporterAccess.RestoreRequired -> {
                Button(
                    onClick = onRestore,
                    enabled = !state.isBusy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    if (state.purchaseStatus == SupporterPurchaseStatus.Restoring) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(spacing.sm))
                        Text(stringResource(R.string.supporter_pack_action_restoring))
                    } else {
                        Text(stringResource(R.string.supporter_pack_action_restore))
                    }
                }
            }

            state.isPendingPayment -> {
                Button(
                    onClick = {},
                    enabled = false,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.supporter_pack_buy_pending))
                }
                OutlinedButton(
                    onClick = onRestore,
                    enabled = !state.isBusy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    if (state.purchaseStatus == SupporterPurchaseStatus.Restoring) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(spacing.sm))
                        Text(stringResource(R.string.supporter_pack_action_restoring))
                    } else {
                        Text(stringResource(R.string.supporter_pack_action_check_status))
                    }
                }
            }

            state.availability is SupporterStoreAvailability.Unavailable -> {
                Button(
                    onClick = onRetry,
                    enabled = !state.isBusy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.supporter_pack_action_retry))
                }
                OutlinedButton(
                    onClick = onRestore,
                    enabled = !state.isBusy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.supporter_pack_action_restore))
                }
            }

            else -> {
                val buyLabel =
                    when {
                        state.purchaseStatus == SupporterPurchaseStatus.Launching -> {
                            stringResource(R.string.supporter_pack_buy_launching)
                        }

                        state.formattedPrice != null -> {
                            stringResource(R.string.supporter_pack_buy_with_price, state.formattedPrice!!)
                        }

                        state.availability is SupporterStoreAvailability.Checking -> {
                            stringResource(R.string.supporter_pack_buy_loading)
                        }

                        else -> {
                            stringResource(R.string.supporter_pack_buy_unavailable)
                        }
                    }

                Button(
                    onClick = onBuy,
                    enabled = state.canPurchase,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    if (state.purchaseStatus == SupporterPurchaseStatus.Launching ||
                        state.availability is SupporterStoreAvailability.Checking
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(spacing.sm))
                    }
                    Text(buyLabel)
                }

                OutlinedButton(
                    onClick = onRestore,
                    enabled = !state.isBusy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    if (state.purchaseStatus == SupporterPurchaseStatus.Restoring) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(spacing.sm))
                        Text(stringResource(R.string.supporter_pack_action_restoring))
                    } else {
                        Text(stringResource(R.string.supporter_pack_action_restore))
                    }
                }
            }
        }
    }
}

@Composable
private fun SupporterFeatureRow(
    icon: ImageVector,
    tint: Color,
    title: String,
    description: String,
) {
    val spacing = LocalSpacing.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(22.dp),
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun billingFailureMessage(kind: BillingFailureKind): String =
    when (kind) {
        BillingFailureKind.BillingUnavailable -> {
            stringResource(R.string.supporter_pack_error_billing_unavailable)
        }

        BillingFailureKind.ServiceUnavailable,
        BillingFailureKind.NetworkError,
        -> {
            stringResource(R.string.supporter_pack_error_network)
        }

        BillingFailureKind.ItemUnavailable -> {
            stringResource(R.string.supporter_pack_error_item_unavailable)
        }

        else -> {
            stringResource(R.string.supporter_pack_error_generic)
        }
    }

private tailrec fun Context.findHostActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findHostActivity()
        else -> null
    }
