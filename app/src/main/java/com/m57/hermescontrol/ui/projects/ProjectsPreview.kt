package com.m57.hermescontrol.ui.projects

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.data.model.ProjectFolder
import com.m57.hermescontrol.data.model.ProjectInfo
import com.m57.hermescontrol.data.model.SessionInfo
import com.m57.hermescontrol.theme.HermesControlTheme
import java.time.Instant

@Preview(name = "Light", widthDp = 360, heightDp = 760)
@Preview(name = "Dark", widthDp = 360, heightDp = 760, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Narrow large text", widthDp = 320, heightDp = 960, fontScale = 1.5f)
@Preview(name = "Narrow Arabic large text", widthDp = 320, heightDp = 960, fontScale = 1.5f, locale = "ar")
@Composable
private fun ProjectCardsChatsPreview() {
    val now = Instant.now().epochSecond.toDouble()
    val expandedProject =
        ProjectInfo(
            id = "p_coding",
            name = "Coding",
            color = "hsl(210 68% 58%)",
            folders = listOf(ProjectFolder(path = "/home/m57/Projects/hermes-mobile", isPrimary = true)),
        )
    val collapsedProject =
        ProjectInfo(
            id = "p_ha",
            name = "Home Assistant",
            description = "Automations and sensors",
            color = "hsl(150 68% 58%)",
            folders = emptyList(),
        )
    val sampleChats =
        listOf(
            SessionInfo(
                id = "s1",
                project_id = expandedProject.id,
                title = "Hermes Mobile App",
                last_active = now - 60,
            ),
            SessionInfo(
                id = "s2",
                project_id = expandedProject.id,
                title = "Stop LLM thinking output in Home Assistant Notifications",
                last_active = now - 7200,
            ),
            SessionInfo(id = "s3", project_id = expandedProject.id, title = null, last_active = now - 86400 * 3),
        )
    val snapshot = ProjectSessionsSnapshot(loaded = true, sessions = sampleChats, hasMore = true)

    HermesControlTheme {
        Surface {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ProjectCard(
                    project = expandedProject,
                    busy = false,
                    expanded = true,
                    chatCount = sampleChats.size,
                    chats = sampleChats,
                    sessionsSnapshot = snapshot,
                    onToggleChats = {},
                    onChatClick = {},
                    onRetryChats = {},
                    onLoadMoreChats = {},
                    onEdit = {},
                    onAddFolder = {},
                    onRemoveFolder = {},
                    onSetPrimary = {},
                    onArchive = {},
                    onDelete = {},
                )
                ProjectCard(
                    project = collapsedProject,
                    busy = false,
                    expanded = false,
                    chatCount = 4,
                    chats = emptyList(),
                    sessionsSnapshot = snapshot,
                    onToggleChats = {},
                    onChatClick = {},
                    onRetryChats = {},
                    onLoadMoreChats = {},
                    onEdit = {},
                    onAddFolder = {},
                    onRemoveFolder = {},
                    onSetPrimary = {},
                    onArchive = {},
                    onDelete = {},
                )
            }
        }
    }
}
