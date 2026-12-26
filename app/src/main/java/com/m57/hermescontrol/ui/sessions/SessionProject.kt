package com.m57.hermescontrol.ui.sessions

import com.m57.hermescontrol.data.model.ProjectInfo
import com.m57.hermescontrol.data.model.SessionInfo
import com.m57.hermescontrol.data.model.SessionTreeItem

/** The workspace a history row belongs to: a display label plus the project's own color, if any. */
data class SessionProject(
    val label: String,
    val color: String? = null,
    // The matched named project's id; null for auto projects derived from a path.
    val id: String? = null,
)

/**
 * Names the project a session belongs to, mirroring the desktop/backend tri-state
 * project membership (`tui_gateway/project_tree.py`):
 *
 * 0. explicit `project_id`: empty string `""` means explicitly detached (returns null,
 *    bypassing folder and auto buckets); a non-empty id matching a non-archived project
 *    wins over folder/cwd inference (and supports folder-less projects). An archived or
 *    deleted explicit id falls through to folder/auto inference.
 * 1. the non-archived project whose folder contains the cwd or the repo root
 *    (deepest folder wins, so nested projects resolve to the innermost one);
 * 2. the repo root itself when the cwd sits under it (an auto project);
 * 3. the recorded repo root's leaf (a worktree outside its repo still names it);
 * 4. the cwd's leaf.
 *
 * Returns null when detached or when the session recorded no workspace; the card shows "Home".
 */
fun resolveSessionProject(
    session: SessionInfo,
    projects: List<ProjectInfo>,
): SessionProject? {
    val explicit = session.project_id
    if (explicit != null) {
        val trimmed = explicit.trim()
        if (trimmed.isEmpty()) return null
        val owner = projects.firstOrNull { it.id == trimmed && !it.isArchived }
        if (owner != null) {
            val label =
                owner.name
                    .trim()
                    .ifEmpty { owner.slug?.trim().orEmpty() }
                    .ifEmpty { trimmed }
            return SessionProject(label = label, color = owner.color, id = owner.id)
        }
    }

    val cwd = session.cwd?.trim().orEmpty()
    val recordedRoot = session.git_repo_root?.trim().orEmpty()
    val repoRoot = recordedRoot.ifEmpty { cwd }
    if (cwd.isEmpty() && repoRoot.isEmpty()) return null

    val owner =
        projects
            .filterNot { it.isArchived }
            .flatMap { project -> project.folders.map { project to it.path } }
            .filter { (_, folder) -> isPathUnder(folder, cwd) || isPathUnder(folder, repoRoot) }
            .maxByOrNull { (_, folder) -> pathSegments(folder).size }

    if (owner != null) {
        val (project, folder) = owner
        val label = project.name.trim().ifEmpty { pathLeaf(folder) }
        return SessionProject(label = label, color = project.color, id = project.id)
    }

    val autoRoot = repoRoot.takeIf { cwd.isEmpty() || isPathUnder(it, cwd) }
    val label =
        listOf(autoRoot, recordedRoot, cwd)
            .firstNotNullOfOrNull { path -> path?.let(::pathLeaf)?.takeIf(String::isNotEmpty) }
            ?: return null
    return SessionProject(label = label)
}

/** Group/filter key for sessions that recorded no workspace. */
const val NO_PROJECT_KEY = ""

/** A project as it appears in the History filter chips and group headers. */
data class ProjectGroup(
    val key: String,
    val color: String?,
    val projectId: String?,
    val items: List<SessionTreeItem>,
)

/** The filter/group key for [session]: its resolved project label, or [NO_PROJECT_KEY]. */
fun sessionProjectKey(
    session: SessionInfo,
    projects: List<ProjectInfo>,
): String = resolveSessionProject(session, projects)?.label ?: NO_PROJECT_KEY

/**
 * Splits [items] into one group per project, keeping the incoming (recency) order inside each group.
 * Groups are ordered by their most recent row; the no-project group always comes last.
 */
fun groupSessionsByProject(
    items: List<SessionTreeItem>,
    projects: List<ProjectInfo>,
): List<ProjectGroup> {
    val groups = LinkedHashMap<String, MutableList<SessionTreeItem>>()
    val colors = HashMap<String, String?>()
    val ids = HashMap<String, String?>()
    items.forEach { item ->
        val project = resolveSessionProject(item.session, projects)
        val key = project?.label ?: NO_PROJECT_KEY
        groups.getOrPut(key) { mutableListOf() }.add(item)
        if (colors[key] == null) colors[key] = project?.color
        if (ids[key] == null) ids[key] = project?.id
    }
    return groups
        .map { (key, rows) -> ProjectGroup(key, colors[key], ids[key], rows) }
        .sortedBy { it.key == NO_PROJECT_KEY }
}

/**
 * Named project id owning [session] for Projects-screen badges and inline chat lists.
 *
 * Honors the gateway's 3-state `project_id`:
 * - non-blank id matching a known project -> that project (even if archived or folder-less,
 *   so attached chats stay visible on its card);
 * - `""` (detached) -> `null` (never falls back to folder matching);
 * - `null` (auto) or deleted/unknown explicit id -> deepest active project folder match via
 *   [resolveSessionProject].
 */
fun resolvedProjectId(
    session: SessionInfo,
    projects: List<ProjectInfo>,
): String? {
    val explicit = session.project_id
    if (explicit != null) {
        val trimmed = explicit.trim()
        if (trimmed.isEmpty()) return null
        projects.firstOrNull { it.id == trimmed }?.let { return it.id }
    }
    return resolveSessionProject(session, projects)?.id
}

/** Sessions owned by [projectId] under [resolvedProjectId]. */
fun sessionsForProject(
    sessions: List<SessionInfo>,
    projects: List<ProjectInfo>,
    projectId: String,
): List<SessionInfo> = sessions.filter { resolvedProjectId(it, projects) == projectId }

/** Path segments, ignoring mixed separators, repeated separators and trailing slashes. */
private fun pathSegments(path: String): List<String> = path.trim().split('/', '\\').filter(String::isNotEmpty)

private val WindowsDrive = Regex("^[A-Za-z]:[/\\\\]")

/** Drive-letter (`C:\…`), UNC (`\\srv`, `//srv`) or backslash-rooted paths, as the backend classifies them. */
private fun isWindowsPath(path: String): Boolean {
    val trimmed = path.trim()
    return WindowsDrive.containsMatchIn(trimmed) || trimmed.startsWith("\\") || trimmed.startsWith("//")
}

/**
 * Segments for identity comparison. Windows paths fold case so `C:\Work` and `c:/work` are one
 * folder; POSIX stays case-sensitive. Labels keep the recorded spelling.
 */
private fun comparisonSegments(path: String): List<String> {
    val segments = pathSegments(path)
    return if (isWindowsPath(path)) segments.map { it.lowercase() } else segments
}

private fun isPathUnder(
    folder: String,
    target: String,
): Boolean {
    val folderSegments = comparisonSegments(folder)
    val targetSegments = comparisonSegments(target)
    if (folderSegments.isEmpty() || folderSegments.size > targetSegments.size) return false
    return folderSegments.indices.all { folderSegments[it] == targetSegments[it] }
}

/** Last segment in its recorded spelling; the filesystem root stays as written ("/"). */
private fun pathLeaf(path: String): String = pathSegments(path).lastOrNull() ?: path.trim()
