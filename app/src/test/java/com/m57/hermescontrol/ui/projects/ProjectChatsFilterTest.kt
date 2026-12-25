package com.m57.hermescontrol.ui.projects

import com.m57.hermescontrol.data.model.ProjectFolder
import com.m57.hermescontrol.data.model.ProjectInfo
import com.m57.hermescontrol.data.model.SessionInfo
import com.m57.hermescontrol.ui.sessions.sessionsForProject
import org.junit.Assert.assertEquals
import org.junit.Test

/** The Projects card chat list keeps exactly the sessions History groups under that project. */
class ProjectChatsFilterTest {
    private val alpha = ProjectInfo(id = "p1", name = "Alpha", folders = listOf(ProjectFolder(path = "/home/me/alpha")))
    private val beta = ProjectInfo(id = "p2", name = "Beta", folders = listOf(ProjectFolder(path = "/home/me/beta")))
    private val projects = listOf(alpha, beta)

    @Test
    fun keepsOnlySessionsUnderTheProjectFolder() {
        val sessions =
            listOf(
                SessionInfo(id = "s1", cwd = "/home/me/alpha/src"),
                SessionInfo(id = "s2", cwd = "/home/me/beta"),
                SessionInfo(id = "s3", cwd = "/home/other"),
            )
        assertEquals(listOf("s1"), sessionsForProject(sessions, projects, "p1").map { it.id })
        assertEquals(listOf("s2"), sessionsForProject(sessions, projects, "p2").map { it.id })
    }

    @Test
    fun repoRootUnderProjectFolderMatches() {
        val sessions = listOf(SessionInfo(id = "s1", cwd = "/elsewhere", git_repo_root = "/home/me/alpha"))
        assertEquals(listOf("s1"), sessionsForProject(sessions, projects, "p1").map { it.id })
    }

    @Test
    fun recordedProjectIdMatchesWithoutFolders() {
        val folderless = ProjectInfo(id = "p3", name = "Gamma")
        val sessions = listOf(SessionInfo(id = "s1", project_id = "p3"))
        assertEquals(listOf("s1"), sessionsForProject(sessions, listOf(folderless), "p3").map { it.id })
    }

    @Test
    fun recordedProjectIdWinsOverForeignCwd() {
        val sessions = listOf(SessionInfo(id = "s1", cwd = "/home/other", project_id = "p1"))
        assertEquals(listOf("s1"), sessionsForProject(sessions, projects, "p1").map { it.id })
    }

    @Test
    fun sessionsWithoutWorkspaceNeverMatch() {
        val sessions = listOf(SessionInfo(id = "s1"))
        assertEquals(emptyList<String>(), sessionsForProject(sessions, projects, "p1").map { it.id })
    }
}
