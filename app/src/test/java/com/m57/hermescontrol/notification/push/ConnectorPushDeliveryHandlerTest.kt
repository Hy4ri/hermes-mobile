package com.m57.hermescontrol.notification.push

import android.content.Context
import android.util.Log
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.local.NotificationDeliveryDao
import com.m57.hermescontrol.data.local.NotificationDeliveryEntity
import com.m57.hermescontrol.notification.NotificationDeliveryCoordinator
import com.m57.hermescontrol.notification.ReplyAlertTransport
import com.m57.hermescontrol.notification.ReplyCoalesceDecision
import com.m57.hermescontrol.notification.SessionReplyCoalescer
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
    private val scopeId = owner.persistentKey("reply-notifications:epoch-1")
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
        sessionKey: String? = null,
        includePublicSessionId: Boolean = true,
        eventId: String = "ev-1",
        body: String = "Hello from Hermes",
        envelopeKind: String = "reply",
        sealedKind: String = "reply",
        isSubagent: Boolean = false,
        publicSource: String? = null,
        sealedSource: String? = null,
        requestId: String? = null,
        questionId: String? = null,
    ): ByteArray {
        val sealedMetaFields =
            buildList {
                add("\"profile\":\"$profile\"")
                if (includePublicSessionId) add("\"session_id\":\"$sessionId\"")
                if (sessionKey != null) add("\"session_key\":\"$sessionKey\"")
                add("\"kind\":\"$sealedKind\"")
                if (sealedSource != null) add("\"source\":\"$sealedSource\"")
                if (requestId != null) add("\"request_id\":\"$requestId\"")
                if (questionId != null) add("\"question_id\":\"$questionId\"")
            }.joinToString(",")
        val inner =
            "{\"title\":\"Hermes\",\"subtitle\":\"$profile\",\"body\":\"$body\"," +
                "\"thread_id\":\"${if (includePublicSessionId) sessionId else ""}\",\"hermes\":{$sealedMetaFields},\"issued_at\":1700000000}"
        val nonce = ByteArray(12) { 0x07 }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(previewKeyBytes, "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD("hermes-preview-v1:$installId".toByteArray(Charsets.UTF_8))
        val data = Base64.getEncoder().encodeToString(nonce + cipher.doFinal(inner.toByteArray(Charsets.UTF_8)))
        val publicMetaFields =
            buildList {
                if (includePublicSessionId) add("\"session_id\":\"$sessionId\"")
                add("\"event_id\":\"$eventId\"")
                if (isSubagent) add("\"is_subagent\":true")
                if (publicSource != null) add("\"source\":\"$publicSource\"")
                add("\"sealed\":{\"v\":1,\"data\":\"$data\"}")
            }.joinToString(",")
        val envelopeJson =
            "{\"title\":\"Hermes Agent\",\"body\":\"New activity.\",\"kind\":\"$envelopeKind\"," +
                "\"hermes\":{$publicMetaFields}}"
        return envelopeJson.toByteArray(Charsets.UTF_8)
    }

    @Test
    fun websocketFirstThenPushIsCoalescedWithoutRestCall() =
        runBlocking {
            val store = makeStore()
            val coalescer = SessionReplyCoalescer()
            var pushPosts = 0

            val wsDecision =
                coalescer.evaluate(
                    scopeId = scopeId,
                    sessionId = "sess-1",
                    body = "Hello from Hermes",
                    transport = ReplyAlertTransport.WS_REPLY,
                )
            assertEquals(ReplyCoalesceDecision.ALERT, wsDecision)

            val handler =
                ConnectorPushDeliveryHandler(
                    storeProvider = { store },
                    coordinator = coordinator,
                    currentEnrollment = { activeEpoch },
                    isConnectionValid = { connectionValid },
                    isReplyAlertsEnabled = { true },
                    isViewingSessionInForeground = { _, _ -> false },
                    coalescer = coalescer,
                    postAlert = { _, _ ->
                        pushPosts++
                        true
                    },
                )

            val pushOutcome = handler.handleIncoming(context, "up-inst-1", encryptedEnvelopeBytes())
            assertEquals(ConnectorPushOutcome.DEDUPED, pushOutcome)
            assertEquals(0, pushPosts)
        }

    @Test
    fun pushWithoutPreviewInATranslatedAppDoesNotReplaceTheLiveReply() =
        runBlocking {
            every { context.getString(R.string.notif_new_message) } returns "Nova mensagem"
            val store = makeStore()
            val coalescer = SessionReplyCoalescer()
            coalescer.evaluate(scopeId, "sess-1", "O teste passou.", ReplyAlertTransport.WS_REPLY)
            var pushPosts = 0
            val handler =
                ConnectorPushDeliveryHandler(
                    storeProvider = { store },
                    coordinator = coordinator,
                    currentEnrollment = { activeEpoch },
                    isConnectionValid = { connectionValid },
                    isReplyAlertsEnabled = { true },
                    isViewingSessionInForeground = { _, _ -> false },
                    coalescer = coalescer,
                    postAlert = { _, _ ->
                        pushPosts++
                        true
                    },
                )

            val outcome = handler.handleIncoming(context, "up-inst-1", encryptedEnvelopeBytes(body = ""))

            assertEquals(ConnectorPushOutcome.DEDUPED, outcome)
            assertEquals(0, pushPosts)
        }

    @Test
    fun pushFirstThenWebsocketSilentlyUpgradesSameTurn() =
        runBlocking {
            val store = makeStore()
            val coalescer = SessionReplyCoalescer()
            var pushPosts = 0

            val handler =
                ConnectorPushDeliveryHandler(
                    storeProvider = { store },
                    coordinator = coordinator,
                    currentEnrollment = { activeEpoch },
                    isConnectionValid = { connectionValid },
                    isReplyAlertsEnabled = { true },
                    isViewingSessionInForeground = { _, _ -> false },
                    coalescer = coalescer,
                    postAlert = { _, _ ->
                        pushPosts++
                        true
                    },
                )

            val pushOutcome = handler.handleIncoming(context, "up-inst-1", encryptedEnvelopeBytes())
            assertEquals(ConnectorPushOutcome.POSTED, pushOutcome)
            assertEquals(1, pushPosts)

            val wsDecision =
                coalescer.evaluate(
                    scopeId = scopeId,
                    sessionId = "sess-1",
                    body = "Hello from Hermes — full reply body",
                    transport = ReplyAlertTransport.WS_REPLY,
                )
            assertEquals(ReplyCoalesceDecision.UPDATE_SILENT, wsDecision)
        }

    @Test
    fun offlinePushDeduplicatesRetryByEventId() =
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
                    coalescer = SessionReplyCoalescer(),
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
    fun fallsBackToSealedSessionKeyWhenSessionIdAbsent() =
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
                    coalescer = SessionReplyCoalescer(),
                    postAlert = { _, alert ->
                        posted.add(alert)
                        true
                    },
                )

            val payload =
                encryptedEnvelopeBytes(
                    eventId = "ev-session-key-1",
                    includePublicSessionId = false,
                    sessionKey = "sess-key-42",
                    body = "From session_key",
                )
            assertEquals(ConnectorPushOutcome.POSTED, handler.handleIncoming(context, "up-inst-1", payload))
            assertEquals("sess-key-42", posted.single().sessionId)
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
                    coalescer = SessionReplyCoalescer(),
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
    fun agentEndSealedKindCoalescesWithWebsocketAndRespectsReplyToggle() =
        runBlocking {
            val store = makeStore()
            val coalescer = SessionReplyCoalescer()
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
                    coalescer = coalescer,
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

            // Coalesces against WS when enabled.
            replyAlertsEnabled = true
            coalescer.evaluate(
                scopeId = scopeId,
                sessionId = "sess-1",
                body = "Hello from Hermes",
                transport = ReplyAlertTransport.WS_REPLY,
            )
            assertEquals(ConnectorPushOutcome.DEDUPED, handler.handleIncoming(context, "up-inst-1", payload))
            assertEquals(0, pushPosts)
        }

    @Test
    fun subagentReplyRespectsSubagentToggleWhilePreservingParentRepliesAndRequests() =
        runBlocking {
            val store = makeStore()
            var replyAlertsEnabled = true
            var subagentReplyAlertsEnabled = false
            val posted = mutableListOf<ConnectorAlertPayload>()

            val handler =
                ConnectorPushDeliveryHandler(
                    storeProvider = { store },
                    coordinator = coordinator,
                    currentEnrollment = { activeEpoch },
                    isConnectionValid = { connectionValid },
                    isReplyAlertsEnabled = { replyAlertsEnabled },
                    isSubagentReplyAlertsEnabled = { subagentReplyAlertsEnabled },
                    isViewingSessionInForeground = { _, _ -> false },
                    coalescer = SessionReplyCoalescer(),
                    postAlert = { _, alert ->
                        posted.add(alert)
                        true
                    },
                )

            assertEquals(
                ConnectorPushOutcome.SUPPRESSED,
                handler.handleIncoming(
                    context,
                    "up-inst-1",
                    encryptedEnvelopeBytes(eventId = "ev-sub-1", isSubagent = true),
                ),
            )
            assertEquals(
                ConnectorPushOutcome.SUPPRESSED,
                handler.handleIncoming(
                    context,
                    "up-inst-1",
                    encryptedEnvelopeBytes(
                        eventId = "ev-sub-agent-end",
                        envelopeKind = "reply",
                        sealedKind = "agent_end",
                        isSubagent = true,
                    ),
                ),
            )
            assertEquals(
                ConnectorPushOutcome.SUPPRESSED,
                handler.handleIncoming(
                    context,
                    "up-inst-1",
                    encryptedEnvelopeBytes(
                        eventId = "ev-sub-source",
                        isSubagent = false,
                        sealedSource = "subagent",
                    ),
                ),
            )
            val contentFreeSubagent =
                """{"title":"Hermes Agent","body":"New activity.","kind":"reply",""" +
                    """"hermes":{"session_id":"subagent_1","event_id":"ev-sub-cf",""" +
                    """"is_subagent":true,"private_preview_unavailable":true}}"""
            assertEquals(
                ConnectorPushOutcome.SUPPRESSED,
                handler.handleIncoming(context, "up-inst-1", contentFreeSubagent.toByteArray(Charsets.UTF_8)),
            )
            assertEquals(0, posted.size)

            // Parent reply still alerts when subagent completions are muted.
            assertEquals(
                ConnectorPushOutcome.POSTED,
                handler.handleIncoming(
                    context,
                    "up-inst-1",
                    encryptedEnvelopeBytes(eventId = "ev-parent-1", isSubagent = false, body = "Main done"),
                ),
            )

            // Subagent approval and clarify requests still alert when subagent completions are muted.
            assertEquals(
                ConnectorPushOutcome.POSTED,
                handler.handleIncoming(
                    context,
                    "up-inst-1",
                    encryptedEnvelopeBytes(
                        eventId = "ev-sub-approval",
                        envelopeKind = "approval",
                        sealedKind = "approval",
                        isSubagent = true,
                        publicSource = "subagent",
                        requestId = "req-1",
                        body = "Approve command?",
                    ),
                ),
            )
            assertEquals(
                ConnectorPushOutcome.POSTED,
                handler.handleIncoming(
                    context,
                    "up-inst-1",
                    encryptedEnvelopeBytes(
                        eventId = "ev-sub-clarify",
                        envelopeKind = "clarify",
                        sealedKind = "clarify",
                        isSubagent = true,
                        publicSource = "subagent",
                        questionId = "q-1",
                        body = "Need clarification",
                    ),
                ),
            )

            // Master reply toggle off still suppresses subagent replies even when subagent toggle is on.
            replyAlertsEnabled = false
            subagentReplyAlertsEnabled = true
            assertEquals(
                ConnectorPushOutcome.SUPPRESSED,
                handler.handleIncoming(
                    context,
                    "up-inst-1",
                    encryptedEnvelopeBytes(eventId = "ev-sub-master-off", isSubagent = true),
                ),
            )

            // Both toggles on: subagent reply alerts normally.
            replyAlertsEnabled = true
            assertEquals(
                ConnectorPushOutcome.POSTED,
                handler.handleIncoming(
                    context,
                    "up-inst-1",
                    encryptedEnvelopeBytes(eventId = "ev-sub-allowed", isSubagent = true, body = "Subagent done"),
                ),
            )
            assertEquals(
                listOf("Main done", "Approve command?", "Need clarification", "Subagent done"),
                posted.map { it.body },
            )
        }
}
