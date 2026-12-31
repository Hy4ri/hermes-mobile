package com.m57.hermescontrol.data.ws.contract

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class PluginCapabilityConsent(
    @SerialName("sha") val sha: String,
    @SerialName("hash") val hash: String,
)

/**
 * `plugins.manage` params. [action] has no default so it is always encoded; every other field is
 * omitted when null. [profile] is an explicit override only; otherwise WsProfileParams injects it.
 */
@Serializable
data class PluginsManageParams(
    @SerialName("action") val action: String,
    @SerialName("profile") val profile: String? = null,
    @SerialName("key") val key: String? = null,
    @SerialName("name") val name: String? = null,
    @SerialName("enable") val enable: Boolean? = null,
    @SerialName("identifier") val identifier: String? = null,
    @SerialName("repo") val repo: String? = null,
    @SerialName("catalog_name") val catalogName: String? = null,
    @SerialName("force") val force: Boolean? = null,
    @SerialName("ref") val ref: String? = null,
    @SerialName("inspected_sha") val inspectedSha: String? = null,
    @SerialName("accept_capabilities") val acceptCapabilities: Boolean? = null,
    @SerialName("capability_consent") val capabilityConsent: PluginCapabilityConsent? = null,
    @SerialName("values") val values: JsonObject? = null,
    @SerialName("names") val names: List<String>? = null,
)

@Serializable
data class PluginCatalogLookupParams(
    @SerialName("name") val name: String,
    @SerialName("profile") val profile: String? = null,
)

@Serializable
data class I18nLanguagesParams(
    @SerialName("profile") val profile: String? = null,
)

@Serializable
data class I18nCatalogParams(
    @SerialName("lang") val lang: String,
    @SerialName("surface") val surface: String? = null,
    @SerialName("profile") val profile: String? = null,
)

@Serializable
data class CompletePathParams(
    @SerialName("word") val word: String? = null,
    @SerialName("cwd") val cwd: String? = null,
    @SerialName("session_id") val sessionId: String? = null,
    @SerialName("draft") val draft: Boolean? = null,
    @SerialName("cwd_explicit") val cwdExplicit: Boolean? = null,
    @SerialName("profile") val profile: String? = null,
)
