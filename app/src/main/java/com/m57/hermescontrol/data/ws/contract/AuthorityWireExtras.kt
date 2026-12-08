package com.m57.hermescontrol.data.ws.contract

import kotlinx.serialization.json.JsonElement

/**
 * Params that carry keys only the session-authority wire accepts.
 *
 * The typed params stay the source of truth for the shared contract; [extras]
 * is merged into the request by `RpcChannel` after its authority rewrites and
 * is never sent on the legacy route.
 */
interface AuthorityWireExtras {
    fun extras(): Map<String, JsonElement> = emptyMap()
}
