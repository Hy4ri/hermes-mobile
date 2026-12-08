package com.m57.hermescontrol.notification.push

import com.m57.hermescontrol.data.remote.OkHttpProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

@Serializable
private data class RelayRegisterBody(
    val endpoint: String,
    @SerialName("device_id") val deviceId: String,
    val transport: String = "unifiedpush",
)

@Serializable
private data class RelayUnregisterBody(
    @SerialName("device_id") val deviceId: String,
)

/**
 * Registers and unregisters a device's UnifiedPush endpoint with a connector-compatible
 * push relay (`POST /register`, `DELETE /register`).
 *
 * Redirects are disabled so the `Authorization: Bearer <install_key>` header is never
 * forwarded to another origin (matching upstream `pairing.py`).
 */
internal class ConnectorRelayClient(
    private val clientProvider: () -> OkHttpClient = {
        OkHttpProvider.external
            .newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .build()
    },
) {
    private val json = Json { encodeDefaults = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun registerEndpoint(
        relayUrl: String,
        installKey: String,
        deviceId: String,
        unifiedPushEndpoint: String,
    ): Boolean =
        withContext(Dispatchers.IO) {
            val normalized = ConnectorPreviewCrypto.normalizeRelayUrl(relayUrl) ?: return@withContext false
            if (installKey.isBlank() || deviceId.isBlank() || unifiedPushEndpoint.isBlank()) {
                return@withContext false
            }
            val payload =
                json.encodeToString(
                    RelayRegisterBody(
                        endpoint = unifiedPushEndpoint,
                        deviceId = deviceId,
                    ),
                )
            val request =
                Request
                    .Builder()
                    .url("$normalized/register")
                    .header("Authorization", "Bearer $installKey")
                    .post(payload.toRequestBody(jsonMediaType))
                    .build()
            try {
                clientProvider().newCall(request).execute().use { it.isSuccessful }
            } catch (_: Exception) {
                false
            }
        }

    suspend fun unregisterEndpoint(
        relayUrl: String,
        installKey: String,
        deviceId: String,
    ): Boolean =
        withContext(Dispatchers.IO) {
            val normalized = ConnectorPreviewCrypto.normalizeRelayUrl(relayUrl) ?: return@withContext false
            if (installKey.isBlank() || deviceId.isBlank()) return@withContext false
            val payload = json.encodeToString(RelayUnregisterBody(deviceId = deviceId))
            val request =
                Request
                    .Builder()
                    .url("$normalized/register")
                    .header("Authorization", "Bearer $installKey")
                    .delete(payload.toRequestBody(jsonMediaType))
                    .build()
            try {
                clientProvider().newCall(request).execute().use { it.isSuccessful || it.code == 404 }
            } catch (_: Exception) {
                false
            }
        }
}
