package com.m57.hermescontrol.data.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder

/**
 * Response of `GET /api/profiles/catalog`.
 *
 * Explicit `@SerialName` annotations are required on camelCase fields because
 * [com.m57.hermescontrol.data.remote.OkHttpProvider.json] uses `JsonNamingStrategy.SnakeCase`.
 */
@Serializable
data class CatalogProfilesResponse(
    @SerialName("installed") val installed: List<InstalledCatalogAgent> = emptyList(),
    @SerialName("entries") val entries: List<AgentCatalogEntry> = emptyList(),
    @SerialName("model_key") val modelKey: CatalogModelKey? = null,
)

/**
 * Offered model API key metadata for copying to a newly installed agent.
 * `name` is the env variable name, or null when the key is stored in config. Never the secret value.
 */
@Serializable
data class CatalogModelKey(
    @SerialName("name") val name: String? = null,
)

@Serializable
data class AgentStarter(
    @SerialName("label") val label: String = "",
    @SerialName("prompt") val prompt: String = "",
)

@Serializable
data class InstalledCatalogAgent(
    @SerialName("id") val id: String,
    @SerialName("name") val name: String,
    @SerialName("display_name") val displayName: String? = null,
    @SerialName("version") val version: String? = null,
    @SerialName("recalled") val recalled: String? = null,
    @SerialName("recalled_paused") val recalledPaused: Boolean? = null,
    @SerialName("description") val description: String? = null,
    @SerialName("tier") val tier: String? = null,
    @SerialName("starters") val starters: List<AgentStarter> = emptyList(),
) {
    val effectiveTitle: String
        get() = displayName?.takeIf { it.isNotBlank() } ?: name
}

@Serializable
data class AgentConnectorDecl(
    @SerialName("slug") val slug: String = "",
    @SerialName("name") val name: String? = null,
    @SerialName("description") val description: String? = null,
    @SerialName("required") val required: Boolean = false,
)

@Serializable
data class AgentPluginDecl(
    @SerialName("name") val name: String = "",
    @SerialName("ref") val ref: String? = null,
    @SerialName("description") val description: String? = null,
    @SerialName("required") val required: Boolean = false,
)

@Serializable
data class AgentMcpServerDecl(
    @SerialName("name") val name: String = "",
    @SerialName("description") val description: String? = null,
    @SerialName("required") val required: Boolean = false,
    @SerialName("url") val url: String? = null,
    @SerialName("command") val command: String? = null,
    @SerialName("args") val args: List<String> = emptyList(),
    @SerialName("enabled") val enabled: Boolean? = null,
)

@Serializable
data class AgentEnvDecl(
    @SerialName("name") val name: String = "",
    @SerialName("description") val description: String? = null,
    @SerialName("required") val required: Boolean = true,
)

@Serializable
data class AgentPlaybookDecl(
    @SerialName("name") val name: String = "",
    @SerialName("title") val title: String? = null,
    @SerialName("description") val description: String? = null,
)

@Serializable
data class AgentRoutineDecl(
    @SerialName("id") val id: String = "",
    @SerialName("name") val name: String = "",
    @SerialName("schedule") val schedule: String = "",
    @SerialName("description") val description: String? = null,
    @SerialName("deliver") val deliver: String? = null,
)

/**
 * Preserves exact camelCase JSON keys (e.g. `notMyJob`, `mcpServers`, `envRequires`,
 * `shaShort`, `manifestVersion`, `requiresHermes`, `docsUrl`) on [AgentCatalogEntry]
 * even when decoded through `OkHttpProvider.json`, which installs `JsonNamingStrategy.SnakeCase`.
 */
internal object AgentCatalogEntrySerializer : KSerializer<AgentCatalogEntry> {
    @Serializable
    private data class Wire(
        @SerialName("name") val name: String,
        @SerialName("title") val title: String = "",
        @SerialName("description") val description: String = "",
        @SerialName("instructions") val instructions: String? = null,
        @SerialName("job") val job: String? = null,
        @SerialName("notMyJob") val notMyJob: String? = null,
        @SerialName("connectors") val connectors: List<AgentConnectorDecl> = emptyList(),
        @SerialName("plugins") val plugins: List<AgentPluginDecl> = emptyList(),
        @SerialName("skills") val skills: List<AgentPlaybookDecl> = emptyList(),
        @SerialName("mcpServers") val mcpServers: List<AgentMcpServerDecl> = emptyList(),
        @SerialName("envRequires") val envRequires: List<AgentEnvDecl> = emptyList(),
        @SerialName("playbooks") val playbooks: List<AgentPlaybookDecl> = emptyList(),
        @SerialName("routines") val routines: List<AgentRoutineDecl> = emptyList(),
        @SerialName("tier") val tier: String = "community",
        @SerialName("category") val category: String = "",
        @SerialName("maintainer") val maintainer: String = "",
        @SerialName("repo") val repo: String? = null,
        @SerialName("sha") val sha: String? = null,
        @SerialName("shaShort") val shaShort: String? = null,
        @SerialName("bundled") val bundled: Boolean = false,
        @SerialName("version") val version: String? = null,
        @SerialName("manifestVersion") val manifestVersion: Int? = null,
        @SerialName("manifest_version") val manifestVersionSnake: Int? = null,
        @SerialName("requiresHermes") val requiresHermes: String? = null,
        @SerialName("docsUrl") val docsUrl: String? = null,
        @SerialName("toolsets") val toolsets: List<String> = emptyList(),
        @SerialName("starters") val starters: List<AgentStarter> = emptyList(),
        @SerialName("tags") val tags: List<String> = emptyList(),
        @SerialName("featured") val featured: Int? = null,
    )

    private val plainJson =
        Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            encodeDefaults = false
        }

    override val descriptor: SerialDescriptor = Wire.serializer().descriptor

    override fun serialize(
        encoder: Encoder,
        value: AgentCatalogEntry,
    ) {
        val wire =
            Wire(
                name = value.name,
                title = value.title,
                description = value.description,
                instructions = value.instructions,
                job = value.job,
                notMyJob = value.notMyJob,
                connectors = value.connectors,
                plugins = value.plugins,
                skills = value.skills,
                mcpServers = value.mcpServers,
                envRequires = value.envRequires,
                playbooks = value.playbooks,
                routines = value.routines,
                tier = value.tier,
                category = value.category,
                maintainer = value.maintainer,
                repo = value.repo,
                sha = value.sha,
                shaShort = value.shaShort,
                bundled = value.bundled,
                version = value.version,
                manifestVersion = value.manifestVersion,
                manifestVersionSnake = value.manifestVersionSnake,
                requiresHermes = value.requiresHermes,
                docsUrl = value.docsUrl,
                toolsets = value.toolsets,
                starters = value.starters,
                tags = value.tags,
                featured = value.featured,
            )
        val jsonEncoder = encoder as? JsonEncoder
        if (jsonEncoder != null) {
            jsonEncoder.encodeJsonElement(plainJson.encodeToJsonElement(Wire.serializer(), wire))
        } else {
            Wire.serializer().serialize(encoder, wire)
        }
    }

    override fun deserialize(decoder: Decoder): AgentCatalogEntry {
        val jsonDecoder = decoder as? JsonDecoder
        val wire =
            if (jsonDecoder != null) {
                plainJson.decodeFromJsonElement(Wire.serializer(), jsonDecoder.decodeJsonElement())
            } else {
                Wire.serializer().deserialize(decoder)
            }
        return AgentCatalogEntry(
            name = wire.name,
            title = wire.title,
            description = wire.description,
            instructions = wire.instructions,
            job = wire.job,
            notMyJob = wire.notMyJob,
            connectors = wire.connectors,
            plugins = wire.plugins,
            skills = wire.skills,
            mcpServers = wire.mcpServers,
            envRequires = wire.envRequires,
            playbooks = wire.playbooks,
            routines = wire.routines,
            tier = wire.tier,
            category = wire.category,
            maintainer = wire.maintainer,
            repo = wire.repo,
            sha = wire.sha,
            shaShort = wire.shaShort,
            bundled = wire.bundled,
            version = wire.version,
            manifestVersion = wire.manifestVersion,
            manifestVersionSnake = wire.manifestVersionSnake,
            requiresHermes = wire.requiresHermes,
            docsUrl = wire.docsUrl,
            toolsets = wire.toolsets,
            starters = wire.starters,
            tags = wire.tags,
            featured = wire.featured,
        )
    }
}

@Serializable(with = AgentCatalogEntrySerializer::class)
data class AgentCatalogEntry(
    val name: String,
    val title: String = "",
    val description: String = "",
    val instructions: String? = null,
    val job: String? = null,
    val notMyJob: String? = null,
    val connectors: List<AgentConnectorDecl> = emptyList(),
    val plugins: List<AgentPluginDecl> = emptyList(),
    val skills: List<AgentPlaybookDecl> = emptyList(),
    val mcpServers: List<AgentMcpServerDecl> = emptyList(),
    val envRequires: List<AgentEnvDecl> = emptyList(),
    val playbooks: List<AgentPlaybookDecl> = emptyList(),
    val routines: List<AgentRoutineDecl> = emptyList(),
    val tier: String = "community",
    val category: String = "",
    val maintainer: String = "",
    val repo: String? = null,
    val sha: String? = null,
    val shaShort: String? = null,
    val bundled: Boolean = false,
    val version: String? = null,
    val manifestVersion: Int? = null,
    val manifestVersionSnake: Int? = null,
    val requiresHermes: String? = null,
    val docsUrl: String? = null,
    val toolsets: List<String> = emptyList(),
    val starters: List<AgentStarter> = emptyList(),
    val tags: List<String> = emptyList(),
    val featured: Int? = null,
) {
    val effectiveTitle: String
        get() = title.ifBlank { name }

    val effectiveManifestVersion: Int
        get() = manifestVersion ?: manifestVersionSnake ?: 1

    val needsNewerHermes: Boolean
        get() = effectiveManifestVersion > 1
}

/**
 * Request body for `POST /api/profiles/catalog`.
 * Nullable optional fields default to null and are omitted on the wire because
 * `OkHttpProvider.json` uses `encodeDefaults = false`.
 */
@Serializable
data class ProfileCatalogInstallRequest(
    @SerialName("id") val id: String,
    @SerialName("name") val name: String,
    @SerialName("display_name") val displayName: String? = null,
    @SerialName("expected_version") val expectedVersion: String? = null,
    @SerialName("expected_sha") val expectedSha: String? = null,
    @SerialName("use_model_key") val useModelKey: Boolean? = null,
)

@Serializable
data class ProfileCatalogInstallResponse(
    @SerialName("name") val name: String = "",
    @SerialName("warnings") val warnings: List<String> = emptyList(),
)

@Serializable
data class CatalogPluginReport(
    @SerialName("profile") val profile: String = "",
    @SerialName("name") val name: String = "",
    @SerialName("ref") val ref: String = "",
    @SerialName("required") val required: Boolean = false,
    @SerialName("status") val status: String = "",
    @SerialName("action") val action: String? = null,
    @SerialName("attempt") val attempt: String? = null,
    @SerialName("catalog_ref") val catalogRef: String = "",
    @SerialName("identifier") val identifier: String = "",
    @SerialName("title") val title: String? = null,
    @SerialName("description") val description: String? = null,
    @SerialName("known_issues") val knownIssues: List<String> = emptyList(),
    @SerialName("requires_env") val requiresEnv: List<String> = emptyList(),
    @SerialName("missing_env") val missingEnv: List<String> = emptyList(),
    @SerialName("pending_capabilities") val pendingCapabilities: List<String> = emptyList(),
    @SerialName("pending_capability_descriptions") val pendingCapabilityDescriptions: Map<String, String> = emptyMap(),
    @SerialName("installed_ref") val installedRef: String? = null,
    @SerialName("plugin_key") val pluginKey: String? = null,
    @SerialName("installed") val installed: Boolean = false,
    @SerialName("enabled") val enabled: Boolean = false,
    @SerialName("ready") val ready: Boolean = false,
    @SerialName("removed_reason") val removedReason: String? = null,
) {
    val effectiveTitle: String
        get() = title?.takeIf { it.isNotBlank() } ?: name
}

@Serializable
data class CatalogRequirement(
    @SerialName("kind") val kind: String = "",
    @SerialName("name") val name: String = "",
    @SerialName("title") val title: String = "",
    @SerialName("description") val description: String = "",
    @SerialName("required") val required: Boolean = false,
    @SerialName("status") val status: String = "unknown",
    @SerialName("missing_env") val missingEnv: List<String> = emptyList(),
    @SerialName("url") val url: String? = null,
    @SerialName("command") val command: String? = null,
    @SerialName("args") val args: List<String> = emptyList(),
    @SerialName("enabled") val enabled: Boolean? = null,
) {
    val effectiveTitle: String
        get() = title.ifBlank { name }
}

@Serializable
data class CatalogRoutineChange(
    @SerialName("id") val id: String = "",
    @SerialName("name") val name: String = "",
    @SerialName("active") val active: Boolean = false,
    @SerialName("pauses") val pauses: Boolean = false,
    @SerialName("can_keep") val canKeep: Boolean = false,
    @SerialName("before") val before: Map<String, String> = emptyMap(),
    @SerialName("after") val after: Map<String, String> = emptyMap(),
    @SerialName("files") val files: List<String> = emptyList(),
)

@Serializable
data class CatalogSourceChange(
    @SerialName("old") val old: String = "",
    @SerialName("new") val new: String = "",
)

@Serializable
data class CatalogUpdateInfo(
    @SerialName("installed_version") val installedVersion: String = "",
    @SerialName("version") val version: String = "",
    @SerialName("token") val token: String = "",
    @SerialName("changes") val changes: List<String> = emptyList(),
    @SerialName("preserved") val preserved: List<String> = emptyList(),
    @SerialName("conflicts") val conflicts: List<String> = emptyList(),
    @SerialName("retired") val retired: List<String> = emptyList(),
    @SerialName("removed_dependencies") val removedDependencies: List<String> = emptyList(),
    @SerialName("active_routines") val activeRoutines: List<String> = emptyList(),
    @SerialName("required_env") val requiredEnv: List<String> = emptyList(),
    @SerialName("routines") val routines: List<CatalogRoutineChange> = emptyList(),
    @SerialName("source_change") val sourceChange: CatalogSourceChange? = null,
    @SerialName("can_apply") val canApply: Boolean = false,
    @SerialName("plugins") val plugins: List<CatalogPluginReport> = emptyList(),
)

@Serializable
data class CatalogSetupResponse(
    @SerialName("id") val id: String = "",
    @SerialName("name") val name: String? = null,
    @SerialName("version") val version: String = "",
    @SerialName("plugins") val plugins: List<CatalogPluginReport> = emptyList(),
    @SerialName("requirements") val requirements: List<CatalogRequirement> = emptyList(),
    @SerialName("toolsets") val toolsets: List<String>? = null,
    @SerialName("update") val update: CatalogUpdateInfo? = null,
    @SerialName("update_error") val updateError: String? = null,
)

/**
 * Request body for `POST /api/profiles/catalog/setup`.
 * `capabilities` and `installedRef` must stay null unless `phase == "approve"`.
 */
@Serializable
data class ProfileCatalogSetupRequest(
    @SerialName("id") val id: String,
    @SerialName("name") val name: String,
    @SerialName("plugin") val plugin: String,
    @SerialName("ref") val ref: String,
    @SerialName("phase") val phase: String,
    @SerialName("outcome") val outcome: String? = null,
    @SerialName("expected_token") val expectedToken: String? = null,
    @SerialName("capabilities") val capabilities: List<String>? = null,
    @SerialName("installed_ref") val installedRef: String? = null,
)

@Serializable
data class ProfileCatalogSetupResponse(
    @SerialName("plugin") val plugin: CatalogPluginReport,
)

/**
 * Request body for `POST /api/profiles/catalog/update`.
 * `keepRunning` and `acceptSource` stay null when unused so older gateways do not reject them.
 */
@Serializable
data class ProfileCatalogUpdateRequest(
    @SerialName("id") val id: String,
    @SerialName("name") val name: String,
    @SerialName("expected_token") val expectedToken: String,
    @SerialName("keep_running") val keepRunning: List<String>? = null,
    @SerialName("accept_source") val acceptSource: Boolean? = null,
)

@Serializable
data class ProfileCatalogUpdateResponse(
    @SerialName("name") val name: String = "",
    @SerialName("version") val version: String = "",
    @SerialName("warnings") val warnings: List<String> = emptyList(),
)
