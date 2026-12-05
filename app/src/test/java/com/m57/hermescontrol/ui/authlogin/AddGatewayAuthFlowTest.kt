package com.m57.hermescontrol.ui.authlogin

import android.app.Application
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.config.ConnectionProfile
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.remote.OkHttpProvider
import com.m57.hermescontrol.data.session.ProfileSwitchCoordinator
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
                    )
                } returns true
                discoverPassword(gateway)
                coVerify(
                    exactly = 0,
                ) { ProfileSwitchCoordinator.addConnectionProfile(any(), any(), any(), any(), any()) }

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
                ) { ProfileSwitchCoordinator.addConnectionProfile(any(), any(), any(), any(), any()) }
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
                    ProfileSwitchCoordinator.addConnectionProfile(any(), "active", any(), "embedded", emptyList())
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
                    )
                }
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
