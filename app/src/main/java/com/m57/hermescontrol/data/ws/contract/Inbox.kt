package com.m57.hermescontrol.data.ws.contract

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Canonical `inbox.list` / `inbox.read` wire types (board #1145; upstream hermes-agent #158555).
 * Field names match `openrpc.json` verbatim so `GatewayContractTest` validates them.
 */
@Serializable
data class InboxItem(
    @SerialName("session_id") val sessionId: String,
    @SerialName("job_id") val jobId: String,
    @SerialName("job_name") val jobName: String,
    @SerialName("delivered_at") val deliveredAt: Double,
    val preview: String,
    val unread: Boolean,
    val running: Boolean,
)

@Serializable
data class InboxListParams(
    val profile: String? = null,
    val limit: Int = 50,
)

@Serializable
data class InboxListResult(
    val items: List<InboxItem> = emptyList(),
    @SerialName("unread_count") val unreadCount: Int = 0,
)

@Serializable
data class InboxReadParams(
    val profile: String? = null,
    @SerialName("session_id") val sessionId: String,
    val read: Boolean = true,
)

@Serializable
data class InboxReadResult(
    @SerialName("session_id") val sessionId: String,
    val unread: Boolean,
)
