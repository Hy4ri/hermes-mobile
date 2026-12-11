package com.m57.hermescontrol.ui.chat.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.AgentDisplayName
import com.m57.hermescontrol.data.model.ProfileInfo

/**
 * Compact dropdown for the chat top bar that shows the active Hermes agent
 * (profile) and lets the user switch it without leaving the conversation.
 *
 * The trigger renders the resolved display name (custom name, server profile
 * name, or "Hermes" for the default profile). Selecting an entry invokes
 * [onSelect] with the raw profile name; the parent performs the actual switch
 * via [com.m57.hermescontrol.data.session.ProfileSwitchCoordinator.switchProfile].
 */
@Composable
fun AgentSwitcherDropdown(
    profiles: List<ProfileInfo>,
    activeProfileId: String,
    connectionProfileId: String?,
    isLoading: Boolean,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val label = stringResource(R.string.agent_switcher_label)
    val activeLabel = AgentDisplayName.resolve(connectionProfileId, activeProfileId)
    val noProfilesLabel = stringResource(R.string.agent_switcher_no_profiles)

    Box(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier
                    .clickable(
                        enabled = !isLoading,
                        onClickLabel = label,
                        role = Role.DropdownList,
                        onClick = { expanded = true },
                    )
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .testTag("agent_switcher_trigger"),
        ) {
            Text(
                text = activeLabel,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
            )
            Icon(
                imageVector = Icons.Filled.ArrowDropDown,
                contentDescription = label,
            )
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
                            onSelect(profile.name)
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
