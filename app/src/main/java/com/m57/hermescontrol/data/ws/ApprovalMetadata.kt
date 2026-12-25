package com.m57.hermescontrol.data.ws

/**
 * Optional execution-boundary metadata attached to approval requests
 * (`approval/boundary.py::boundary_facts`).
 */
data class ApprovalBoundaryMounts(
    val scope: String,
    val source: String,
    val paths: List<String>? = null,
    val hostAccess: Boolean? = null,
)

data class ApprovalBoundaryNetwork(
    val policy: String,
    val source: String,
)

data class ApprovalBoundary(
    val host: String,
    val availability: String,
    val mounts: ApprovalBoundaryMounts,
    val network: ApprovalBoundaryNetwork,
)

/**
 * What a connector tool call will do (`tools/connectors/effects.py`).
 */
data class ApprovalEffect(
    val action: String,
    val recipients: List<String> = emptyList(),
    val account: String? = null,
    val reversible: Boolean? = null,
    val unreadable: List<String> = emptyList(),
)

/**
 * Narrow rule that can be saved for an expired approval (`approval/expired_rules.py`).
 * Present only when saving a profile-scoped `command_allowlist` entry is safe.
 */
data class RuleProposal(
    val kind: String,
    val scope: String,
    val patternKeys: List<String>,
)

/** Parsed optional metadata common to live events and `approval.pending` maps. */
internal data class ApprovalMetadata(
    val runsOn: String? = null,
    val boundary: ApprovalBoundary? = null,
    val why: String? = null,
    val ruleProposal: RuleProposal? = null,
    val effect: ApprovalEffect? = null,
)

internal fun parseApprovalMetadata(map: Map<*, *>): ApprovalMetadata {
    fun text(
        source: Map<*, *>,
        key: String,
    ): String? = (source[key] as? String)?.trim()?.takeIf { it.isNotEmpty() }

    fun stringList(
        source: Map<*, *>,
        key: String,
    ): List<String> = (source[key] as? List<*>)?.filterIsInstance<String>().orEmpty()

    val boundaryMap = map["boundary"] as? Map<*, *>
    val boundary =
        boundaryMap?.let { b ->
            val host = text(b, "host")
            val availability = text(b, "availability")
            val mountsMap = b["mounts"] as? Map<*, *>
            val networkMap = b["network"] as? Map<*, *>
            val mountsScope = mountsMap?.let { text(it, "scope") }
            val mountsSource = mountsMap?.let { text(it, "source") }
            val netPolicy = networkMap?.let { text(it, "policy") }
            val netSource = networkMap?.let { text(it, "source") }
            if (host != null &&
                availability != null &&
                mountsScope != null &&
                mountsSource != null &&
                netPolicy != null &&
                netSource != null
            ) {
                ApprovalBoundary(
                    host = host,
                    availability = availability,
                    mounts =
                        ApprovalBoundaryMounts(
                            scope = mountsScope,
                            source = mountsSource,
                            paths = (mountsMap["paths"] as? List<*>)?.filterIsInstance<String>(),
                            hostAccess = mountsMap["host_access"] as? Boolean,
                        ),
                    network =
                        ApprovalBoundaryNetwork(
                            policy = netPolicy,
                            source = netSource,
                        ),
                )
            } else {
                null
            }
        }

    val effectMap = map["effect"] as? Map<*, *>
    val effect =
        effectMap?.let { e ->
            val action = text(e, "action") ?: return@let null
            ApprovalEffect(
                action = action,
                recipients = stringList(e, "recipients"),
                account = text(e, "account"),
                reversible = e["reversible"] as? Boolean,
                unreadable = stringList(e, "unreadable"),
            )
        }

    val proposalMap = map["rule_proposal"] as? Map<*, *>
    val ruleProposal =
        proposalMap?.let { p ->
            val kind = text(p, "kind") ?: return@let null
            val scope = text(p, "scope") ?: return@let null
            val keys = stringList(p, "pattern_keys")
            if (keys.isEmpty()) null else RuleProposal(kind = kind, scope = scope, patternKeys = keys)
        }

    return ApprovalMetadata(
        runsOn = text(map, "runs_on"),
        boundary = boundary,
        why = text(map, "why"),
        ruleProposal = ruleProposal,
        effect = effect,
    )
}
