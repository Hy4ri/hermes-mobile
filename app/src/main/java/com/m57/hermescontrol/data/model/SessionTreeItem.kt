package com.m57.hermescontrol.data.model

data class SessionTreeItem(
    val session: SessionInfo,
    val depth: Int,
    val branchStem: String?,
    // True when this session was forked/branched from another (has a parent in
    // the loaded set). Drives the fork icon in SessionCard.
    val isFork: Boolean = false,
    // How many levels deep this fork sits (1 = direct child of a root, 2 = fork
    // of a fork, ...). Shown as the number next to the fork icon so a nested
    // chain reads 🍴1 → 🍴2 → 🍴3 and a branch-off pops out visually. 0 for
    // non-forked (root) sessions.
    val forkDepth: Int = 0,
    // Resolved server title (title → display_name → preview), or null when none was
    // provided; the render-time fallback picks the localized "Untitled" / branch label.
    val displayTitle: String? = null,
    // 1-based sibling position for an unnamed fork branch ("Branch N"); null otherwise.
    val branchNumber: Int? = null,
)
