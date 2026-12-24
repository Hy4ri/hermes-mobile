package com.m57.hermescontrol.notification.push

import android.content.Context
import android.util.Log
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.local.NotificationDeliveryDao
import com.m57.hermescontrol.data.local.NotificationDeliveryEntity
import com.m57.hermescontrol.notification.DeliveryResult
import com.m57.hermescontrol.notification.NotificationDeliveryCoordinator
import com.m57.hermescontrol.notification.NotificationEvent
import com.m57.hermescontrol.notification.replyCompletionSourceKey
import com.m57.hermescontrol.notification.replyMessageRowSourceKey
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class ConnectorPushDeliveryHandlerTest {
    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.d(any<String>(), any<String>()) } returns 0
    }

    @After
    fun tearDown() {
        unmockkStatic(Log::class)
    }

    private val context =
        mockk<Context>(relaxed = true).apply {
            every { getString(R.string.app_name) } returns "Hermes Mobile"
            every { getString(R.string.notif_new_message) } returns "New reply"
        }
    private val owner = DataScope("gw-1", "https://hermes.lan", "default")
    private val installKey = "x".repeat(43)
    private val installId = ConnectorPreviewCrypto.sha256Hex(installKey)
    private val previewKeyBytes = ByteArray(32) { (it + 5).toByte() }
    private val previewKeyB64 = Base64.getEncoder().encodeToString(previewKeyBytes)
    private var activeEpoch: String? = "epoch-1"
    private var connectionValid = true

    private val ledger = mutableMapOf<String, String>()
    private val dao =
        mockk<NotificationDeliveryDao>().apply {
            coEvery { insertIgnore(any<NotificationDeliveryEntity>()) } answers {
                val row = firstArg<NotificationDeliveryEntity>()
                val key = "${row.scopeKey}|${row.epoch}|${row.sourceKey}"
                if (ledger.containsKey(key)) {
                    -1L
                } else {
                    ledger[key] = row.state
                    1L
                }
            }
            coEvery { transitionState(any(), any(), any(), any(), any()) } answers {
                val key = "${arg<String>(0)}|${arg<String>(1)}|${arg<String>(2)}"
                val from = arg<String>(3)
                val to = arg<String>(4)
                if (ledger[key] == from) {
                    ledger[key] = to
                    1
                } else {
                    0
                }
            }
        }
    private val coordinator = NotificationDeliveryCoordinator({ dao }, { activeEpoch })

    private fun makeStore(): ConnectorPushStore =
        ConnectorPushStore(InMemoryPushKvStore()).apply {
            put(
                ConnectorPushEnrollment(
                    scopeKey = ConnectorPushStore.scopeKey(owner),
                    connectionProfileId = owner.connectionProfileId,
                    baseUrl = owner.baseUrl,
                    activeProfileId = owner.activeProfileId,
                    notificationEnrollment = "epoch-1",
                    relayUrl = "https://push.example.com",
                    installId = installId,
                    installKey = installKey,
                    previewKeyBase64 = previewKeyB64,
                    unifiedPushInstance = "up-inst-1",
                ),
            )
        }

    private fun encryptedEnvelopeBytes(
        profile: String = "default",
        sessionId: String = "sess-1",
        eventId: String = "ev-1",
        body: String = "Hello from Hermes",
        envelopeKind: String = "reply",
        sealedKind: String = "reply",
    ): ByteArray {
        val inner =
            "{\"title\":\"Hermes\",\"subtitle\":\"$profile\",\"body\":\"$body\"," +
                "\"thread_id\":\"$sessionId\",\"hermes\":{\"profile\":\"$profile\"," +
                "\"session_id\":\"$sessionId\",\"kind\":\"$sealedKind\"},\"issued_at\":1700000000}"
        val nonce = ByteArray(12) { 0x07 }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(previewKeyBytes, "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD("hermes-preview-v1:$installId".toByteArray(Charsets.UTF_8))
        val data = Base64.getEncoder().encodeToString(nonce + cipher.doFinal(inner.toByteArray(Charsets.UTF_8)))
        val envelopeJson =
            "{\"title\":\"Hermes Agent\",\"body\":\"New activity.\",\"kind\":\"$envelopeKind\"," +
                "\"hermes\":{\"session_id\":\"$sessionId\",\"event_id\":\"$eventId\"," +
                "\"sealed\":{\"v\":1,\"data\":\"$data\"}}}"
        return envelopeJson.toByteArray(Charsets.UTF_8)
    }

    @Test
    fun websocketFirstThenPushAlertsExactlyOnce() =
        runBlocking {
            val store = makeStore()
            var wsPosts = 0
            var pushPosts = 0

            val wsResult =
                coordinator.deliver(
                    context = context,
                    event =
                        NotificationEvent(
                            owner,
                            "epoch-1",
                            replyCompletionSourceKey("sess-1", "adm-1"),
                            "reply",
                            "sess-1",
                        ),
                    isEligible = { true },
                    aliasKeys = listOf(replyMessageRowSourceKey("sess-1", 42)),
                ) {
                    wsPosts++
                    true
                }
            assertEquals(DeliveryResult.POSTED, wsResult)

            val handler =
                ConnectorPushDeliveryHandler(
                    storeProvider = { store },
                    coordinator = coordinator,
                    currentEnrollment = { activeEpoch },
                    isConnectionValid = { connectionValid },
                    isReplyAlertsEnabled = { true },
                    isViewingSessionInForeground = { _, _ -> false },
                    resolveLatestAssistantMessageId = { _, _ -> 42 },
                    postAlert = { _, _ ->
                        pushPosts++
                        true
                    },
                )

            val pushOutcome = handler.handleIncoming(context, "up-inst-1", encryptedEnvelopeBytes())
            assertEquals(ConnectorPushOutcome.DEDUPED, pushOutcome)
            assertEquals(1, wsPosts + pushPosts)
        }

    @Test
    fun pushFirstThenWebsocketAlertsExactlyOnce() =
        runBlocking {
            val store = makeStore()
            var wsPosts = 0
            var pushPosts = 0

            val handler =
                ConnectorPushDeliveryHandler(
                    storeProvider = { store },
                    coordinator = coordinator,
                    currentEnrollment = { activeEpoch },
                    isConnectionValid = { connectionValid },
                    isReplyAlertsEnabled = { true },
                    isViewingSessionInForeground = { _, _ -> false },
                    resolveLatestAssistantMessageId = { _, _ -> 99 },
                    postAlert = { _, _ ->
                        pushPosts++
                        true
                    },
                )

            val pushOutcome = handler.handleIncoming(context, "up-inst-1", encryptedEnvelopeBytes())
            assertEquals(ConnectorPushOutcome.POSTED, pushOutcome)

            val wsResult =
                coordinator.deliver(
                    context = context,
                    event =
                        NotificationEvent(
                            owner,
                            "epoch-1",
                            replyCompletionSourceKey("sess-1", "adm-2"),
                            "reply",
                            "sess-1",
                        ),
                    isEligible = { true },
                    aliasKeys = listOf(replyMessageRowSourceKey("sess-1", 99)),
                ) {
                    wsPosts++
                    true
                }
            assertEquals(DeliveryResult.ALREADY_OBSERVED, wsResult)
            assertEquals(1, wsPosts + pushPosts)
        }

    @Test
    fun offlinePushFallsBackToEventIdAndDeduplicatesRetry() =
        runBlocking {
            val store = makeStore()
            val posted = mutableListOf<ConnectorAlertPayload>()
            val handler =
                ConnectorPushDeliveryHandler(
                    storeProvider = { store },
                    coordinator = coordinator,
                    currentEnrollment = { activeEpoch },
                    isConnectionValid = { connectionValid },
                    isReplyAlertsEnabled = { true },
                    isViewingSessionInForeground = { _, _ -> false },
                    resolveLatestAssistantMessageId = { _, _ -> null },
                    postAlert = { _, alert ->
                        posted.add(alert)
                        true
                    },
                )

            val payload = encryptedEnvelopeBytes(eventId = "ev-offline-1", body = "Offline reply!")
            assertEquals(ConnectorPushOutcome.POSTED, handler.handleIncoming(context, "up-inst-1", payload))
            assertEquals(ConnectorPushOutcome.DEDUPED, handler.handleIncoming(context, "up-inst-1", payload))
            assertEquals(1, posted.size)
            assertEquals("Offline reply!", posted.single().body)
        }

    @Test
    fun rejectsStaleEnrollmentAndProfileMismatch() =
        runBlocking {
            val store = makeStore()
            var posts = 0
            val handler =
                ConnectorPushDeliveryHandler(
                    storeProvider = { store },
                    coordinator = coordinator,
                    currentEnrollment = { activeEpoch },
                    isConnectionValid = { connectionValid },
                    isReplyAlertsEnabled = { true },
                    isViewingSessionInForeground = { _, _ -> false },
                    resolveLatestAssistantMessageId = { _, _ -> null },
                    postAlert = { _, _ ->
                        posts++
                        true
                    },
                )

            // Cross-profile payload delivered to "default" instance must be rejected
            assertEquals(
                ConnectorPushOutcome.DROPPED_PROFILE_MISMATCH,
                handler.handleIncoming(context, "up-inst-1", encryptedEnvelopeBytes(profile = "work")),
            )

            // Rotated / logged-out enrollment must be rejected
            activeEpoch = "epoch-rotated"
            assertEquals(
                ConnectorPushOutcome.DROPPED_STALE_ENROLLMENT,
                handler.handleIncoming(context, "up-inst-1", encryptedEnvelopeBytes()),
            )
            assertEquals(0, posts)
        }

    @Test
    fun agentEndSealedKindDeduplicatesWithWebsocketAndRespectsReplyToggle() =
        runBlocking {
            val store = makeStore()
            var wsPosts = 0
            var pushPosts = 0
            var replyAlertsEnabled = false

            val handler =
                ConnectorPushDeliveryHandler(
                    storeProvider = { store },
                    coordinator = coordinator,
                    currentEnrollment = { activeEpoch },
                    isConnectionValid = { connectionValid },
                    isReplyAlertsEnabled = { replyAlertsEnabled },
                    isViewingSessionInForeground = { _, _ -> false },
                    resolveLatestAssistantMessageId = { _, _ -> 77 },
                    postAlert = { _, _ ->
                        pushPosts++
                        true
                    },
                )

            val payload =
                encryptedEnvelopeBytes(
                    eventId = "ev-agent-end-1",
                    envelopeKind = "reply",
                    sealedKind = "agent_end",
                )

            // Suppressed when "Notify when a session completes" is disabled.
            assertEquals(ConnectorPushOutcome.SUPPRESSED, handler.handleIncoming(context, "up-inst-1", payload))
            assertEquals(0, pushPosts)

            // Reconciles message row id and dedupes against WS when enabled.
            replyAlertsEnabled = true
            val wsResult =
                coordinator.deliver(
                    context = context,
                    event =
                        NotificationEvent(
                            owner,
                            "epoch-1",
                            replyCompletionSourceKey("sess-1", "adm-77"),
                            "reply",
                            "sess-1",
                        ),
                    isEligible = { true },
                    aliasKeys = listOf(replyMessageRowSourceKey("sess-1", 77)),
                ) {
                    wsPosts++
                    true
                }
            assertEquals(DeliveryResult.POSTED, wsResult)
            assertEquals(ConnectorPushOutcome.DEDUPED, handler.handleIncoming(context, "up-inst-1", payload))
            assertEquals(1, wsPosts + pushPosts)
        }
}
