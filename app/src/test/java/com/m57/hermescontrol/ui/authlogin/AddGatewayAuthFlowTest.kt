package com.m57.hermescontrol.ui.authlogin

import android.app.Application
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.config.ConnectionProfile
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.remote.CustomHeaders
import com.m57.hermescontrol.data.remote.LoginKeepAliveService
import com.m57.hermescontrol.data.remote.LoopbackCallbackServer
import com.m57.hermescontrol.data.remote.NativeCallback
import com.m57.hermescontrol.data.remote.NativeSessionInterceptor
import com.m57.hermescontrol.data.remote.NativeTokens
import com.m57.hermescontrol.data.remote.OkHttpProvider
import com.m57.hermescontrol.data.remote.ScopedServerHeaders
import com.m57.hermescontrol.data.remote.ServerHeadersInterceptor
import com.m57.hermescontrol.data.session.ProfileSwitchCoordinator
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class AddGatewayAuthFlowTest {
    private val app = mockk<Application>(relaxed = true)
    private val activeJar = mockk<CookieJar>()
    private lateinit var model: AuthLoginViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        mockkObject(AuthManager, OkHttpProvider, ProfileSwitchCoordinator)
        every { AuthManager.getSelectedProfileId() } returns "active"
        every { AuthManager.getToken() } returns null
        every { AuthManager.authGenerationFlow } returns MutableStateFlow(7L)
        every { OkHttpProvider.probe } returns OkHttpClient.Builder().cookieJar(activeJar).build()
        every { app.getString(R.string.connect_error_401) } returns "Wrong credentials"
        model = AuthLoginViewModel(app, addGateway = true)
        model.refreshForSelectedConnection()
    }

    @After
    fun tearDown() {
        model.clearConnectionState()
        Dispatchers.resetMain()
        unmockkAll()
    }

    @Test
    fun `password login stages cookies and only promotes the new profile after ticket mint`() =
        runBlocking {
            MockWebServer().use { gateway ->
                val pendingProfile = slot<ConnectionProfile>()
                val pendingCookies = slot<List<Cookie>>()
                coEvery {
                    ProfileSwitchCoordinator.addConnectionProfile(
                        capture(pendingProfile),
                        "active",
                        any(),
                        "ws",
                        capture(pendingCookies),
                        7L,
                    )
                } returns true
                discoverPassword(gateway)
                coVerify(
                    exactly = 0,
                ) { ProfileSwitchCoordinator.addConnectionProfile(any(), any(), any(), any(), any(), any(), any()) }

                gateway.enqueue(MockResponse().addHeader("Set-Cookie", "hermes_session_at=candidate; Path=/"))
                gateway.enqueue(MockResponse().setBody("""{"ticket":"ws"}"""))
                model.connect()
                withTimeout(5000) { model.uiState.first { it.connectionSuccess } }

                assertEquals("localhost", pendingProfile.captured.name)
                assertEquals(gateway.url("/").toString(), pendingProfile.captured.baseUrl)
                assertEquals("ticket", pendingProfile.captured.wsAuthParam)
                assertEquals("candidate", pendingCookies.captured.single().value)
                assertEquals("/auth/password-login", gateway.takeRequest(3, TimeUnit.SECONDS)?.path)
                val mint = gateway.takeRequest(3, TimeUnit.SECONDS)
                assertEquals("/api/auth/ws-ticket", mint?.path)
                assertEquals("hermes_session_at=candidate", mint?.getHeader("Cookie"))
                verify(exactly = 0) { activeJar.loadForRequest(any()) }
                verify(exactly = 0) { activeJar.saveFromResponse(any(), any()) }
                verify(exactly = 0) { AuthManager.setBaseUrl(any()) }
                verify(exactly = 0) { AuthManager.setToken(any()) }
            }
        }

    @Test
    fun `failed sign-in stays in the draft and changing the URL clears credentials`() =
        runBlocking {
            MockWebServer().use { gateway ->
                assertEquals("", model.uiState.value.baseUrl)
                discoverPassword(gateway)
                gateway.enqueue(MockResponse().setResponseCode(401))
                model.connect()
                withTimeout(5000) { model.uiState.first { it.errorMessage == "Wrong credentials" } }

                assertFalse(model.uiState.value.connectionSuccess)
                assertEquals("alice", model.uiState.value.username)
                assertEquals(DashboardAuthMode.BASIC_AUTH, model.uiState.value.authMode)
                coVerify(
                    exactly = 0,
                ) { ProfileSwitchCoordinator.addConnectionProfile(any(), any(), any(), any(), any(), any(), any()) }
                verify(exactly = 0) { activeJar.loadForRequest(any()) }
                verify(exactly = 0) { activeJar.saveFromResponse(any(), any()) }

                model.onBaseUrlChange("https://other.example")
                assertEquals("", model.uiState.value.username)
                assertEquals("", model.uiState.value.password)
                assertNull(model.uiState.value.authMode)
            }
        }

    @Test
    fun `draft cookies are not sent to another port or scheme on the same host`() {
        val url = "https://example.com:9443/hermes/".toHttpUrl()
        val jar = AddGatewayCookies(url)
        val cookie = checkNotNull(Cookie.parse(url, "hermes_session_at=candidate; Path=/hermes"))
        jar.saveFromResponse(url, listOf(cookie))
        assertEquals(listOf(cookie), jar.loadForRequest(url))
        assertEquals(emptyList<Cookie>(), jar.loadForRequest("https://example.com/hermes/".toHttpUrl()))
        assertEquals(emptyList<Cookie>(), jar.loadForRequest("http://example.com:9443/hermes/".toHttpUrl()))
        assertEquals(emptyList<Cookie>(), jar.loadForRequest("https://example.com:9443/else/".toHttpUrl()))
    }

    @Test
    fun `token discovered by the probe is checked and saved without another tap`() =
        runBlocking {
            MockWebServer().use { gateway ->
                coEvery {
                    ProfileSwitchCoordinator.addConnectionProfile(any(), "active", any(), "embedded", emptyList(), 7L)
                } returns true
                gateway.enqueue(MockResponse().setBody("""{"auth_required":false}"""))
                gateway.enqueue(MockResponse().setBody("""window.__HERMES_SESSION_TOKEN__ = "embedded";"""))
                gateway.enqueue(MockResponse().setBody("""{"sessions":[]}"""))

                model.onBaseUrlChange(gateway.url("/").toString())
                model.probe()
                withTimeout(5000) { model.uiState.first { it.connectionSuccess } }

                assertEquals(3, gateway.requestCount)
                assertEquals("/api/status", gateway.takeRequest(3, TimeUnit.SECONDS)?.path)
                assertEquals("/", gateway.takeRequest(3, TimeUnit.SECONDS)?.path)
                assertEquals("Bearer embedded", gateway.takeRequest(3, TimeUnit.SECONDS)?.getHeader("Authorization"))
                coVerify(exactly = 1) {
                    ProfileSwitchCoordinator.addConnectionProfile(
                        match {
                            it.wsAuthParam == "token"
                        },
                        "active",
                        any(),
                        "embedded",
                        emptyList(),
                        7L,
                    )
                }
            }
        }

    @Test
    fun `native OIDC sends scoped custom headers and promotes only the candidate bearer`() =
        runBlocking {
            MockWebServer().use { gateway ->
                val base = gateway.url("/hermes/")
                val scope = ScopedServerHeaders(base, CustomHeaders.parse(listOf("X-Gateway-Key" to "candidate-key")))
                val activeScopeReads = AtomicInteger()
                val activeNative =
                    NativeSessionInterceptor(
                        refreshClient = { error("The current gateway must not refresh during candidate sign-in") },
                        activeScope = {
                            activeScopeReads.incrementAndGet()
                            null
                        },
                    )
                every { OkHttpProvider.nativeSessionInterceptor } returns activeNative
                every { OkHttpProvider.probe } returns
                    OkHttpClient
                        .Builder()
                        .cookieJar(activeJar)
                        .addInterceptor(activeNative)
                        .addNetworkInterceptor(ServerHeadersInterceptor { url -> scope.takeIf { it.contains(url) } })
                        .build()

                val listener = mockk<LoopbackCallbackServer>()
                mockkObject(LoginKeepAliveService.Companion, LoopbackCallbackServer.Companion)
                every { LoopbackCallbackServer.open() } returns listener
                every { listener.redirectUri } returns "http://127.0.0.1:5000/callback"
                every { listener.close() } just Runs
                every { LoginKeepAliveService.start(app) } just Runs
                every { LoginKeepAliveService.stop(app) } just Runs
                coEvery { listener.awaitCallback(any(), BROWSER_LOGIN_TIMEOUT_MS) } returns NativeCallback.Code("code")
                val tokens = slot<NativeTokens>()
                coEvery {
                    ProfileSwitchCoordinator.addConnectionProfile(
                        any(),
                        "active",
                        base,
                        "ws",
                        emptyList(),
                        7L,
                        capture(tokens),
                    )
                } returns true

                gateway.enqueue(
                    MockResponse().setBody(
                        """{"auth_required":true,"auth_providers":["oidc"],"auth_flows":["native_pkce"]}""",
                    ),
                )
                gateway.enqueue(MockResponse().setResponseCode(404))
                gateway.enqueue(
                    MockResponse().setBody("""{"access_token":"access","refresh_token":"refresh","provider":"oidc"}"""),
                )
                gateway.enqueue(MockResponse().setBody("""{"ticket":"ws"}"""))

                model.onBaseUrlChange(base.toString())
                model.probe()
                withTimeout(5000) { model.uiState.first { it.authMode == DashboardAuthMode.BROWSER } }
                model.startBrowserLogin {}
                withTimeout(5000) { model.uiState.first { it.connectionSuccess } }

                assertEquals("access", tokens.captured.accessToken)
                assertEquals("refresh", tokens.captured.refreshToken)
                assertEquals(0, activeScopeReads.get())
                val calls = List(4) { checkNotNull(gateway.takeRequest(3, TimeUnit.SECONDS)) }
                assertEquals(
                    listOf(
                        "/hermes/api/status",
                        "/hermes/api/auth/providers",
                        "/hermes/auth/native/token",
                        "/hermes/api/auth/ws-ticket",
                    ),
                    calls.map { it.path },
                )
                calls.forEach { request ->
                    assertEquals("candidate-key", request.getHeader("X-Gateway-Key"))
                    assertNull(request.getHeader("Cookie"))
                }
                assertNull(calls[2].getHeader("Authorization"))
                assertEquals("Bearer access", calls[3].getHeader("Authorization"))
                verify(exactly = 0) { AuthManager.setToken(any()) }
            }
        }

    @Test
    fun `session-token gated gateway routes to token mode and promotes with wsAuthParam token`() =
        runBlocking {
            MockWebServer().use { gateway ->
                val pendingProfile = slot<ConnectionProfile>()
                coEvery {
                    ProfileSwitchCoordinator.addConnectionProfile(
                        capture(pendingProfile),
                        "active",
                        any(),
                        "deploy-secret-token",
                        emptyList(),
                        7L,
                    )
                } returns true

                gateway.enqueue(
                    MockResponse().setBody(
                        """{"auth_required":true,"auth_providers":["session-token"],"auth_flows":["cookie"]}""",
                    ),
                )
                gateway.enqueue(MockResponse().setBody("""{"providers":[]}"""))
                gateway.enqueue(MockResponse().setBody("""{"sessions":[]}"""))

                model.onBaseUrlChange(gateway.url("/").toString())
                model.probe()
                withTimeout(5000) { model.uiState.first { it.authMode == DashboardAuthMode.TOKEN_ONLY } }

                model.onTokenChange("deploy-secret-token")
                model.connect()
                withTimeout(5000) { model.uiState.first { it.connectionSuccess } }

                assertEquals("token", pendingProfile.captured.wsAuthParam)
                assertEquals("/api/status", gateway.takeRequest(3, TimeUnit.SECONDS)?.path)
                assertEquals("/api/auth/providers", gateway.takeRequest(3, TimeUnit.SECONDS)?.path)
                val sessions = checkNotNull(gateway.takeRequest(3, TimeUnit.SECONDS))
                assertEquals("/api/sessions", sessions.requestUrl?.encodedPath)
                assertEquals("Bearer deploy-secret-token", sessions.getHeader("Authorization"))
            }
        }

    private suspend fun discoverPassword(gateway: MockWebServer) {
        gateway.enqueue(MockResponse().setBody("""{"auth_required":true,"auth_providers":["basic"]}"""))
        gateway.enqueue(MockResponse().setResponseCode(404)) // Fall back to the status provider names.
        model.onBaseUrlChange(gateway.url("/").toString())
        model.probe()
        withTimeout(5000) { model.uiState.first { it.authMode == DashboardAuthMode.BASIC_AUTH } }
        assertEquals("/api/status", gateway.takeRequest(3, TimeUnit.SECONDS)?.path)
        assertEquals("/api/auth/providers", gateway.takeRequest(3, TimeUnit.SECONDS)?.path)
        model.onUsernameChange("alice")
        model.onPasswordChange("pass")
    }
}
