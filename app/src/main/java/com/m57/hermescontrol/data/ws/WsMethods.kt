package com.m57.hermescontrol.data.ws

/** JSON-RPC method name constants used with [HermesWsClient.send]. */
object WsMethods {
    // ── Session ───────────────────────────────────────────────────────────
    const val SESSION_LIST = "session.list"
    const val SESSION_ACTIVE_LIST = "session.active_list"
    const val SESSION_STATUS = "session.status"
    const val SESSION_HISTORY = "session.history"
    const val SESSION_RESUME = "session.resume"
    const val SESSION_CREATE = "session.create"
    const val SESSION_INTERRUPT = "session.interrupt"
    const val SESSION_CONTROL = "session.control"
    const val SESSION_CONTROL_READ = "session.control.read"
    const val SESSION_REDIRECT = "session.redirect"
    const val SESSION_STEER = "session.steer"
    const val SESSION_DELETE = "session.delete"
    const val SESSION_TITLE = "session.title"
    const val SESSION_BRANCH = "session.branch"
    const val SESSION_BRANCH_WHOLE = "session.branch_whole"
    const val SESSION_COMPRESS = "session.compress"

    /** Replay recorded events newer than client's last-seen seq for a session. */
    const val SESSION_EVENTS_SINCE = "session.events.since"

    /** Replay buffer telemetry for ops/debug. */
    const val SESSION_EVENTS_STATS = "session.events.stats"

    /** Live context-window occupancy for the chat meter (desktop-mirror). */
    const val SESSION_CONTEXT_BREAKDOWN = "session.context_breakdown"

    /** Lifetime usage snapshot (calls, token totals, compression count). */
    const val SESSION_USAGE = "session.usage"

    /** Canonical (session-authority) name of the same counters, with `*_tokens` field names. */
    const val SESSION_STATS = "session.stats"

    /** Account balance/usage blocks for the provider route used by this session. */
    const val SESSION_ACCOUNT_USAGE = "session.account_usage"

    /** Canonical (session-authority) revision-fenced session edit: archive, workspace move, ... */
    const val SESSION_MUTATE = "session.mutate"

    /** Re-home a stored session into another workspace folder (replaces cwd + git identity). */
    const val SESSION_WORKSPACE_MOVE = "session.workspace.move"
    const val SESSION_EXPORT = "session.export"

    /** Set/clear `archived` on a session and its lineage; messages are kept. */
    const val SESSION_ARCHIVE = "session.archive"
    const val PROFILES_CONFIGURE = "profiles.configure"
    const val PROFILES_LIST = "profiles.list"
    const val PROFILES_GET_ASSET = "profiles.get_asset"
    const val PROFILES_SET_ASSET = "profiles.set_asset"
    const val MODEL_OPTIONS = "model.options"

    // ── Projects ──────────────────────────────────────────────────────────

    /** Named workspaces (id, name, color, folders) used to label history rows. */
    const val PROJECTS_LIST = "projects.list"
    const val PROJECTS_CREATE = "projects.create"
    const val PROJECTS_UPDATE = "projects.update"
    const val PROJECTS_DELETE = "projects.delete"
    const val PROJECTS_ARCHIVE = "projects.archive"
    const val PROJECTS_ADD_FOLDER = "projects.add_folder"
    const val PROJECTS_REMOVE_FOLDER = "projects.remove_folder"
    const val PROJECTS_SET_PRIMARY = "projects.set_primary"
    const val PROJECTS_SET_AGENTS = "projects.set_agents"
    const val PROJECTS_DISCOVER_REPOS = "projects.discover_repos"
    const val FREE_TIER_STATUS = "free_tier.status"

    // ── Interaction ───────────────────────────────────────────────────────
    const val PROMPT_SUBMIT = "prompt.submit"
    const val PROMPT_CANCEL = "prompt.cancel"
    const val PROMPT_RECEIPT = "prompt.receipt"
    const val PROMPT_BTW = "prompt.btw"
    const val PROMPT_BACKGROUND = "prompt.background"
    const val PROMPT_HISTORY_LIST = "prompt.history.list"
    const val PROMPT_HISTORY_ADD = "prompt.history.add"

    /** Release the queued input a Stop held (`session.interrupt` with `hold_queue`). */
    const val PROMPT_RESUME_QUEUE = "prompt.resume_queue"
    const val CLARIFY_RESPOND = "clarify.respond"
    const val CLARIFY_LOCK = "clarify.lock"
    const val CLARIFY_ACTIVITY = "clarify.activity"
    const val APPROVAL_RESPOND = "approval.respond"

    /** Ack that the client rendered a pending approval (desktop parity). */
    const val APPROVAL_RECEIVED = "approval.received"

    /** List unresolved approvals for a session (reconnect replay). */
    const val APPROVAL_PENDING = "approval.pending"

    /** Save an expired approval's proposed rule for next time without re-running the action. */
    const val APPROVAL_SAVE_RULE = "approval.save_rule"

    /** Current OAuth auth-health snapshots for watched providers in the active profile. */
    const val PROVIDER_AUTH_STATUS = "provider.auth.status"

    /** Re-read, verify, and hot-swap OAuth credentials for a provider. */
    const val PROVIDER_AUTH_REFRESH = "provider.auth.refresh"

    // ── Legacy credential-prompt replies (older-gateway fallback) ─────────
    // Current gateways send sudo/secret/vault prompts as JSON-RPC
    // server→client requests and expect a same-id response (hermes-agent
    // ebe8cda8ea, 2026-09-14; mobile #1119). These five *.respond verbs are
    // NOT in the current gateway method registry. Keep them: gateways up to
    // v2026.9.11 still send *.request notifications and wait for these
    // verbs. ChatCredentialPromptsDelegate sends them only when the prompt
    // has no serverRequestId. Delete them once the app drops those gateways.
    const val SUDO_RESPOND = "sudo.respond"
    const val SECRET_RESPOND = "secret.respond"

    // ── Credential Vault (issue #1090) ────────────────────────────────────
    // The three vault *.respond verbs below are legacy fallbacks (see above).
    const val VAULT_UNLOCK_RESPOND = "vault.unlock.respond"
    const val VAULT_SAVE_LOGIN_RESPOND = "vault.save_login.respond"
    const val VAULT_CODE_RESPOND = "vault.code.respond"
    const val VAULT_LIST = "vault.list"
    const val VAULT_SOURCES = "vault.sources"
    const val VAULT_SOURCE_SET = "vault.source.set"
    const val VAULT_UNLOCK = "vault.unlock"
    const val VAULT_LOCK = "vault.lock"
    const val VAULT_UPDATE = "vault.update"

    // ── Heartbeat & Latency (issue #1017) ──────────────────────────────────

    /** Ultra-lightweight liveness check and round-trip latency measurement. */
    const val PING = "ping"

    /**
     * Inline WebSocket read-loop ping, bypasses server thread pool dispatch.
     *
     * Served: tui_gateway/ws.py answers it in the read loop before the method
     * registry, so a registry census (@method / canonical_method) does not
     * list it. Used by ConnectionHealth through HermesWsClient.
     */
    const val GATEWAY_PING = "gateway.ping"
    const val CLIENT_CAPABILITIES = "client.capabilities"
    const val CLIENT_HELLO = "client.hello"
    const val CLIENT_ACTIVITY = "client.activity"

    // ── Commands catalog ──────────────────────────────────────────────────
    const val COMMANDS_CATALOG = "commands.catalog"
    const val COMMAND_DISPATCH = "command.dispatch"
    const val SLASH_EXEC = "slash.exec"
    const val CONFIG_GET = "config.get"
    const val CONFIG_SET = "config.set"
    const val RELOAD_MCP = "reload.mcp"
    const val SKILLS_RELOAD = "skills.reload"
    const val ROLLBACK_LIST = "rollback.list"
    const val ROLLBACK_DIFF = "rollback.diff"
    const val ROLLBACK_RESTORE = "rollback.restore"
    const val DELEGATION_PAUSE = "delegation.pause"

    // ── Attachments ───────────────────────────────────────────────────────

    /** Upload image bytes (base64) from a remote client. */
    const val IMAGE_ATTACH_BYTES = "image.attach_bytes"

    /** Attach an image already on the gateway (staged over HTTP when too large for a frame). */
    const val IMAGE_ATTACH = "image.attach"

    /** Drop a queued image, audio or video before a turn takes it. */
    const val IMAGE_DETACH = "image.detach"

    /** Upload audio/video bytes (base64) from a remote client. */
    const val MEDIA_ATTACH_BYTES = "media.attach_bytes"

    /** Attach an audio/video file already on the gateway (staged over HTTP when too large for a frame). */
    const val MEDIA_ATTACH = "media.attach"

    /** Stage a non-image file (data URL) for agent access. */
    const val FILE_ATTACH = "file.attach"

    // ── Background process manager (issue #532) ──────────────────────────

    /** List background processes owned by the active session. */
    const val PROCESS_LIST = "process.list"

    /** Kill a single background process (scoped to the active session). */
    const val PROCESS_KILL = "process.kill"

    /** Kill every background process in the gateway registry (`/stop`, global). */
    const val PROCESS_STOP = "process.stop"

    // ── Subagents (issue #1089) ───────────────────────────────────────────

    /** List active subagents and delegations for a session. */
    const val SUBAGENT_LIST = "subagent.list"

    /** Rolling tail snapshot of a subagent's live execution transcript. */
    const val SUBAGENT_TAIL = "subagent.tail"

    const val SUBAGENT_INTERRUPT = "subagent.interrupt"
    const val SUBAGENT_STEER = "subagent.steer"

    /** Per-conversation counts of live subagents and background processes; needs no attached session (#387). */
    const val SUBAGENT_ROSTER = "subagent.roster"

    // ── Connectors (issue #1091) ───────────────────────────────────────────

    const val CONNECTION_RESPOND = "connection.respond"
    const val CONNECTION_SIGN_IN = "connection.sign_in"
    const val CONNECTORS_OPERATION_WAKE = "connectors.operation.wake"
    const val CONNECTORS_OPERATION_STATUS = "connectors.operation.status"

    /** List available third-party connectors and authorization state for a session. */
    const val CONNECTORS_LIST = "connectors.list"

    /** Initiate or restart authorization flow for one or more connectors. */
    const val CONNECTORS_CONNECT = "connectors.connect"
    const val CONNECTORS_CATALOG = "connectors.catalog"
    const val CONNECTORS_ACCOUNTS = "connectors.accounts"
    const val CONNECTORS_ACCOUNTS_REMOVE = "connectors.accounts.remove"
    const val CONNECTORS_TOOLS = "connectors.tools"
    const val CONNECTORS_POLICY_GET = "connectors.policy.get"
    const val CONNECTORS_POLICY_SET = "connectors.policy.set"

    // ── MCP runtime status (issue #419) ───────────────────────────────────

    /** Cached runtime state per configured server; never connects or probes. */
    const val MCP_SERVERS_STATUS = "mcp.servers.status"

    // ── Plugins ───────────────────────────────────────────────────────────
    const val PLUGINS_MANAGE = "plugins.manage"
    const val PLUGINS_CATALOG_LOOKUP = "plugins.catalog.lookup"

    // ── Plugin i18n & @ context reference completion ──────────────────────
    const val I18N_LANGUAGES = "i18n.languages"
    const val I18N_CATALOG = "i18n.catalog"
    const val COMPLETE_PATH = "complete.path"

    // ── Billing / subscription (issue #628) ─────────────────────────────
    // Adopted from the backend release audit (hermes-agent 0bf44d557..614dc194e).
    // `credits.view` was REMOVED upstream; these replace it. `usage.bars`
    // surfaces the same usage data the legacy credits block rendered.

    /** Current subscription/plan state. Fail-open: logged-out → {logged_in:false}. */
    const val SUBSCRIPTION_STATE = "subscription.state"

    /** Chargeless effect quote for a target subscription type. */
    const val SUBSCRIPTION_PREVIEW = "subscription.preview"

    /** Schedule a downgrade or cancellation. */
    const val SUBSCRIPTION_CHANGE = "subscription.change"

    /** Resume a cancelled/paused subscription. */
    const val SUBSCRIPTION_RESUME = "subscription.resume"

    /** Upgrade — hits POST /api/billing/subscription/upgrade (prorate + charge). */
    const val SUBSCRIPTION_UPGRADE = "subscription.upgrade"

    /** Usage bars (token/cost breakdown the legacy credits block rendered). */
    const val USAGE_BARS = "usage.bars"

    // ── Cron Inbox (board #1145) ────────────────────────────────────────
    const val INBOX_LIST = "inbox.list"
    const val INBOX_READ = "inbox.read"

    // ── Hosted Rooms (issue #416) ───────────────────────────────────────
    const val GROUPS_CAPABILITIES = "groups.capabilities"
    const val GROUPS_LIST = "groups.list"
    const val GROUPS_LIST_ALL = "groups.list_all"
    const val GROUPS_CREATE = "groups.create"
    const val GROUPS_DISBAND = "groups.disband"
    const val GROUPS_RENAME = "groups.rename"
    const val GROUPS_CONTINUE = "groups.continue"
    const val GROUPS_ATTACHMENT_UPLOAD = "groups.attachment.upload"
    const val GROUPS_ATTACHMENT_DOWNLOAD = "groups.attachment.download"
    const val GROUPS_STATE = "groups.state"
    const val GROUPS_MEMBERS_UPDATE = "groups.members.update"
    const val GROUPS_LOG = "groups.log"
    const val GROUPS_SEND = "groups.send"
    const val GROUPS_STOP = "groups.stop"
    const val GROUPS_RETRY = "groups.retry"
    const val GROUPS_APPROVE = "groups.approve"

    // ── Petdex companion (issue #2005) ──────────────────────────────────
    const val PET_INFO = "pet.info"
    const val PET_INFO_META = "pet.info.meta"
    const val PET_GALLERY = "pet.gallery"
    const val PET_SELECT = "pet.select"
    const val PET_REMOVE = "pet.remove"
    const val PET_EXPORT = "pet.export"
    const val PET_RENAME = "pet.rename"
    const val PET_THUMB = "pet.thumb"
    const val PET_DISABLE = "pet.disable"
    const val PET_SCALE = "pet.scale"

    // Non-profile-scoped pet generation/cancel RPCs (gateway scoped=False).
    const val PET_CANCEL = "pet.cancel"
    const val PET_GENERATE_STATUS = "pet.generate.status"
    const val PET_GENERATE = "pet.generate"
    const val PET_HATCH = "pet.hatch"

    // ── Profile-scoped method set ────────────────────────────────────────
    // Methods that the TUI gateway resolves against the per-profile
    // HERMES_HOME / state.db when `params.profile` is present.
    //
    // Two categories on the server:
    //   (a) @_profile_scoped (method_ctx.py) — binds HERMES_HOME via
    //       ContextVar for the handler's lifetime.
    //   (b) Manual params.get("profile") / _profile_db(params) — opens
    //       the named profile's state.db explicitly.
    //
    // This set is the union of both.  Only methods the mobile app
    // actually calls are listed (pet.* are included for completeness
    // since they read per-profile config).  The set is intentionally an
    // explicit allowlist: unknown / new methods default to un-scoped,
    // which is safe — the server ignores an unrecognised `profile` key.

    /**
     * Methods whose server handler reads `params["profile"]` to resolve the
     * correct per-profile data.  Used by [WsProfileParams] to decide which
     * RPCs get the active profile injected automatically.
     */
    val PROFILE_SCOPED_METHODS: Set<String> =
        setOf(
            // Category (b): manual params.get("profile") / _profile_db
            // Evidence: methods_session.py lines 42, 164, 232, 317, 845
            SESSION_CREATE, // session.create
            SESSION_LIST, // session.list
            MODEL_OPTIONS, // model.options: @_profile_scoped
            COMMANDS_CATALOG, // #1556: methods_tools.py resolves profile and optional session workspace.
            CONNECTORS_CATALOG,
            CONNECTORS_ACCOUNTS,
            CONNECTORS_ACCOUNTS_REMOVE,
            CONNECTORS_TOOLS,
            CONNECTORS_POLICY_GET,
            CONNECTORS_POLICY_SET,
            SESSION_RESUME, // session.resume
            SESSION_DELETE, // session.delete
            SESSION_STATUS, // session.status
            SESSION_WORKSPACE_MOVE, // methods_session.py: _profile_home(params) + _profile_db(params, writer=True)
            SESSION_EXPORT,
            SESSION_ARCHIVE, // methods_session.py: _profile_db(params, writer=True)
            INBOX_LIST, // gateway/session_inbox.py: profile-scoped cron Inbox
            INBOX_READ, // gateway/session_inbox.py: profile-scoped read watermark
            // session.most_recent uses _profile_db(params) too, but
            // mobile doesn't call it; documented for completeness.
            // Category (a): @_profile_scoped decorator
            // Evidence: methods_session.py @_profile_scoped at each @method
            // Binds HERMES_HOME so config/skills/pets resolve to the
            // focused profile.
            CONFIG_GET, // methods_config.py: @method("config.get") + @_profile_scoped
            CONFIG_SET, // methods_config_set.py: @method("config.set") + @_profile_scoped
            "verification.status", // line 282
            PROJECTS_LIST, // methods_projects.py: @_registry.profile_scoped
            PROJECTS_CREATE, // same decorator (_projects_method) for every projects.* RPC
            PROJECTS_UPDATE,
            PROJECTS_DELETE,
            PROJECTS_ARCHIVE,
            PROJECTS_ADD_FOLDER,
            PROJECTS_REMOVE_FOLDER,
            PROJECTS_SET_PRIMARY,
            PROJECTS_SET_AGENTS,
            PROJECTS_DISCOVER_REPOS,
            FREE_TIER_STATUS,
            PLUGINS_MANAGE, // methods_tools.py: @_scoped_rpc
            PLUGINS_CATALOG_LOOKUP,
            I18N_LANGUAGES,
            I18N_CATALOG,
            COMPLETE_PATH,
            SUBAGENT_ROSTER, // methods_subagents.py: _profile_db(scope) limits rows to the profile's state.db
            MCP_SERVERS_STATUS, // methods_tools.py: @_scoped_rpc("status") — profile-scoped runtime rows (#419)
            PET_INFO,
            PET_INFO_META,
            "pet.cells", // terminal half-block path; listed for completeness
            PET_GALLERY,
            PET_SELECT,
            PET_REMOVE,
            PET_EXPORT,
            PET_RENAME,
            PET_THUMB,
            PET_DISABLE,
            PET_SCALE,
            // Methods bound to a session, process or request. The multi-profile gateway
            // (gateway/session_controls.py) routes a call by `params.profile`; without it the
            // session is looked up in the profile of the WS ticket and may not be found.
            // For its own home the gateway drops `profile` only for the methods in its
            // `_PROFILE_IMPLICIT` set (for example prompt.submit, session.stats, session.mutate,
            // clarify.respond); every other method here declares `profile` in its params.
            // Decoration keys on the method the caller sent: session.usage is renamed to
            // session.stats after it, and an edit's session.mutate body is built before it.
            SESSION_INTERRUPT,
            SESSION_CONTROL,
            SESSION_CONTROL_READ,
            SESSION_REDIRECT,
            SESSION_STEER,
            SESSION_TITLE,
            SESSION_BRANCH,
            SESSION_BRANCH_WHOLE,
            SESSION_COMPRESS,
            SESSION_EVENTS_SINCE,
            SESSION_CONTEXT_BREAKDOWN,
            SESSION_USAGE,
            SESSION_STATS,
            SESSION_ACCOUNT_USAGE,
            SESSION_MUTATE,
            SESSION_ACTIVE_LIST,
            PROMPT_SUBMIT,
            PROMPT_CANCEL,
            PROMPT_RECEIPT,
            PROMPT_BTW,
            PROMPT_BACKGROUND,
            PROMPT_RESUME_QUEUE,
            SKILLS_RELOAD,
            ROLLBACK_LIST,
            ROLLBACK_DIFF,
            ROLLBACK_RESTORE,
            DELEGATION_PAUSE,
            CLARIFY_RESPOND,
            CLARIFY_LOCK,
            CLARIFY_ACTIVITY,
            APPROVAL_RESPOND,
            APPROVAL_RECEIVED,
            APPROVAL_PENDING,
            COMMAND_DISPATCH,
            SLASH_EXEC,
            IMAGE_ATTACH_BYTES,
            MEDIA_ATTACH_BYTES,
            FILE_ATTACH,
            PROCESS_LIST,
            PROCESS_KILL,
            PROCESS_STOP,
            SUBAGENT_LIST,
            SUBAGENT_TAIL,
            SUBAGENT_INTERRUPT,
            SUBAGENT_STEER,
            CONNECTORS_LIST,
            CONNECTORS_CONNECT,
        )
}
