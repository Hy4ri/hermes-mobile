package com.m57.hermescontrol.data.ws

import com.m57.hermescontrol.data.ws.contract.RpcMethod
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import com.m57.hermescontrol.data.ws.contract.SessionEventsSinceResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Full-app WebSocket surface checks against the vendored `authority-ws-methods.json` and
 * `openrpc.json` snapshots (`scripts/sync-gateway-contract.sh`).
 *
 * Closes two blind spots that [GatewayRouteContractTest] alone cannot see:
 * 1. Legacy WS methods listed in `openrpc.json`'s `methods` that are NOT registered in
 *    `AuthorityConnection.handlers()` / `GROUP_METHODS` (would fail with `-32601` on authority).
 * 2. Typed WS response DTOs in [RpcMethods.all] whose non-optional Kotlin fields are missing
 *    from the backend's `result` schema (would crash deserialization at runtime).
 */
@OptIn(ExperimentalSerializationApi::class)
class GatewayAuthoritySurfaceTest {
    private val json = Json { ignoreUnknownKeys = true }

    private val openRpcRoot: JsonObject by lazy {
        val stream =
            requireNotNull(
                GatewayAuthoritySurfaceTest::class.java.getResourceAsStream("/gateway-contract/openrpc.json"),
            ) {
                "gateway-contract/openrpc.json missing from test resources"
            }
        Json.parseToJsonElement(stream.bufferedReader().use { it.readText() }).jsonObject
    }

    private val authorityManifest: JsonObject by lazy {
        val stream =
            requireNotNull(
                GatewayAuthoritySurfaceTest::class.java
                    .getResourceAsStream("/gateway-contract/authority-ws-methods.json"),
            ) {
                "gateway-contract/authority-ws-methods.json missing from test resources"
            }
        Json.parseToJsonElement(stream.bufferedReader().use { it.readText() }).jsonObject
    }

    private val authorityServedMethods: Set<String> by lazy {
        authorityManifest["methods"]!!.jsonArray.map { it.jsonPrimitive.content }.toSet()
    }

    private val sessionNamespaces: List<String> by lazy {
        authorityManifest["legacy_fallback"]!!
            .jsonObject["session_namespaces"]!!
            .jsonArray
            .map { it.jsonPrimitive.content }
    }

    private val sessionFallbackAllowed: Set<String> by lazy {
        authorityManifest["legacy_fallback"]!!
            .jsonObject["session_fallback_allowed"]!!
            .jsonArray
            .map { it.jsonPrimitive.content }
            .toSet()
    }

    private val processGlobalBlocked: Set<String> by lazy {
        authorityManifest["legacy_fallback"]!!
            .jsonObject["process_global"]!!
            .jsonArray
            .map { it.jsonPrimitive.content }
            .toSet()
    }

    private fun isServedOnAuthoritySocket(method: String): Boolean {
        if (method in authorityServedMethods) return true
        // Mirrors tui_gateway/ws_legacy_fallback.py::legacy_fallback_allowed
        if (method in processGlobalBlocked) return false
        if (sessionNamespaces.any { method.startsWith(it) } && method !in sessionFallbackAllowed) return false
        return method in GatewayContract.sharedMethods
    }

    private val contractNotifications: Set<String> by lazy {
        openRpcRoot["x-notifications"]!!
            .jsonArray
            .map { it.jsonObject["name"]!!.jsonPrimitive.content }
            .toSet()
    }

    private val schemas: JsonObject get() = openRpcRoot["components"]!!.jsonObject["schemas"]!!.jsonObject

    @Test
    fun authorityWsSnapshotIsValidAndPopulated() {
        assertTrue(
            "Expected >= 40 authority WS methods, got ${authorityServedMethods.size}",
            authorityServedMethods.size >= 40,
        )
        assertTrue("session.mutate" in authorityServedMethods)
        assertTrue("prompt.submit" in authorityServedMethods)
        assertTrue("groups.list" in authorityServedMethods)
        assertTrue(contractNotifications.size >= 50)
    }

    @Test
    fun everyTypedRpcWireMethodOnAuthorityIsRegisteredByAuthorityHandler() =
        runTest {
            val unserved = mutableListOf<String>()

            for (method in RpcMethods.all) {
                val wireMethod = wireMethodOnAuthority(method, backgroundScope) ?: continue
                if (!isServedOnAuthoritySocket(wireMethod)) {
                    unserved +=
                        "${method.name} -> wire '$wireMethod' is NOT served on an authority WS socket " +
                        "(not in AuthorityConnection.handlers and blocked from legacy fallback)"
                }
            }

            assertTrue(
                "WS methods sent on the authority route that AuthorityConnection does not serve " +
                    "(${unserved.size}):\n" + unserved.joinToString("\n"),
                unserved.isEmpty(),
            )
        }

    @Test
    fun typedRpcResponseDtosMatchContractResultSchemas() {
        val methodEntries =
            listOf("x-canonical-methods", "methods").flatMap { key ->
                (openRpcRoot[key] as? JsonArray).orEmpty().map { it.jsonObject }
            }
        val problems = mutableListOf<String>()

        for (method in RpcMethods.all) {
            val resultDesc = method.result.descriptor
            if (resultDesc.kind != StructureKind.CLASS) continue
            if (resultDesc.serialName.startsWith("kotlinx.serialization.json.")) continue

            val entries = methodEntries.filter { it["name"]?.jsonPrimitive?.content == method.name }
            val resultSchemas =
                entries.mapNotNull { entry ->
                    val ref =
                        entry["result"]
                            ?.jsonObject
                            ?.get("schema")
                            ?.jsonObject
                            ?.get("\$ref")
                            ?.jsonPrimitive
                            ?.content
                    ref?.let { schemas[it.substringAfterLast('/')]?.jsonObject }
                }
            if (resultSchemas.isEmpty()) continue

            val requiredKotlinFields =
                (0 until resultDesc.elementsCount)
                    .filter { !resultDesc.isElementOptional(it) }
                    .map { resultDesc.getElementName(it) }

            if (requiredKotlinFields.isEmpty()) continue

            val anyMatches =
                resultSchemas.any { schema ->
                    val props = schema["properties"]?.jsonObject?.keys ?: return@any true
                    requiredKotlinFields.all { it in props }
                }
            if (!anyMatches) {
                val available =
                    resultSchemas
                        .flatMap { it["properties"]?.jsonObject?.keys.orEmpty() }
                        .distinct()
                        .sorted()
                val missing = requiredKotlinFields.filter { it !in available }
                problems +=
                    "${method.name} (${resultDesc.serialName}): non-optional Kotlin result fields $missing " +
                    "not in backend result schema (schema props: $available)"
            }
        }

        assertTrue(
            "Typed WS response DTO mismatches (${problems.size}):\n" + problems.joinToString("\n"),
            problems.isEmpty(),
        )
    }

    private fun <P, R> wireMethodOnAuthority(
        method: RpcMethod<P, R>,
        scope: CoroutineScope,
    ): String? {
        val channel =
            RpcChannel(
                scope = scope,
                json = json,
                sendRequest = { _, _, _ -> "" },
                sendFrame = { true },
                removeQueuedMessage = {},
                onIdleCheck = {},
            )
        val tracker = ReplayTracker(scope, { SessionEventsSinceResult() }, {})
        channel.handleIncomingFrame(
            """{"method":"event","params":{"type":"gateway.ready","payload":{"session_authority":true}}}""",
            tracker,
        ) {}
        channel.handleIncomingFrame(
            """{"method":"event","params":{"type":"session.info","session_id":"$SESSION","seq":1,""" +
                """"payload":{"revision":1,"execution_generation":1}}}""",
            tracker,
        ) {}
        val params =
            try {
                json.decodeFromJsonElement(method.params, sampleObject(method.params.descriptor))
            } catch (_: Exception) {
                return null
            }
        return channel.createRequest(method.name, channel.encodeParams(method, params)).method
    }

    private fun sample(
        descriptor: SerialDescriptor,
        name: String,
    ): JsonElement =
        when {
            descriptor.kind == PrimitiveKind.BOOLEAN -> JsonPrimitive(false)
            descriptor.kind == PrimitiveKind.STRING -> JsonPrimitive(if (name.startsWith("session")) SESSION else "x")
            descriptor.kind is PrimitiveKind -> JsonPrimitive(1)
            descriptor.kind == StructureKind.LIST -> JsonArray(emptyList())
            descriptor.kind == StructureKind.MAP -> JsonObject(emptyMap())
            descriptor.kind == StructureKind.CLASS -> sampleObject(descriptor)
            else -> JsonNull
        }

    private fun sampleObject(descriptor: SerialDescriptor): JsonObject =
        JsonObject(
            (0 until descriptor.elementsCount)
                .filter { !descriptor.isElementOptional(it) }
                .associate {
                    val name = descriptor.getElementName(it)
                    name to sample(descriptor.getElementDescriptor(it), name)
                },
        )

    private companion object {
        const val SESSION = "s1"
    }
}
