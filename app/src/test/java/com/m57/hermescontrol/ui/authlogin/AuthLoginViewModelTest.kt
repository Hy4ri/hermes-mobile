package com.m57.hermescontrol.ui.authlogin

import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.config.ConnectionProfile
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.CertificateBindings
import com.m57.hermescontrol.data.remote.ClientCertificates
import com.m57.hermescontrol.data.remote.HermesApiService
import com.m57.hermescontrol.data.remote.OkHttpProvider
import com.m57.hermescontrol.data.remote.ServerEndpoint
import com.m57.hermescontrol.data.remote.ServerTrust
import com.m57.hermescontrol.data.remote.await
import com.m57.hermescontrol.data.session.ProfileSwitchCoordinator
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Response
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class AuthLoginViewModelTest {
    private lateinit var viewModel: AuthLoginViewModel
    private val app = mockk<Application>(relaxed = true)
    private val mockProbeClient = mockk<OkHttpClient>(relaxed = true)
    private val context = mockk<Context>(relaxed = true)
    private var permissionGranted = false

    @Before
    fun setup() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        mockkObject(AuthManager)
        every { AuthManager.getBaseUrl() } returns "https://127.0.0.1:9119/"
        every { AuthManager.getConnectionProfiles() } returns emptyList()

        mockkObject(OkHttpProvider)
        every { OkHttpProvider.probe } returns mockProbeClient
        mockkStatic(ContextCompat::class)
        every {
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_LOCAL_NETWORK)
        } answers { if (permissionGranted) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED }

        mockkStatic(Log::class)
        mockkStatic("com.m57.hermescontrol.data.remote.CallExtKt")
        every { android.util.Log.w(any(), any<String>()) } returns 0
        every { android.util.Log.d(any(), any()) } returns 0

        every { app.getString(R.string.auth_login_error_unreachable) } returns "Dashboard unreachable"
        every { app.getString(R.string.auth_login_error_certificate_untrusted) } returns "Untrusted server certificate"
        every { app.getString(R.string.auth_login_error_certificate_restart) } returns "Restart required for user CAs"
        every { app.getString(R.string.auth_login_error_certificate_failed) } returns "Server certificate failed"
        every { app.getString(R.string.mtls_prompt_connection_error) } returns "mTLS client certificate required"
        every { app.getString(R.string.connect_error_lan_permission_denied) } returns "LAN denied"

        viewModel = AuthLoginViewModel(app)
    }

    @After
    fun teardown() {
        viewModel.clearConnectionState()
        Dispatchers.resetMain()
        unmockkAll()
    }

    @Test
    fun `onBaseUrlChange updates baseUrl and clears error and auth mode`() {
        viewModel.onBaseUrlChange(" https://192.168.1.100:9119/ ")

        val state = viewModel.uiState.value
        assertEquals("https://192.168.1.100:9119/", state.baseUrl)
        assertNull(state.errorMessage)
        assertNull(state.authMode)
    }

    @Test
    fun `onBaseUrlChange with http sets transport warning`() {
        viewModel.onBaseUrlChange("http://127.0.0.1:9119/")

        val state = viewModel.uiState.value
        assertEquals("http://127.0.0.1:9119/", state.baseUrl)
        assertEquals(ServerEndpoint.CLEARTEXT_WARNING, state.transportWarning)
        assertNull(state.errorMessage)
        assertNull(state.authMode)
    }

    @Test
    fun `LAN probe waits for permission and grant resumes exactly once`() =
        runBlocking {
            viewModel.sdkVersion = 37
            viewModel.onBaseUrlChange("http://10.23.45.67:9119/")
            val call = mockk<okhttp3.Call>()
            every { mockProbeClient.newCall(any()) } returns call
            coEvery { call.await() } throws IOException("offline")
            viewModel.requestProbe(context)
            withTimeout(5000) { viewModel.uiState.first { it.lanPermissionNeeded } }
            verify(exactly = 0) { mockProbeClient.newCall(any()) }
            permissionGranted = true
            viewModel.onLanPermissionResult(true)
            withTimeout(5000) { viewModel.uiState.first { it.errorMessage == "Dashboard unreachable" } }
            viewModel.onLanPermissionResult(true)
            verify(exactly = 1) { mockProbeClient.newCall(any()) }
            assertFalse(viewModel.uiState.value.lanPermissionNeeded)
        }

    @Test
    fun `already granted LAN permission probes without another prompt`() =
        runBlocking {
            viewModel.sdkVersion = 37
            permissionGranted = true
            viewModel.onBaseUrlChange("http://10.23.45.67:9119/")
            val call = mockk<okhttp3.Call>()
            every { mockProbeClient.newCall(any()) } returns call
            coEvery { call.await() } throws IOException("offline")
            viewModel.requestProbe(context)
            withTimeout(5000) { viewModel.uiState.first { it.errorMessage == "Dashboard unreachable" } }
            assertFalse(viewModel.uiState.value.lanPermissionNeeded)
            verify(exactly = 1) { mockProbeClient.newCall(any()) }
        }

    @Test
    fun `connect and browser login cannot bypass a denied LAN permission`() =
        runBlocking {
            viewModel.sdkVersion = 37
            viewModel.onBaseUrlChange("http://10.23.45.67:9119/")
            viewModel.requestConnect(context)
            withTimeout(5000) { viewModel.uiState.first { it.lanPermissionNeeded } }
            viewModel.onLanPermissionResult(false)
            assertEquals("LAN denied", viewModel.uiState.value.errorMessage)
            assertFalse(viewModel.uiState.value.isLoading)
            var browserOpened = false
            viewModel.requestBrowserLogin(context) { browserOpened = true }
            withTimeout(5000) { viewModel.uiState.first { it.lanPermissionNeeded } }
            viewModel.onLanPermissionResult(false)
            assertFalse(browserOpened)
            verify(exactly = 0) { mockProbeClient.newCall(any()) }
        }

    @Test
    fun `denial preserves credentials and retry prompts again`() =
        runBlocking {
            viewModel.sdkVersion = 37
            viewModel.onBaseUrlChange("http://10.23.45.67:9119/")
            viewModel.onPasswordChange("keep me")
            viewModel.requestProbe(context)
            withTimeout(5000) { viewModel.uiState.first { it.lanPermissionNeeded } }
            viewModel.onLanPermissionResult(false)
            assertEquals("LAN denied", viewModel.uiState.value.errorMessage)
            assertEquals("keep me", viewModel.uiState.value.password)
            assertFalse(viewModel.uiState.value.lanPermissionNeeded)
            verify(exactly = 0) { mockProbeClient.newCall(any()) }
            viewModel.requestProbe(context)
            withTimeout(5000) { viewModel.uiState.first { it.lanPermissionNeeded } }
            assertEquals("keep me", viewModel.uiState.value.password)
        }

    @Test
    fun `old Android loopback and public endpoints skip LAN gate`() =
        runBlocking {
            val call = mockk<okhttp3.Call>()
            every { mockProbeClient.newCall(any()) } returns call
            coEvery { call.await() } throws IOException("offline")
            viewModel.sdkVersion = 36
            viewModel.onBaseUrlChange("http://10.23.45.67:9119/")
            viewModel.requestProbe(context)
            withTimeout(5000) { viewModel.uiState.first { it.errorMessage == "Dashboard unreachable" } }
            assertFalse(viewModel.uiState.value.lanPermissionNeeded)
            viewModel.sdkVersion = 37
            viewModel.onBaseUrlChange("http://127.0.0.1:9119/")
            viewModel.requestProbe(context)
            withTimeout(5000) { viewModel.uiState.first { it.errorMessage == "Dashboard unreachable" } }
            assertFalse(viewModel.uiState.value.lanPermissionNeeded)
            viewModel.onBaseUrlChange("http://8.8.8.8:9119/")
            viewModel.requestProbe(context)
            withTimeout(5000) { viewModel.uiState.first { it.errorMessage == "Dashboard unreachable" } }
            assertFalse(viewModel.uiState.value.lanPermissionNeeded)
            verify(exactly = 3) { mockProbeClient.newCall(any()) }
        }

    @Test
    fun `editing URL or leaving cancels stale grant`() =
        runBlocking {
            viewModel.sdkVersion = 37
            viewModel.onBaseUrlChange("http://10.23.45.67:9119/")
            viewModel.requestProbe(context)
            withTimeout(5000) { viewModel.uiState.first { it.lanPermissionNeeded } }
            viewModel.onBaseUrlChange("http://127.0.0.1:9119/")
            viewModel.onLanPermissionResult(true)
            assertFalse(viewModel.uiState.value.lanPermissionNeeded)
            viewModel.onBaseUrlChange("http://10.23.45.67:9119/")
            viewModel.requestProbe(context)
            withTimeout(5000) { viewModel.uiState.first { it.lanPermissionNeeded } }
            viewModel.clearConnectionState()
            viewModel.onLanPermissionResult(true)
            verify(exactly = 0) { mockProbeClient.newCall(any()) }
        }

    @Test
    fun `saved profile gates its own URL instead of selected URL`() =
        runBlocking {
            viewModel.sdkVersion = 37
            val profile = ConnectionProfile(id = "lan", name = "LAN", baseUrl = "http://10.23.45.67:9119/")
            every { AuthManager.getConnectionProfiles() } returns listOf(profile)
            every { AuthManager.getProfileToken("lan") } returns "saved-token"
            viewModel.loadLoggedInProfiles()
            viewModel.requestExistingProfile(context, "lan")
            withTimeout(5000) { viewModel.uiState.first { it.lanPermissionNeeded } }
            assertFalse(viewModel.uiState.value.connectionSuccess)
            viewModel.onLanPermissionResult(false)
            assertEquals("LAN denied", viewModel.uiState.value.errorMessage)
        }

    @Test
    fun `probe when status probe throws IOException updates error state`() {
        val mockCall = mockk<okhttp3.Call>()
        every { mockProbeClient.newCall(any()) } returns mockCall
        coEvery { mockCall.await() } throws IOException("Connection refused")

        viewModel.probe()

        val state = runBlocking { viewModel.uiState.first { !it.probing } }
        assertFalse(state.probing)
        assertNull(state.authMode)
        assertEquals("Dashboard unreachable", state.errorMessage)
    }

    @Test
    fun `probe when status probe returns unsuccessful updates error state`() {
        val mockCall = mockk<okhttp3.Call>()
        val mockResponse = mockk<Response>()
        every { mockProbeClient.newCall(any()) } returns mockCall
        coEvery { mockCall.await() } returns mockResponse
        every { mockResponse.isSuccessful } returns false

        viewModel.probe()

        val state = runBlocking { viewModel.uiState.first { !it.probing } }
        assertFalse(state.probing)
        assertNull(state.authMode)
        assertEquals("Dashboard unreachable", state.errorMessage)
    }

    @Test
    fun `missing or rejected client certificate uses the same prompt and localized error`() =
        runBlocking {
            for (alert in listOf(
                "TLSV1_ALERT_CERTIFICATE_REQUIRED",
                "SSLV3_ALERT_BAD_CERTIFICATE",
                "TLSV1_ALERT_UNKNOWN_CA",
            )) {
                val call = mockk<okhttp3.Call>()
                every { mockProbeClient.newCall(any()) } returns call
                coEvery { call.await() } throws IOException("OkHttp wrapper", javax.net.ssl.SSLProtocolException(alert))
                viewModel.probe()
                val state = viewModel.uiState.first { !it.probing }
                withTimeout(5000) { viewModel.certificatePrompt.state.first { it.origin != null } }
                assertEquals("mTLS client certificate required", state.errorMessage)
                assertEquals(
                    "https://127.0.0.1:9119/",
                    viewModel.certificatePrompt.state.value.origin
                        .toString(),
                )
                viewModel.clearConnectionState()
                assertNull(viewModel.certificatePrompt.state.value.origin)
            }
        }

    @Test
    fun `dismissal preserves the mTLS error and only a manual probe offers the prompt again`() =
        runBlocking {
            val call = mockk<okhttp3.Call>()
            every { mockProbeClient.newCall(any()) } returns call
            coEvery { call.await() } throws javax.net.ssl.SSLProtocolException("SSLV3_ALERT_BAD_CERTIFICATE")
            viewModel.probe()
            viewModel.uiState.first { !it.probing }
            withTimeout(5000) { viewModel.certificatePrompt.state.first { it.origin != null } }
            viewModel.certificatePrompt.reset()
            assertNull(viewModel.certificatePrompt.state.value.origin)
            assertEquals("mTLS client certificate required", viewModel.uiState.value.errorMessage)
            verify(exactly = 1) { mockProbeClient.newCall(any()) }
            viewModel.probe()
            viewModel.uiState.first { !it.probing }
            withTimeout(5000) { viewModel.certificatePrompt.state.first { it.origin != null } }
            assertEquals("https://127.0.0.1:9119/".toHttpUrl(), viewModel.certificatePrompt.state.value.origin)
            verify(exactly = 2) { mockProbeClient.newCall(any()) }
        }

    @Test
    fun `server certificate verification failure reports untrusted certificate without mTLS dialog`() {
        mockkObject(ServerTrust)
        every { ServerTrust.activeOrFalse } returns false
        every { ServerTrust.enabledOrFalse } returns false
        val call = mockk<okhttp3.Call>()
        every { mockProbeClient.newCall(any()) } returns call
        coEvery { call.await() } throws javax.net.ssl.SSLHandshakeException("CERTIFICATE_VERIFY_FAILED")
        viewModel.probe()
        val state = runBlocking { viewModel.uiState.first { !it.probing } }
        assertEquals("Untrusted server certificate", state.errorMessage)
        assertEquals(true, state.serverCertificateError)
        assertNull(viewModel.certificatePrompt.state.value.origin)

        viewModel.onBaseUrlChange("https://127.0.0.1:9120/")
        assertFalse(viewModel.uiState.value.serverCertificateError)
    }

    @Test
    fun `server certificate failure prompts restart when user CAs are saved but not yet active`() {
        mockkObject(ServerTrust)
        every { ServerTrust.activeOrFalse } returns false
        every { ServerTrust.enabledOrFalse } returns true
        val call = mockk<okhttp3.Call>()
        every { mockProbeClient.newCall(any()) } returns call
        coEvery { call.await() } throws
            javax.net.ssl.SSLHandshakeException("Trust anchor for certification path not found")
        viewModel.probe()
        val state = runBlocking { viewModel.uiState.first { !it.probing } }
        assertEquals("Restart required for user CAs", state.errorMessage)
        assertEquals(true, state.serverCertificateError)
        assertNull(viewModel.certificatePrompt.state.value.origin)
    }

    @Test
    fun `untrusted server cert reports verification failure when user CAs are already active`() {
        mockkObject(ServerTrust)
        every { ServerTrust.activeOrFalse } returns true
        every { ServerTrust.enabledOrFalse } returns true
        val call = mockk<okhttp3.Call>()
        every { mockProbeClient.newCall(any()) } returns call
        coEvery { call.await() } throws javax.net.ssl.SSLHandshakeException("CERTIFICATE_VERIFY_FAILED")
        viewModel.probe()
        val state = runBlocking { viewModel.uiState.first { !it.probing } }
        assertEquals("Server certificate failed", state.errorMessage)
        assertEquals(true, state.serverCertificateError)
        assertNull(viewModel.certificatePrompt.state.value.origin)
    }

    @Test
    fun `hostname mismatch reports verification failure without suggesting user CA toggle`() {
        mockkObject(ServerTrust)
        every { ServerTrust.activeOrFalse } returns false
        every { ServerTrust.enabledOrFalse } returns false
        val call = mockk<okhttp3.Call>()
        every { mockProbeClient.newCall(any()) } returns call
        coEvery { call.await() } throws javax.net.ssl.SSLPeerUnverifiedException("Hostname 127.0.0.1 not verified")
        viewModel.probe()
        val state = runBlocking { viewModel.uiState.first { !it.probing } }
        assertEquals("Server certificate failed", state.errorMessage)
        assertFalse(state.serverCertificateError)
        assertNull(viewModel.certificatePrompt.state.value.origin)
    }

    @Test
    fun `non-certificate TLS transport error retains unreachable path without certificate dialog`() {
        val call = mockk<okhttp3.Call>()
        every { mockProbeClient.newCall(any()) } returns call
        coEvery { call.await() } throws javax.net.ssl.SSLHandshakeException("Connection closed by peer")
        viewModel.probe()
        val state = runBlocking { viewModel.uiState.first { !it.probing } }
        assertEquals("Dashboard unreachable", state.errorMessage)
        assertFalse(state.serverCertificateError)
        assertNull(viewModel.certificatePrompt.state.value.origin)
    }

    @Test
    fun `the same alert during later homepage token discovery does not offer the dialog`() {
        val statusCall = mockk<okhttp3.Call>()
        val homepageCall = mockk<okhttp3.Call>()
        every { mockProbeClient.newCall(match { it.url.encodedPath == "/api/status" }) } returns statusCall
        every { mockProbeClient.newCall(match { it.url.encodedPath == "/" }) } returns homepageCall
        val response = mockk<Response>()
        every { response.isSuccessful } returns true
        every { response.body.string() } returns """{"auth_required":false}"""
        every { response.close() } just Runs
        coEvery { statusCall.await() } returns response
        coEvery { homepageCall.await() } throws javax.net.ssl.SSLProtocolException("TLSV1_ALERT_CERTIFICATE_REQUIRED")
        viewModel.probe()
        val state = runBlocking { viewModel.uiState.first { !it.probing } }
        assertEquals(DashboardAuthMode.TOKEN_ONLY, state.authMode)
        io.mockk.coVerify(exactly = 1) { homepageCall.await() }
        assertNull(viewModel.certificatePrompt.state.value.origin)
    }

    @Test
    fun `ungated probe fetches prefixed homepage and extracts session token`() =
        runBlocking {
            viewModel.onBaseUrlChange("https://example.com/hermes/")
            val statusCall = mockk<okhttp3.Call>()
            val homepageCall = mockk<okhttp3.Call>()
            every {
                mockProbeClient.newCall(
                    match { it.url.toString() == "https://example.com/hermes/api/status" },
                )
            } returns
                statusCall
            every { mockProbeClient.newCall(match { it.url.toString() == "https://example.com/hermes/" }) } returns
                homepageCall
            val status = mockk<Response>(relaxed = true)
            every { status.isSuccessful } returns true
            every { status.body.string() } returns """{"auth_required":false}"""
            val homepage = mockk<Response>(relaxed = true)
            every { homepage.body.string() } returns
                """<script>window.__HERMES_SESSION_TOKEN__="session-1687";</script>"""
            coEvery { statusCall.await() } returns status
            coEvery { homepageCall.await() } returns homepage

            viewModel.probe()
            val state = withTimeout(5_000) { viewModel.uiState.first { !it.probing } }
            assertEquals(DashboardAuthMode.TOKEN_ONLY, state.authMode)
            assertEquals("session-1687", state.token)
            io.mockk.coVerify(exactly = 1) { homepageCall.await() }
        }

    @Test
    fun `missing embedded token keeps manual token entry available`() =
        runBlocking {
            val call = mockk<okhttp3.Call>()
            every { mockProbeClient.newCall(any()) } returns call
            val status = mockk<Response>(relaxed = true)
            every { status.isSuccessful } returns true
            every { status.body.string() } returns """{"auth_required":false}"""
            val homepage = mockk<Response>(relaxed = true)
            every { homepage.body.string() } returns "<html>No embedded token</html>"
            coEvery { call.await() } returnsMany listOf(status, homepage)
            viewModel.onTokenChange("pasted-token")

            viewModel.probe()
            val state = withTimeout(5_000) { viewModel.uiState.first { !it.probing } }
            assertEquals(DashboardAuthMode.TOKEN_ONLY, state.authMode)
            assertEquals("pasted-token", state.token)
            io.mockk.coVerify(exactly = 2) { call.await() }

            every { AuthManager.setBaseUrl(any()) } just Runs
            every { AuthManager.setToken(any()) } just Runs
            every { AuthManager.setSessionCookie(any()) } just Runs
            every { AuthManager.setWsAuthParam(any()) } just Runs
            every { AuthManager.getSelectedProfileId() } returns null
            val api = mockk<HermesApiService>()
            mockkObject(ApiClient, ProfileSwitchCoordinator)
            every { ApiClient.createTempService(any(), "pasted-token") } returns api
            coEvery { api.getSessions() } returns retrofit2.Response.success(mockk(relaxed = true))
            coEvery { ProfileSwitchCoordinator.switchConnectionProfile(any()) } just Runs

            viewModel.connect()
            withTimeout(5_000) { viewModel.uiState.first { it.connectionSuccess } }
            verify { AuthManager.setToken("pasted-token") }
            verify { AuthManager.setSessionCookie(null) }
            verify { AuthManager.setWsAuthParam("token") }
            verify(exactly = 0) { AuthManager.setWsAuthParam("ticket") }
        }

    @Test
    fun `address edit and navigation invalidate a pending prompt`() =
        runBlocking {
            for (leave in listOf(false, true)) {
                val started = CompletableDeferred<Unit>()
                val release = CompletableDeferred<Unit>()
                val call = mockk<okhttp3.Call>()
                every { mockProbeClient.newCall(any()) } returns call
                coEvery { call.await() } coAnswers {
                    started.complete(Unit)
                    release.await()
                    throw javax.net.ssl.SSLProtocolException("TLSV1_ALERT_CERTIFICATE_REQUIRED")
                }
                viewModel.probe()
                withTimeout(5000) { started.await() }
                if (leave) viewModel.clearConnectionState() else viewModel.onBaseUrlChange("https://other.test:9443/")
                release.complete(Unit)
                withTimeout(5000) { viewModel.uiState.first { !it.probing } }
                assertNull(viewModel.certificatePrompt.state.value.origin)
            }
        }

    @Test
    fun `successful save replaces only the matching binding clears old error and preserves later failures`() =
        runBlocking {
            val origin = "https://example.test:8443/".toHttpUrl()
            val expected = mapOf(origin.toString() to "old", "https://example.test:9443/" to "other-port")
            val bindings = CertificateBindings(initial = expected, persist = { _, _ -> }, invalidate = {})
            mockkObject(ClientCertificates)
            every { ClientCertificates.state } returns bindings.state
            coEvery { ClientCertificates.verifyCandidate(origin, "candidate") } returns Unit
            every { ClientCertificates.save(origin, origin, "candidate", expected) } answers {
                bindings.save(origin, origin, "candidate", expected)
            }
            val call = mockk<okhttp3.Call>()
            every { mockProbeClient.newCall(any()) } returns call
            coEvery { call.await() } throws javax.net.ssl.SSLProtocolException("TLSV1_ALERT_UNKNOWN_CA")
            viewModel.onBaseUrlChange(origin.toString())
            viewModel.probe()
            viewModel.uiState.first { !it.probing }
            withTimeout(5000) { viewModel.certificatePrompt.state.first { it.origin != null } }
            assertEquals("mTLS client certificate required", viewModel.uiState.value.errorMessage)
            viewModel.certificatePrompt.selected(
                requireNotNull(viewModel.certificatePrompt.beginSelection()),
                "candidate",
                true,
            )
            viewModel.saveCertificate()
            withTimeout(5000) { viewModel.certificatePrompt.state.first { it.savedOrigin != null } }
            verify(exactly = 1) { ClientCertificates.save(origin, origin, "candidate", expected) }
            assertEquals(expected + (origin.toString() to "candidate"), bindings.state.value)
            assertNull(viewModel.uiState.value.errorMessage)
            verify(exactly = 1) { mockProbeClient.newCall(any()) }

            coEvery { call.await() } throws IOException("Connection refused")
            viewModel.probe()
            viewModel.uiState.first { !it.probing }
            assertEquals("Dashboard unreachable", viewModel.uiState.value.errorMessage)
            assertNull(viewModel.certificatePrompt.state.value.origin)
            verify(exactly = 2) { mockProbeClient.newCall(any()) }
        }

    @Test
    fun `failed replacement keeps the old binding and connection error until a successful save`() =
        runBlocking {
            val origin = "https://127.0.0.1:9119/".toHttpUrl()
            val expected = mapOf(origin.toString() to "old", "https://127.0.0.1:9443/" to "other-port")
            val bindings = CertificateBindings(initial = expected, persist = { _, _ -> }, invalidate = {})
            mockkObject(ClientCertificates)
            every { ClientCertificates.state } returns bindings.state
            val call = mockk<okhttp3.Call>()
            every { mockProbeClient.newCall(any()) } returns call
            coEvery { call.await() } throws javax.net.ssl.SSLProtocolException("SSLV3_ALERT_BAD_CERTIFICATE")
            viewModel.probe()
            viewModel.uiState.first { !it.probing }
            withTimeout(5000) { viewModel.certificatePrompt.state.first { it.origin != null } }
            viewModel.certificatePrompt.selected(
                requireNotNull(viewModel.certificatePrompt.beginSelection()),
                "candidate",
                true,
            )
            coEvery { ClientCertificates.verifyCandidate(origin, "candidate") } throws IOException("TLS rejected")
            viewModel.saveCertificate()
            withTimeout(5000) { viewModel.certificatePrompt.state.first { it.error != null } }
            assertEquals(expected, bindings.state.value)
            assertEquals(origin, viewModel.certificatePrompt.state.value.origin)
            assertEquals("mTLS client certificate required", viewModel.uiState.value.errorMessage)
            assertNull(viewModel.certificatePrompt.state.value.savedOrigin)
            verify(exactly = 0) { ClientCertificates.save(any(), any(), any(), any()) }

            coEvery { ClientCertificates.verifyCandidate(origin, "candidate") } returns Unit
            every { ClientCertificates.save(origin, origin, "candidate", expected) } throws
                IOException("Storage failed")
            viewModel.saveCertificate()
            withTimeout(5000) {
                viewModel.certificatePrompt.state.first { it.error == R.string.mtls_prompt_verification_details }
            }
            assertEquals(expected, bindings.state.value)
            assertEquals("mTLS client certificate required", viewModel.uiState.value.errorMessage)
            assertNull(viewModel.certificatePrompt.state.value.savedOrigin)
        }

    // ── deriveAuthMode (authoritative /api/status mapping) ──

    @Test
    fun `dashboard auth selects the appropriate UI without offering unsupported password entry`() {
        val basic = AuthProviderOption("basic", "Username & Password", supportsPassword = true)
        val oidc = AuthProviderOption("self-hosted", "Self-Hosted OIDC", supportsPassword = false)
        val nous = AuthProviderOption("nous", "Nous Research", supportsPassword = false)
        val noProviders = emptyList<AuthProviderOption>()
        val cases =
            mapOf(
                Triple(false, noProviders, false) to DashboardAuthMode.TOKEN_ONLY,
                Triple(true, listOf(basic), false) to DashboardAuthMode.BASIC_AUTH,
                Triple(true, listOf(oidc), false) to DashboardAuthMode.BROWSER,
                Triple(true, listOf(nous), false) to DashboardAuthMode.BROWSER,
                Triple(true, noProviders, false) to DashboardAuthMode.BASIC_AUTH,
                Triple(true, noProviders, true) to DashboardAuthMode.TOKEN_ONLY,
                Triple(true, listOf(basic), true) to DashboardAuthMode.BASIC_AUTH,
                Triple(true, listOf(oidc), true) to DashboardAuthMode.BROWSER,
            )
        for ((inputs, expected) in cases) {
            val (authRequired, providers, tokenSupported) = inputs
            assertEquals(inputs.toString(), expected, viewModel.deriveAuthMode(authRequired, providers, tokenSupported))
        }
    }
}
