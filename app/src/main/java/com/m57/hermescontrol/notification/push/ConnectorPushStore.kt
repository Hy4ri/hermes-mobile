package com.m57.hermescontrol.notification.push

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.m57.hermescontrol.data.local.DataScope
import kotlinx.serialization.json.Json
import java.util.UUID

internal interface ConnectorPushKeyValueStore {
    fun getString(key: String): String?

    fun getAll(): Map<String, String>

    fun putString(
        key: String,
        value: String,
    )

    fun remove(key: String)
}

internal class EncryptedPrefsPushKeyValueStore(
    private val prefs: SharedPreferences,
) : ConnectorPushKeyValueStore {
    override fun getString(key: String): String? = prefs.getString(key, null)

    override fun getAll(): Map<String, String> =
        prefs.all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()

    override fun putString(
        key: String,
        value: String,
    ) {
        prefs.edit().putString(key, value).apply()
    }

    override fun remove(key: String) {
        prefs.edit().remove(key).apply()
    }
}

/**
 * Encrypted, per-scope storage for `hermes-mobile-app-connector` pairings.
 *
 * Keys are isolated by [DataScope.persistentKey] so multiple gateways and Hermes
 * profiles on the same device never share install keys, preview keys, or UnifiedPush
 * registration instances.
 */
internal class ConnectorPushStore(
    private val kv: ConnectorPushKeyValueStore,
) {
    private val lock = Any()
    private val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

    fun deviceId(): String =
        synchronized(lock) {
            kv.getString(KEY_DEVICE_ID)?.takeIf { it.isNotBlank() }
                ?: UUID.randomUUID().toString().also { kv.putString(KEY_DEVICE_ID, it) }
        }

    fun get(owner: DataScope): ConnectorPushEnrollment? =
        synchronized(lock) {
            val raw = kv.getString(entryKey(owner)) ?: return@synchronized null
            decode(raw)
        }

    fun put(enrollment: ConnectorPushEnrollment) =
        synchronized(lock) {
            kv.putString(ENTRY_PREFIX + enrollment.scopeKey, json.encodeToString(enrollment))
        }

    fun remove(owner: DataScope): ConnectorPushEnrollment? =
        synchronized(lock) {
            val key = entryKey(owner)
            val existing = kv.getString(key)?.let(::decode)
            kv.remove(key)
            existing
        }

    fun findByUnifiedPushInstance(instance: String): ConnectorPushEnrollment? =
        synchronized(lock) {
            if (instance.isBlank()) return@synchronized null
            allUnlocked().firstOrNull { it.unifiedPushInstance == instance }
        }

    fun findByInstallId(installId: String): ConnectorPushEnrollment? =
        synchronized(lock) {
            if (installId.isBlank()) return@synchronized null
            allUnlocked().firstOrNull { it.installId == installId }
        }

    fun all(): List<ConnectorPushEnrollment> = synchronized(lock) { allUnlocked() }

    /**
     * Removes and returns all pairings bound to a retired [notificationEnrollment] epoch
     * (logout, connection profile removal, token rotation, or endpoint edit).
     */
    fun removeByNotificationEnrollment(notificationEnrollment: String): List<ConnectorPushEnrollment> =
        synchronized(lock) {
            if (notificationEnrollment.isBlank()) return@synchronized emptyList()
            val matches = allUnlocked().filter { it.notificationEnrollment == notificationEnrollment }
            matches.forEach { kv.remove(ENTRY_PREFIX + it.scopeKey) }
            matches
        }

    fun updateEndpoint(
        instance: String,
        endpoint: String?,
        relayRegistered: Boolean,
    ): ConnectorPushEnrollment? =
        synchronized(lock) {
            val existing = allUnlocked().firstOrNull { it.unifiedPushInstance == instance } ?: return@synchronized null
            val updated =
                existing.copy(
                    unifiedPushEndpoint = endpoint,
                    relayRegistered = relayRegistered,
                )
            kv.putString(ENTRY_PREFIX + updated.scopeKey, json.encodeToString(updated))
            updated
        }

    private fun allUnlocked(): List<ConnectorPushEnrollment> =
        kv.getAll().mapNotNull { (key, value) ->
            if (!key.startsWith(ENTRY_PREFIX)) return@mapNotNull null
            decode(value)
        }

    private fun decode(raw: String): ConnectorPushEnrollment? =
        try {
            json.decodeFromString(ConnectorPushEnrollment.serializer(), raw)
        } catch (_: Exception) {
            null
        }

    companion object {
        private const val PREFS_FILE = "hermes_connector_push_prefs"
        private const val KEY_DEVICE_ID = "connector_push_device_id"
        private const val ENTRY_PREFIX = "enrollment:"
        internal const val SCOPE_LOCAL_KEY = "connector_push"

        @Volatile
        private var instance: ConnectorPushStore? = null

        fun scopeKey(owner: DataScope): String = owner.persistentKey(SCOPE_LOCAL_KEY)

        private fun entryKey(owner: DataScope): String = ENTRY_PREFIX + scopeKey(owner)

        @Suppress("DEPRECATION")
        fun getInstance(context: Context): ConnectorPushStore? {
            instance?.let { return it }
            return synchronized(this) {
                instance?.let { return@synchronized it }
                try {
                    val appContext = context.applicationContext
                    val masterKey =
                        MasterKey
                            .Builder(appContext)
                            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                            .build()
                    val prefs =
                        EncryptedSharedPreferences.create(
                            appContext,
                            PREFS_FILE,
                            masterKey,
                            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
                        )
                    ConnectorPushStore(EncryptedPrefsPushKeyValueStore(prefs)).also { instance = it }
                } catch (e: Exception) {
                    Log.w("ConnectorPushStore", "Encrypted push store unavailable: " + e.javaClass.simpleName)
                    null
                }
            }
        }
    }
}
