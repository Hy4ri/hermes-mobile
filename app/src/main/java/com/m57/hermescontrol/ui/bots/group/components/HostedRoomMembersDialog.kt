package com.m57.hermescontrol.ui.bots.group.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.AlertDialog
import com.m57.hermescontrol.data.model.ProfileInfo
import com.m57.hermescontrol.data.ws.HostedRoom
import com.m57.hermescontrol.data.ws.HostedRoomMember
import com.m57.hermescontrol.data.ws.contract.HostedRoomMemberInput
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.LocalSpacing
import com.m57.hermescontrol.theme.ThemePreference
import com.m57.hermescontrol.ui.bots.group.HOSTED_ROOM_MAX_MEMBERS
import com.m57.hermescontrol.ui.bots.group.HOSTED_ROOM_MIN_MEMBERS
import com.m57.hermescontrol.ui.bots.group.HostedMemberCandidate
import com.m57.hermescontrol.ui.bots.group.HostedMembersError
import com.m57.hermescontrol.ui.bots.group.HostedMembersErrorKind
import com.m57.hermescontrol.ui.bots.group.buildHostedMemberCandidates
import com.m57.hermescontrol.ui.bots.group.canonicalKey
import com.m57.hermescontrol.ui.bots.group.validateHostedMembersDraft
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import com.m57.hermescontrol.ui.common.ExpressiveButton as Button
import com.m57.hermescontrol.ui.common.ExpressiveLinearProgressIndicator as LinearProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

/** Mount once per editor opening, after a fresh groups.state and profiles load. */
@Composable
internal fun HostedRoomMembersDialog(
    room: HostedRoom?,
    leadMemberId: String?,
    profiles: List<ProfileInfo>,
    seatableProfiles: Set<String>?,
    profilesLoadFailed: Boolean,
    loading: Boolean,
    saving: Boolean,
    error: HostedMembersError?,
    loadError: String?,
    roomBusy: Boolean,
    onDismiss: () -> Unit,
    onReload: () -> Unit,
    onSave: (expectedRevision: Int, members: List<HostedRoomMemberInput>, retry: Boolean) -> Unit,
) {
    val spacing = LocalSpacing.current
    var query by remember { mutableStateOf("") }
    val roomSeedKey = room?.let { "${it.roomId}:${it.revision}" }
    var selectedKeys by remember(roomSeedKey) {
        mutableStateOf(
            room
                ?.members
                .orEmpty()
                .map(HostedRoomMember::canonicalKey)
                .filter(String::isNotEmpty)
                .toSet(),
        )
    }
    var pickedSnapshots by remember(roomSeedKey) {
        mutableStateOf<Map<String, HostedMemberCandidate>>(emptyMap())
    }

    val built =
        if (room != null) {
            buildHostedMemberCandidates(
                room = room,
                leadMemberId = leadMemberId,
                profiles = profiles,
                seatableProfiles = seatableProfiles,
                selectedKeys = selectedKeys,
                pickedSnapshots = pickedSnapshots,
            )
        } else {
            null
        }

    val validation =
        if (room != null && built != null) {
            validateHostedMembersDraft(
                room = room,
                candidates = built.candidates,
                selectedKeys = selectedKeys,
                roomBusy = roomBusy,
                saving = saving,
            )
        } else {
            null
        }

    val normalizedQuery = query.trim().lowercase()
    val visibleEntries =
        if (built != null) {
            (built.candidates.values + built.conflicts).filter { entry ->
                normalizedQuery.isEmpty() ||
                    entry.label.lowercase().contains(normalizedQuery) ||
                    "@${entry.handle.lowercase()}".contains(normalizedQuery)
            }
        } else {
            emptyList()
        }

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(stringResource(R.string.hosted_members_manage)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                when {
                    loading -> {
                        Text(
                            stringResource(R.string.hosted_members_loading),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }

                    room == null -> {
                        Text(
                            loadError ?: stringResource(R.string.hosted_members_load_failed),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }

                    else -> {
                        Text(
                            stringResource(
                                R.string.hosted_members_description,
                                HOSTED_ROOM_MIN_MEMBERS,
                                HOSTED_ROOM_MAX_MEMBERS,
                                room.name,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        if (roomBusy) {
                            Text(
                                stringResource(R.string.hosted_members_busy),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            )
                        }

                        if (profilesLoadFailed) {
                            Text(
                                stringResource(R.string.hosted_members_profiles_partial),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }

                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = { Text(stringResource(R.string.hosted_members_search_placeholder)) },
                            singleLine = true,
                            enabled = !saving,
                            modifier = Modifier.fillMaxWidth(),
                        )

                        val selectedCount = validation?.selectedMembers?.size ?: 0
                        Text(
                            stringResource(
                                R.string.hosted_members_count,
                                selectedCount,
                                HOSTED_ROOM_MAX_MEMBERS,
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        Column(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 260.dp)
                                    .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(spacing.xs),
                        ) {
                            if (visibleEntries.isEmpty()) {
                                Text(
                                    stringResource(R.string.hosted_members_no_matches),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = spacing.xs),
                                )
                            } else {
                                visibleEntries.forEach { entry ->
                                    val checked = !entry.isConflict && entry.key in selectedKeys
                                    val atCap = selectedCount >= HOSTED_ROOM_MAX_MEMBERS
                                    val toggleable =
                                        !saving &&
                                            !entry.isConflict &&
                                            !entry.isLocked &&
                                            (checked || !atCap)
                                    MemberCandidateRow(
                                        entry = entry,
                                        checked = checked,
                                        enabled = toggleable,
                                        onToggle = {
                                            if (checked) {
                                                selectedKeys = selectedKeys - entry.key
                                                pickedSnapshots = pickedSnapshots - entry.key
                                            } else {
                                                selectedKeys = selectedKeys + entry.key
                                                pickedSnapshots = pickedSnapshots + (entry.key to entry)
                                            }
                                        },
                                    )
                                }
                            }
                        }

                        if (validation?.hasUnavailable == true) {
                            Text(
                                stringResource(R.string.hosted_members_unavailable_blocker),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        } else if (validation?.belowMin == true) {
                            Text(
                                stringResource(R.string.hosted_members_min_error, HOSTED_ROOM_MIN_MEMBERS),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        } else if (validation?.aboveMax == true) {
                            Text(
                                stringResource(R.string.hosted_members_max_error, HOSTED_ROOM_MAX_MEMBERS),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }

                        if (saving) {
                            Text(
                                stringResource(R.string.hosted_members_saving),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }

                        error?.let { membersErr ->
                            val displayError =
                                when (membersErr.kind) {
                                    HostedMembersErrorKind.BUSY -> stringResource(R.string.hosted_members_busy)
                                    HostedMembersErrorKind.CONFLICT -> stringResource(R.string.hosted_members_conflict)
                                    else -> membersErr.message
                                }
                            Text(
                                displayError,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            when {
                room == null && !loading -> {
                    Button(onClick = onReload) {
                        Text(stringResource(R.string.action_retry))
                    }
                }

                error?.kind == HostedMembersErrorKind.CONFLICT && !saving -> {
                    Button(onClick = onReload) {
                        Text(stringResource(R.string.hosted_members_reload))
                    }
                }

                room != null && validation != null -> {
                    val rev = room.revision
                    Button(
                        onClick = {
                            if (rev != null) {
                                onSave(
                                    rev,
                                    validation.selectedMembers.map(HostedRoomMember::toInput),
                                    error?.retryableWithSameEventId == true,
                                )
                            }
                        },
                        enabled = validation.canSave,
                    ) {
                        Text(
                            stringResource(
                                if (error?.retryableWithSameEventId == true) {
                                    R.string.action_retry
                                } else {
                                    R.string.hosted_members_save
                                },
                            ),
                        )
                    }
                }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.xs)) {
                if (profilesLoadFailed && room != null && !saving) {
                    TextButton(onClick = onReload) {
                        Text(stringResource(R.string.action_retry))
                    }
                }
                TextButton(onClick = onDismiss, enabled = !saving) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        },
    )
}

@Composable
private fun MemberCandidateRow(
    entry: HostedMemberCandidate,
    checked: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    val spacing = LocalSpacing.current
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(enabled = enabled, onClick = onToggle)
                .padding(vertical = spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = if (enabled) ({ onToggle() }) else null,
            enabled = enabled,
        )
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                Text(
                    entry.label,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color =
                        if (entry.isConflict) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                )
                if (entry.isLead) {
                    MemberLockBadge(stringResource(R.string.hosted_members_lead_locked))
                }
                if (entry.isPeer) {
                    MemberLockBadge(stringResource(R.string.hosted_members_peer_locked))
                }
            }
            Text(
                "@${entry.handle}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (entry.isUnavailable) {
                Text(
                    stringResource(R.string.hosted_members_unavailable),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            } else if (entry.isConflict) {
                Text(
                    stringResource(R.string.hosted_members_handle_conflict),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun MemberLockBadge(label: String) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.extraSmall,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Preview(name = "Manage members", widthDp = 360, heightDp = 640, showBackground = true)
@Composable
private fun HostedRoomMembersDialogPreview() {
    HermesControlTheme(themePreference = ThemePreference.DARK) {
        Surface(color = MaterialTheme.colorScheme.background) {
            HostedRoomMembersDialog(
                room =
                    HostedRoom(
                        roomId = "room-1",
                        name = "Release team",
                        revision = 3,
                        members =
                            listOf(
                                HostedRoomMember(
                                    memberId = "alpha",
                                    profile = "alpha",
                                    handle = "alpha",
                                    displayName = "Alpha",
                                ),
                                HostedRoomMember(
                                    memberId = "peer-beta",
                                    profile = "beta",
                                    handle = "beta-remote",
                                    displayName = "Beta Remote",
                                    target = buildJsonObject { put("kind", "peer") },
                                ),
                            ),
                    ),
                leadMemberId = "alpha",
                profiles =
                    listOf(
                        ProfileInfo(name = "alpha", display_name = "Alpha"),
                        ProfileInfo(name = "gamma", display_name = "Gamma"),
                    ),
                seatableProfiles = setOf("alpha", "gamma"),
                profilesLoadFailed = false,
                loading = false,
                saving = false,
                error = null,
                loadError = null,
                roomBusy = false,
                onDismiss = {},
                onReload = {},
                onSave = { _, _, _ -> },
            )
        }
    }
}
