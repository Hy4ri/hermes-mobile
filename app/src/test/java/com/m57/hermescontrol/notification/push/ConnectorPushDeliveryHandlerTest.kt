package com.m57.hermescontrol.notification.push

import android.content.Context
import android.util.Log
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.config.ConnectionProfile
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.local.NotificationDeliveryDao
import com.m57.hermescontrol.data.local.NotificationDeliveryEntity
import com.m57.hermescontrol.data.model.SessionMessage
import com.m57.hermescontrol.data.model.SessionMessagesResponse
import com.m57.hermescontrol.data.remote.CookieManager
import com.m57.hermescontrol.data.remote.HermesApiService
import com.m57.hermescontrol.data.remote.NativeSessionStore
import com.m57.hermescontrol.data.remote.NativeTokens
import com.m57.hermescontrol.data.remote.SESSION_COOKIE_NAME
import com.m57.hermescontrol.data.remote.buildFakePersistentCookieJar
import com.m57.hermescontrol.data.remote.mockSystemServerTrust
import com.m57.hermescontrol.data.remote.unmockSystemServerTrust
import com.m57.hermescontrol.notification.DeliveryResult
import com.m57.hermescontrol.notification.NotificationDeliveryCoordinator
import com.m57.hermescontrol.notification.NotificationEvent
import com.m57.hermescontrol.notification.replyCompletionSourceKey
import com.m57.hermescontrol.notification.replyMessageRowSourceKey
import com.m57.hermescontrol.profilelock.FakeSharedPreferences
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Cookie
import okhttp3.HttpUrl
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import retrofit2.Response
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
        isSubagent: Boolean = false,
        publicSource: String? = null,
        sealedSource: String? = null,
        requestId: String? = null,
        questionId: String? = null,
    ): ByteArray {
        val sealedMetaFields =
            buildList {
                add("\"profile\":\"$profile\"")
                add("\"session_id\":\"$sessionId\"")
                add("\"kind\":\"$sealedKind\"")
                if (sealedSource != null) add("\"source\":\"$sealedSource\"")
                if (requestId != null) add("\"request_id\":\"$requestId\"")
                if (questionId != null) add("\"question_id\":\"$questionId\"")
            }.joinToString(",")
        val inner =
            "{\"title\":\"Hermes\",\"subtitle\":\"$profile\",\"body\":\"$body\"," +
                "\"thread_id\":\"$sessionId\",\"hermes\":{$sealedMetaFields},\"issued_at\":1700000000}"
        val nonce = ByteArray(12) { 0x07 }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(previewKeyBytes, "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD("hermes-preview-v1:$installId".toByteArray(Charsets.UTF_8))
        val data = Base64.getEncoder().encodeToString(nonce + cipher.doFinal(inner.toByteArray(Charsets.UTF_8)))
        val publicMetaFields =
            buildList {
                add("\"session_id\":\"$sessionId\"")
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

    @Test
    fun reconcileUsesActiveApiWhenPushTargetsSelectedConnection() =
        runBlocking {
            val activeService = mockk<HermesApiService>()
            coEvery {
                activeService.getSessionMessages(
                    sessionId = "sess-1",
                    limit = 10,
                    offset = 0,
                    order = "latest",
                    includeCompacted = true,
                    profile = "work",
                )
            } returns
                Response.success(
                    SessionMessagesResponse(
                        messages =
                            listOf(
                                SessionMessage(id = 11, role = "user", content = JsonPrimitive("hi")),
                                SessionMessage(id = 42, role = "assistant", content = JsonPrimitive("hello")),
                            ),
                    ),
                )

            val pushOwner = DataScope("gw-1", "https://hermes.lan/", "work")
            val activeScope = DataScope("gw-1", "https://hermes.lan", "default")

            val rowId =
                fetchLatestAssistantMessageId(
                    owner = pushOwner,
                    sessionId = "sess-1",
                    currentScope = { activeScope },
                    activeApi = { activeService },
                    connectionProfiles = { emptyList() },
                    profileToken = { "ws-ticket-should-not-be-used" },
                    authGeneration = { 0L },
                    snapshotCookies = { _, _ -> emptyList() },
                    hasNativeSession = { _, _ -> false },
                )

            assertEquals(42, rowId)
            coVerify(exactly = 1) {
                activeService.getSessionMessages(
                    sessionId = "sess-1",
                    limit = 10,
                    offset = 0,
                    order = "latest",
                    includeCompacted = true,
                    profile = "work",
                )
            }
        }

    @Test
    fun reconcileInGatedCookieModeOmitsBearerAndPreservesSubpathForCookies() =
        runBlocking {
            mockSystemServerTrust()
            CookieManager.setJarForTest(buildFakePersistentCookieJar())
            NativeSessionStore.initialize(FakeSharedPreferences())
            MockWebServer().use { server ->
                server.start()
                try {
                    val baseUrl = server.url("/hermes").toString().trimEnd('/')
                    val cookie =
                        Cookie
                            .Builder()
                            .name(SESSION_COOKIE_NAME)
                            .value("session-cookie-val")
                            .hostOnlyDomain(server.hostName)
                            .path("/hermes")
                            .build()
                    var capturedCookieUrl: HttpUrl? = null
                    server.enqueue(
                        MockResponse()
                            .setResponseCode(200)
                            .setHeader("Content-Type", "application/json")
                            .setBody("""{"messages":[{"id":55,"role":"assistant","content":"ok"}]}"""),
                    )

                    val pushOwner = DataScope("gw-other", baseUrl, "default")
                    val rowId =
                        fetchLatestAssistantMessageId(
                            owner = pushOwner,
                            sessionId = "sess-1",
                            currentScope = { DataScope("gw-selected", "https://other.lan", "default") },
                            activeApi = { error("Should not use active API for non-selected gateway") },
                            connectionProfiles = {
                                listOf(
                                    ConnectionProfile(
                                        id = "gw-other",
                                        name = "Other",
                                        baseUrl = baseUrl,
                                        wsAuthParam = "ticket",
                                    ),
                                )
                            },
                            profileToken = { "stored-ws-ticket" },
                            authGeneration = { AuthManager.authGenerationFlow.value },
                            snapshotCookies = { _, url ->
                                capturedCookieUrl = url
                                listOf(cookie).filter { it.matches(url) }
                            },
                            hasNativeSession = { _, _ -> false },
                        )

                    assertEquals(55, rowId)
                    assertEquals("/hermes/api/sessions", capturedCookieUrl?.encodedPath)
                    val request = server.takeRequest()
                    assertNull(request.getHeader("Authorization"))
                    assertEquals("$SESSION_COOKIE_NAME=session-cookie-val", request.getHeader("Cookie"))
                    assertEquals(
                        "/hermes/api/sessions/sess-1/messages?limit=10&offset=0&order=latest&include_compacted=true&profile=default",
                        request.path,
                    )
                } finally {
                    CookieManager.resetForTest()
                    NativeSessionStore.initialize(FakeSharedPreferences())
                    unmockSystemServerTrust()
                }
            }
        }

    @Test
    fun reconcileInGatedNativeSessionModeRefreshesOn401WithCurrentAuthGeneration() =
        runBlocking {
            mockSystemServerTrust()
            CookieManager.setJarForTest(buildFakePersistentCookieJar())
            NativeSessionStore.initialize(FakeSharedPreferences())
            MockWebServer().use { server ->
                server.start()
                try {
                    AuthManager.invalidateAuthGeneration()
                    val currentGen = AuthManager.authGenerationFlow.value
                    val baseUrl = server.url("/")
                    NativeSessionStore.install(
                        "gw-native",
                        baseUrl,
                        NativeTokens("expired-access", "refresh-tok", "oidc"),
                    )
                    // First messages call 401s -> NativeSessionInterceptor refreshes -> retries with new access token.
                    server.enqueue(MockResponse().setResponseCode(401))
                    server.enqueue(
                        MockResponse()
                            .setResponseCode(200)
                            .setHeader("Content-Type", "application/json")
                            .setBody(
                                """{"access_token":"fresh-access","refresh_token":"refresh-2","provider":"oidc"}""",
                            ),
                    )
                    server.enqueue(
                        MockResponse()
                            .setResponseCode(200)
                            .setHeader("Content-Type", "application/json")
                            .setBody("""{"messages":[{"id":84,"role":"assistant","content":"done"}]}"""),
                    )

                    val pushOwner = DataScope("gw-native", baseUrl.toString().trimEnd('/'), "default")
                    val rowId =
                        fetchLatestAssistantMessageId(
                            owner = pushOwner,
                            sessionId = "sess-native",
                            currentScope = { DataScope("gw-selected", "https://other.lan", "default") },
                            activeApi = { error("Should not use active API for non-selected gateway") },
                            connectionProfiles = {
                                listOf(
                                    ConnectionProfile(
                                        id = "gw-native",
                                        name = "Native",
                                        baseUrl = baseUrl.toString().trimEnd('/'),
                                        wsAuthParam = "ticket",
                                    ),
                                )
                            },
                            profileToken = { "stored-ws-ticket" },
                            authGeneration = { currentGen },
                            snapshotCookies = { _, _ -> emptyList() },
                            hasNativeSession = { id, url -> NativeSessionStore.getSession(id, url) != null },
                        )

                    assertEquals(84, rowId)
                    val first = server.takeRequest()
                    assertEquals("Bearer expired-access", first.getHeader("Authorization"))
                    val refresh = server.takeRequest()
                    assertEquals("/auth/native/refresh", refresh.path)
                    val retry = server.takeRequest()
                    assertEquals("Bearer fresh-access", retry.getHeader("Authorization"))
                } finally {
                    CookieManager.resetForTest()
                    NativeSessionStore.initialize(FakeSharedPreferences())
                    unmockSystemServerTrust()
                }
            }
        }

    @Test
    fun reconcileInLoopbackTokenModeSendsBearerToken() =
        runBlocking {
            mockSystemServerTrust()
            CookieManager.setJarForTest(buildFakePersistentCookieJar())
            NativeSessionStore.initialize(FakeSharedPreferences())
            MockWebServer().use { server ->
                server.start()
                try {
                    val baseUrl = server.url("/").toString().trimEnd('/')
                    server.enqueue(
                        MockResponse()
                            .setResponseCode(200)
                            .setHeader("Content-Type", "application/json")
                            .setBody("""{"messages":[{"id":91,"role":"assistant","content":"ok"}]}"""),
                    )

                    val pushOwner = DataScope("gw-loopback", baseUrl, "default")
                    val rowId =
                        fetchLatestAssistantMessageId(
                            owner = pushOwner,
                            sessionId = "sess-tok",
                            currentScope = { DataScope("gw-selected", "https://other.lan", "default") },
                            activeApi = { error("Should not use active API for non-selected gateway") },
                            connectionProfiles = {
                                listOf(
                                    ConnectionProfile(
                                        id = "gw-loopback",
                                        name = "Loopback",
                                        baseUrl = baseUrl,
                                        wsAuthParam = "token",
                                    ),
                                )
                            },
                            profileToken = { "loopback-bearer-secret" },
                            authGeneration = { AuthManager.authGenerationFlow.value },
                            snapshotCookies = { _, _ -> emptyList() },
                            hasNativeSession = { _, _ -> false },
                        )

                    assertEquals(91, rowId)
                    val request = server.takeRequest()
                    assertEquals("Bearer loopback-bearer-secret", request.getHeader("Authorization"))
                } finally {
                    CookieManager.resetForTest()
                    NativeSessionStore.initialize(FakeSharedPreferences())
                    unmockSystemServerTrust()
                }
            }
        }

    @Test
    fun subagentReplyRespectsSubagentToggleWhilePreservingParentRepliesAndRequests() =
        runBlocking {
            val store = makeStore()
            var replyAlertsEnabled = true
            var subagentReplyAlertsEnabled = false
            var reconcileCalls = 0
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
                    resolveLatestAssistantMessageId = { _, _ ->
                        reconcileCalls++
                        null
                    },
                    postAlert = { _, alert ->
                        posted.add(alert)
                        true
                    },
                )

            // Subagent reply (is_subagent=true) is suppressed before REST reconciliation.
            assertEquals(
                ConnectorPushOutcome.SUPPRESSED,
                handler.handleIncoming(
                    context,
                    "up-inst-1",
                    encryptedEnvelopeBytes(eventId = "ev-sub-1", isSubagent = true),
                ),
            )
            // Subagent agent_end reply is also suppressed.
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
            // Subagent identified only by source="subagent" is also suppressed.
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
            // Content-free subagent reply is also suppressed.
            val contentFreeSubagent =
                """{"title":"Hermes Agent","body":"New activity.","kind":"reply",""" +
                    """"hermes":{"session_id":"subagent_1","event_id":"ev-sub-cf",""" +
                    """"is_subagent":true,"private_preview_unavailable":true}}"""
            assertEquals(
                ConnectorPushOutcome.SUPPRESSED,
                handler.handleIncoming(context, "up-inst-1", contentFreeSubagent.toByteArray(Charsets.UTF_8)),
            )
            assertEquals(0, reconcileCalls)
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
            assertEquals(1, reconcileCalls)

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

    @Test
    fun subagentReplySuppressedIfToggleTurnsOffDuringRestReconcile() =
        runBlocking {
            val store = makeStore()
            var subagentReplyAlertsEnabled = true
            var posts = 0

            val handler =
                ConnectorPushDeliveryHandler(
                    storeProvider = { store },
                    coordinator = coordinator,
                    currentEnrollment = { activeEpoch },
                    isConnectionValid = { connectionValid },
                    isReplyAlertsEnabled = { true },
                    isSubagentReplyAlertsEnabled = { subagentReplyAlertsEnabled },
                    isViewingSessionInForeground = { _, _ -> false },
                    resolveLatestAssistantMessageId = { _, _ ->
                        subagentReplyAlertsEnabled = false
                        55
                    },
                    postAlert = { _, _ ->
                        posts++
                        true
                    },
                )

            val outcome =
                handler.handleIncoming(
                    context,
                    "up-inst-1",
                    encryptedEnvelopeBytes(eventId = "ev-sub-race", isSubagent = true),
                )
            assertEquals(ConnectorPushOutcome.SUPPRESSED, outcome)
            assertEquals(0, posts)
        }
}
