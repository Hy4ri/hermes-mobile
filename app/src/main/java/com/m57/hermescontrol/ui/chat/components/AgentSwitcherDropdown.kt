package com.m57.hermescontrol.ui.chat.components

import android.content.res.Configuration
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.DropdownMenu
import com.m57.hermescontrol.data.local.AgentDisplayName
import com.m57.hermescontrol.data.model.ProfileInfo
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.ui.common.BotAvatar
import com.m57.hermescontrol.ui.common.ExpressiveCircularProgressIndicator
import com.m57.hermescontrol.ui.common.HermesIconButton
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Compact dropdown for the chat top bar that shows the active Hermes agent
 * (profile) and lets the user switch it without leaving the conversation.
 *
 * The trigger renders the active agent's avatar (from its profile meta, forced
 * to a circle) next to the resolved display name (custom name, server profile
 * name, or "Hermes" for the default profile) and a dropdown chevron that
 * becomes a spinner while a switch or load is in flight. Selecting an entry
 * invokes [onSelect] with the raw profile name; the parent performs the actual
 * switch via [com.m57.hermescontrol.data.session.ProfileSwitchCoordinator.switchProfile].
 * Selecting the already-active agent only closes the menu.
 */
@Composable
fun AgentSwitcherDropdown(
    profiles: List<ProfileInfo>,
    activeProfileId: String,
    connectionProfileId: String?,
    isLoading: Boolean,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    initiallyExpanded: Boolean = false,
) {
    var expanded by remember { mutableStateOf(initiallyExpanded) }
    val label = stringResource(R.string.agent_switcher_label)
    val noProfilesLabel = stringResource(R.string.agent_switcher_no_profiles)
    val activeLabel = AgentDisplayName.resolve(connectionProfileId, activeProfileId)
    val activeProfile = profiles.firstOrNull { it.name == activeProfileId }
    val activeAvatar =
        remember(activeProfile) {
            activeProfile?.botMeta()?.avatar?.copy(shape = "circle")
        }
    val avatars =
        remember(profiles) {
            profiles.associateBy({ it.name }, { it.botMeta()?.avatar })
        }

    Box(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier =
                Modifier
                    .heightIn(min = 48.dp)
                    .clickable(
                        enabled = !isLoading,
                        onClickLabel = label,
                        role = Role.DropdownList,
                        onClick = { expanded = true },
                    ).padding(horizontal = 4.dp)
                    .testTag("agent_switcher_trigger"),
        ) {
            BotAvatar(
                name = activeLabel,
                avatar = activeAvatar,
                size = 28.dp,
                showPresence = false,
                contentDescription = null,
            )
            Text(
                text = activeLabel,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 96.dp),
            )
            if (isLoading) {
                ExpressiveCircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.ArrowDropDown,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            if (profiles.isEmpty()) {
                DropdownMenuItem(
                    text = { Text(noProfilesLabel) },
                    onClick = {},
                    enabled = false,
                )
            } else {
                profiles.forEach { profile ->
                    val itemLabel = AgentDisplayName.resolve(connectionProfileId, profile.name)
                    val isActive = profile.name == activeProfileId
                    DropdownMenuItem(
                        text = { Text(itemLabel, maxLines = 1) },
                        onClick = {
                            expanded = false
                            if (!isActive) onSelect(profile.name)
                        },
                        leadingIcon = {
                            BotAvatar(
                                name = itemLabel,
                                avatar = avatars[profile.name],
                                size = 32.dp,
                                showPresence = false,
                                contentDescription = null,
                            )
                        },
                        trailingIcon = {
                            if (isActive) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                )
                            }
                        },
                        modifier = Modifier.testTag("agent_switcher_item_${profile.name}"),
                    )
                }
            }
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
private fun AgentSwitcherPreviewBar(
    isLoading: Boolean = false,
    initiallyExpanded: Boolean = false,
) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            ) {
                HermesIconButton(
                    imageVector = Icons.Filled.Menu,
                    label = "Menu",
                    onClick = {},
                )
                Box(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Fix the failing build",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                    )
                }
                AgentSwitcherDropdown(
                    profiles = previewProfiles(),
                    activeProfileId = "coder",
                    connectionProfileId = null,
                    isLoading = isLoading,
                    onSelect = {},
                    initiallyExpanded = initiallyExpanded,
                )
                HermesIconButton(
                    imageVector = Icons.Filled.Add,
                    label = "New chat",
                    onClick = {},
                )
                HermesIconButton(
                    imageVector = Icons.Filled.MoreVert,
                    label = "More options",
                    onClick = {},
                )
            }
            Text(
                text = "Chat messages appear below the top bar...",
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

@Preview(name = "Light", widthDp = 360)
@Composable
private fun AgentSwitcherDropdownLightPreview() {
    HermesControlTheme {
        AgentSwitcherPreviewBar()
    }
}

@Preview(name = "Dark", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun AgentSwitcherDropdownDarkPreview() {
    HermesControlTheme {
        AgentSwitcherPreviewBar()
    }
}

@Preview(name = "Loading", widthDp = 360)
@Composable
private fun AgentSwitcherDropdownLoadingPreview() {
    HermesControlTheme {
        AgentSwitcherPreviewBar(isLoading = true)
    }
}

@Preview(name = "Expanded light", widthDp = 360, heightDp = 640)
@Composable
private fun AgentSwitcherDropdownExpandedLightPreview() {
    HermesControlTheme {
        AgentSwitcherPreviewBar(initiallyExpanded = true)
    }
}

@Preview(name = "Expanded dark", widthDp = 360, heightDp = 640, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun AgentSwitcherDropdownExpandedDarkPreview() {
    HermesControlTheme {
        AgentSwitcherPreviewBar(initiallyExpanded = true)
    }
}
