package com.m57.hermescontrol.ui.sessions

import com.m57.hermescontrol.data.model.ProjectFolder
import com.m57.hermescontrol.data.model.ProjectInfo
import com.m57.hermescontrol.data.model.SessionInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SessionProjectTest {
    private fun session(
        cwd: String? = null,
        repoRoot: String? = null,
        projectId: String? = null,
    ) = SessionInfo(id = "s", cwd = cwd, git_repo_root = repoRoot, project_id = projectId)

    private fun project(
        name: String,
        vararg folders: String,
        color: String? = null,
        archived: Boolean = false,
    ) = ProjectInfo(
        id = "p_$name",
        name = name,
        color = color,
        archived = archived,
        folders = folders.map { ProjectFolder(path = it) },
    )

    @Test
    fun `explicit project owns a cwd under its folder`() {
        val projects = listOf(project("App", "/srv/app", color = "hsl(1 2% 3%)"))

        assertEquals(
            SessionProject(label = "App", color = "hsl(1 2% 3%)", id = "p_App"),
            resolveSessionProject(session(cwd = "/srv/app/src"), projects),
        )
    }

    @Test
    fun `explicit project matches on the repo root when the cwd sits outside`() {
        val projects = listOf(project("App", "/srv/app"))

        assertEquals(
            "App",
            resolveSessionProject(session(cwd = "/tmp/worktree", repoRoot = "/srv/app"), projects)?.label,
        )
    }

    @Test
    fun `deepest folder wins for nested projects`() {
        val projects = listOf(project("Mono", "/srv/mono"), project("Web", "/srv/mono/web"))

        assertEquals("Web", resolveSessionProject(session(cwd = "/srv/mono/web/src"), projects)?.label)
    }

    @Test
    fun `archived projects are skipped`() {
        val projects = listOf(project("Root", "/root", archived = true))

        assertEquals("notes", resolveSessionProject(session(cwd = "/root/notes"), projects)?.label)
    }

    @Test
    fun `sibling directory with a shared prefix is not under the folder`() {
        val projects = listOf(project("Foo", "/root/foo"))

        assertEquals("foobar", resolveSessionProject(session(cwd = "/root/foobar"), projects)?.label)
    }

    @Test
    fun `trailing slashes do not break folder matching`() {
        val projects = listOf(project("App", "/srv/app/"))

        assertEquals("App", resolveSessionProject(session(cwd = "/srv/app/"), projects)?.label)
    }

    @Test
    fun `unowned git session names its repo root`() {
        assertEquals(
            SessionProject(label = "hermes-agent", color = null),
            resolveSessionProject(
                session(cwd = "/code/hermes-agent/tools", repoRoot = "/code/hermes-agent"),
                emptyList(),
            ),
        )
    }

    @Test
    fun `worktree outside its repo still names the repo`() {
        assertEquals(
            "hermes-agent",
            resolveSessionProject(session(cwd = "/code/wt-123", repoRoot = "/code/hermes-agent"), emptyList())?.label,
        )
    }

    @Test
    fun `repo root only session names the root`() {
        assertEquals("app", resolveSessionProject(session(repoRoot = "/srv/app"), emptyList())?.label)
    }

    @Test
    fun `non git session names its cwd leaf`() {
        assertEquals("scratch", resolveSessionProject(session(cwd = "/home/me/scratch"), emptyList())?.label)
    }

    @Test
    fun `windows paths match regardless of casing and separators`() {
        val projects = listOf(project("Win", "C:\\Work\\App"))

        assertEquals("Win", resolveSessionProject(session(cwd = "c:/work/app/src"), projects)?.label)
        assertEquals("Win", resolveSessionProject(session(cwd = "C:\\WORK\\APP"), projects)?.label)
    }

    @Test
    fun `unc paths match regardless of casing`() {
        val projects = listOf(project("Share", "\\\\Server\\Repos\\App"))

        assertEquals("Share", resolveSessionProject(session(cwd = "//server/repos/app/lib"), projects)?.label)
    }

    @Test
    fun `posix paths stay case sensitive`() {
        val projects = listOf(project("App", "/srv/App"))

        assertEquals("app", resolveSessionProject(session(cwd = "/srv/app"), projects)?.label)
    }

    @Test
    fun `labels keep the recorded spelling`() {
        assertEquals("MyRepo", resolveSessionProject(session(cwd = "C:\\Code\\MyRepo"), emptyList())?.label)
    }

    @Test
    fun `repeated separators do not break matching`() {
        val projects = listOf(project("App", "/srv/app"))

        assertEquals("App", resolveSessionProject(session(cwd = "/srv//app///src"), projects)?.label)
    }

    @Test
    fun `session without a workspace has no project`() {
        assertNull(resolveSessionProject(session(), listOf(project("App", "/srv/app"))))
        assertNull(resolveSessionProject(session(cwd = "  ", repoRoot = ""), emptyList()))
    }

    @Test
    fun `blank explicit name falls back to the folder leaf`() {
        val projects = listOf(project(" ", "/srv/app"))

        assertEquals("app", resolveSessionProject(session(cwd = "/srv/app"), projects)?.label)
    }

    @Test
    fun `explicit project id wins over foreign cwd and supports folderless projects`() {
        val folderless = ProjectInfo(id = "p_notes", name = "Notes", color = "#10B981")
        val projects = listOf(project("App", "/srv/app"), folderless)

        assertEquals(
            SessionProject(label = "Notes", color = "#10B981", id = "p_notes"),
            resolveSessionProject(session(cwd = "/srv/app/src", projectId = "p_notes"), projects),
        )
    }

    @Test
    fun `explicit empty project id detaches and bypasses folder and auto buckets`() {
        val projects = listOf(project("App", "/srv/app"))

        assertNull(
            resolveSessionProject(
                session(cwd = "/srv/app/src", repoRoot = "/srv/app", projectId = ""),
                projects,
            ),
        )
    }

    @Test
    fun `archived or unknown explicit project id falls back to folder inference`() {
        val projects =
            listOf(
                project("Old", archived = true),
                project("App", "/srv/app"),
            )

        assertEquals(
            "App",
            resolveSessionProject(session(cwd = "/srv/app/src", projectId = "p_Old"), projects)?.label,
        )
        assertEquals(
            "App",
            resolveSessionProject(session(cwd = "/srv/app/src", projectId = "missing"), projects)?.label,
        )
    }

    @Test
    fun `resolvedProjectId and sessionsForProject honor tri-state membership including archived cards`() {
        val folderless = project("Coding", color = "hsl(210 68% 58%)")
        val archived = project("Old", "/srv/old", archived = true)
        val app = project("App", "/srv/app")
        val projects = listOf(folderless, archived, app)

        val explicit = SessionInfo(id = "s_explicit", project_id = folderless.id, cwd = "/srv/app/src")
        val detached = SessionInfo(id = "s_detached", project_id = "", cwd = "/srv/app/src", git_repo_root = "/srv/app")
        val archivedChat = SessionInfo(id = "s_archived", project_id = archived.id, cwd = "/srv/app/src")
        val orphan = SessionInfo(id = "s_orphan", project_id = "p_deleted", cwd = "/srv/app/src")
        val all = listOf(explicit, detached, archivedChat, orphan)

        assertEquals(folderless.id, resolvedProjectId(explicit, projects))
        assertNull(resolvedProjectId(detached, projects))
        assertEquals(archived.id, resolvedProjectId(archivedChat, projects))
        assertEquals(app.id, resolvedProjectId(orphan, projects))

        assertEquals(listOf("s_explicit"), sessionsForProject(all, projects, folderless.id).map { it.id })
        assertEquals(listOf("s_archived"), sessionsForProject(all, projects, archived.id).map { it.id })
        assertEquals(listOf("s_orphan"), sessionsForProject(all, projects, app.id).map { it.id })
    }
}
