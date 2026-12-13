package com.m57.hermescontrol.data.ws.contract

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** `prompt.history.list` params: the profile whose `.hermes_history` to read (null = connection profile). */
@Serializable
data class PromptHistoryListParams(
    @SerialName("profile") val profile: String? = null,
)

/** `prompt.history.list` result: newest first, unique, at most 1000 entries. */
@Serializable
data class PromptHistoryListResult(
    val entries: List<String> = emptyList(),
)

/** `prompt.history.add` params: one prompt the owner sent (skipped server-side when it repeats the newest). */
@Serializable
data class PromptHistoryAddParams(
    val text: String,
    @SerialName("profile") val profile: String? = null,
)

@Serializable
data class PromptHistoryAddResult(
    val ok: Boolean = false,
)
