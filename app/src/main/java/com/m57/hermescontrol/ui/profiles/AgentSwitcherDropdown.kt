package com.m57.hermescontrol.ui.profiles

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
internal fun AgentSwitcherMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    profiles: List<ProfileInfo>,
    activeProfileId: String,
    connectionProfileId: String?,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = stringResource(R.string.agent_switcher_label)
    val noProfilesLabel = stringResource(R.string.agent_switcher_no_profiles)
    val avatars =
        remember(profiles) {
            profiles.associateBy({ it.name }, { it.displayAvatarMeta })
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
        Column(modifier = Modifier.width(320.dp)) {
            Box {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 2.dp),
                ) {
                    BotAvatar(
                        name = "coder",
                        avatar = previewProfiles()[1].botMeta()?.avatar?.copy(shape = "circle"),
                        size = 40.dp,
                        showPresence = false,
                        contentDescription = null,
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "coder",
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isLoading) {
                        ExpressiveCircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.KeyboardArrowDown,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        modifier =
                            Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
                    )
                }
                AgentSwitcherMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false },
                    profiles = previewProfiles(),
                    activeProfileId = "coder",
                    connectionProfileId = null,
                    onSelect = {},
                )
            }
            Text(
                text = stringResource(R.string.nav_drawer_subtitle),
                modifier = Modifier.padding(start = 16.dp, bottom = 8.dp, end = 16.dp),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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
