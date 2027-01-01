package com.m57.hermescontrol.ui.profiles

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.NonRestartableComposable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.DropdownMenu
import com.m57.hermescontrol.data.local.AgentDisplayName
import com.m57.hermescontrol.data.local.BotLocalAvatarStore
import com.m57.hermescontrol.data.model.BotAvatarMeta
import com.m57.hermescontrol.data.model.ProfileInfo
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.ui.common.BotAvatar
import com.m57.hermescontrol.ui.common.ExpressiveCircularProgressIndicator
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Popup menu for switching the active Hermes agent (profile), opened from the
 * navigation drawer header. Mirrors the Profiles tab's switch behavior: the
 * active agent carries a check and a semibold label, selecting another agent
 * invokes [onSelect] with the raw profile name (the caller switches via
 * [com.m57.hermescontrol.data.session.ProfileSwitchCoordinator.switchProfile]),
 * and selecting the already-active agent only closes the menu. Each row shows
 * the agent's handle when its display name differs from the profile name,
 * otherwise its description.
 */
@Composable
@NonRestartableComposable
internal fun DrawerAgentHeader(
    agentName: String,
    avatar: BotAvatarMeta?,
    statusColor: Color,
    statusText: String,
    canSwitchAgent: Boolean,
    isLoading: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailingActions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = 58.dp),
    ) {
        DrawerAgentIdentity(
            agentName = agentName,
            avatar = avatar,
            statusColor = statusColor,
            statusText = statusText,
            canSwitchAgent = canSwitchAgent,
            isLoading = isLoading,
            onClick = onClick,
            onLongClick = onLongClick,
            modifier = Modifier.weight(1f),
        )
        trailingActions()
    }
}

/**
 * The name and status the header shows. Not restartable: the restart-group for this many parameters makes the Kotlin
 * JVM backend run out of memory in FixStack under the 2g compile heap.
 */
@Composable
@NonRestartableComposable
private fun DrawerAgentIdentity(
    agentName: String,
    avatar: BotAvatarMeta?,
    statusColor: Color,
    statusText: String,
    canSwitchAgent: Boolean,
    isLoading: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                .heightIn(min = 58.dp)
                .combinedClickable(
                    enabled = true,
                    onClick = { if (canSwitchAgent) onClick() },
                    onClickLabel = if (canSwitchAgent) stringResource(R.string.agent_switcher_label) else null,
                    onLongClick = onLongClick,
                    onLongClickLabel = stringResource(R.string.agent_name_title),
                ).testTag("drawer_agent_name")
                .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
    ) {
        BotAvatar(
            name = agentName,
            avatar = avatar,
            size = 38.dp,
            showPresence = false,
            contentDescription = null,
        )
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            DrawerAgentTitle(agentName = agentName, canSwitchAgent = canSwitchAgent, isLoading = isLoading)
            DrawerAgentStatus(statusColor = statusColor, statusText = statusText)
        }
    }
}

@Composable
@NonRestartableComposable
private fun DrawerAgentTitle(
    agentName: String,
    canSwitchAgent: Boolean,
    isLoading: Boolean,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = agentName,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (canSwitchAgent) {
            Spacer(modifier = Modifier.width(4.dp))
            if (isLoading) {
                ExpressiveCircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.KeyboardArrowDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
@NonRestartableComposable
private fun DrawerAgentStatus(
    statusColor: Color,
    statusText: String,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier =
                Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(statusColor),
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = statusText,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
@NonRestartableComposable
internal fun AgentSwitcherMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    profiles: List<ProfileInfo>,
    activeProfileId: String,
    connectionProfileId: String?,
    onSelect: (String) -> Unit,
    onManageProfiles: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val label = stringResource(R.string.agent_switcher_label)
    val noProfilesLabel = stringResource(R.string.agent_switcher_no_profiles)
    val localAvatars by BotLocalAvatarStore.avatars.collectAsState()
    val avatars =
        remember(profiles, localAvatars, connectionProfileId) {
            profiles.associateBy(
                { it.name },
                {
                    BotLocalAvatarStore.withLocalAvatar(
                        it.displayAvatarMeta,
                        BotLocalAvatarStore.resolve(connectionProfileId, it.name, localAvatars),
                    )
                },
            )
        }

    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier.width(280.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 10.dp),
        )
        HorizontalDivider(modifier = Modifier.padding(horizontal = 12.dp))
        if (profiles.isEmpty()) {
            DropdownMenuItem(
                text = { Text(noProfilesLabel) },
                onClick = {},
                enabled = false,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            )
        } else {
            profiles.forEach { profile ->
                val itemLabel = AgentDisplayName.resolve(connectionProfileId, profile.name)
                val isActive = profile.name == activeProfileId
                val secondary =
                    when {
                        itemLabel != profile.name -> "@${profile.name}"
                        profile.effectiveDescription.isNotBlank() -> profile.effectiveDescription
                        else -> null
                    }
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(
                                text = itemLabel,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (secondary != null) {
                                Text(
                                    text = secondary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    },
                    onClick = {
                        onDismissRequest()
                        if (!isActive) onSelect(profile.name)
                    },
                    leadingIcon = {
                        BotAvatar(
                            name = itemLabel,
                            avatar = avatars[profile.name],
                            size = 36.dp,
                            showPresence = false,
                            contentDescription = null,
                        )
                    },
                    trailingIcon = {
                        if (isActive) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier =
                        Modifier
                            .testTag("agent_switcher_item_${profile.name}")
                            .semantics { selected = isActive },
                )
            }
        }
        if (onManageProfiles != null) {
            HorizontalDivider(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
            DropdownMenuItem(
                text = {
                    Text(
                        text = stringResource(R.string.nav_drawer_manage_profiles),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.AccountCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                },
                trailingIcon = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                },
                onClick = {
                    onDismissRequest()
                    onManageProfiles()
                },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier.testTag("agent_switcher_manage_profiles"),
            )
        }
    }
}

private fun previewProfiles(): List<ProfileInfo> =
    listOf(
        ProfileInfo(name = "default"),
        ProfileInfo(
            name = "coder",
            ui_meta =
                mapOf(
                    "hermes-bots" to
                        JsonObject(
                            mapOf(
                                "description" to JsonPrimitive("Writes and reviews code"),
                                "avatar" to
                                    JsonObject(
                                        mapOf(
                                            "shape" to JsonPrimitive("circle"),
                                            "color" to JsonPrimitive("#6C5CE7"),
                                            "icon" to JsonPrimitive("code"),
                                        ),
                                    ),
                            ),
                        ),
                ),
        ),
        ProfileInfo(
            name = "research-agent",
            ui_meta =
                mapOf(
                    "hermes-bots" to
                        JsonObject(
                            mapOf(
                                "description" to JsonPrimitive("Deep research, reading, and long-form synthesis"),
                                "avatar" to
                                    JsonObject(
                                        mapOf(
                                            "shape" to JsonPrimitive("circle"),
                                            "color" to JsonPrimitive("#00A896"),
                                            "icon" to JsonPrimitive("psychology"),
                                        ),
                                    ),
                            ),
                        ),
                ),
        ),
    )

@Composable
private fun DrawerAgentSwitcherPreviewBar(
    isLoading: Boolean = false,
    initiallyExpanded: Boolean = false,
) {
    var expanded by remember { mutableStateOf(initiallyExpanded) }
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(modifier = Modifier.width(272.dp)) {
            Box {
                DrawerAgentHeader(
                    agentName = "coder",
                    avatar = previewProfiles()[1].botMeta()?.avatar?.copy(shape = "circle"),
                    statusColor = MaterialTheme.colorScheme.primary,
                    statusText = "Connected · @coder",
                    canSwitchAgent = true,
                    isLoading = isLoading,
                    onClick = { expanded = true },
                    onLongClick = {},
                )
                AgentSwitcherMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false },
                    profiles = previewProfiles(),
                    activeProfileId = "coder",
                    connectionProfileId = null,
                    onSelect = {},
                    onManageProfiles = {},
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(
                text = "Drawer destinations appear below the header...",
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

@Preview(name = "Light", widthDp = 360)
@Composable
private fun AgentSwitcherMenuLightPreview() {
    HermesControlTheme {
        DrawerAgentSwitcherPreviewBar()
    }
}

@Preview(name = "Dark", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun AgentSwitcherMenuDarkPreview() {
    HermesControlTheme {
        DrawerAgentSwitcherPreviewBar()
    }
}

@Preview(name = "Loading", widthDp = 360)
@Composable
private fun AgentSwitcherMenuLoadingPreview() {
    HermesControlTheme {
        DrawerAgentSwitcherPreviewBar(isLoading = true)
    }
}

@Preview(name = "Expanded light", widthDp = 360, heightDp = 640)
@Composable
private fun AgentSwitcherMenuExpandedLightPreview() {
    HermesControlTheme {
        DrawerAgentSwitcherPreviewBar(initiallyExpanded = true)
    }
}

@Preview(name = "Expanded dark", widthDp = 360, heightDp = 640, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun AgentSwitcherMenuExpandedDarkPreview() {
    HermesControlTheme {
        DrawerAgentSwitcherPreviewBar(initiallyExpanded = true)
    }
}
