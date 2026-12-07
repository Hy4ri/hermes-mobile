package com.m57.hermescontrol.data.session

import com.m57.hermescontrol.data.config.ConnectionProfile
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.CookieManager
import com.m57.hermescontrol.data.remote.HermesApiService
import com.m57.hermescontrol.data.remote.NetworkError
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.PersistentCookieJar
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.profilelock.FakeSharedPreferences
import com.m57.hermescontrol.profilelock.ProfileLock
import com.m57.hermescontrol.profilelock.ProfileLockStore
import com.m57.hermescontrol.profilelock.ProfileLockTarget
import io.mockk.Ordering
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The switch coordinator is the single atomic profile-switch flow — every
 * surface (Profiles screen, future quick-switch) routes through it. These
 * tests pin the ORDER of operations, because chat's fresh-session behavior
 * depends on the switch broadcast landing BEFORE the socket re-dial.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ProfileSwitchCoordinatorTest {
    private val testDispatcher = StandardTestDispatcher()
    private lateinit var mockApi: HermesApiService

    @Before
    fun setUp() {
        // setMain is REQUIRED, and it is NOT the thing that used to bleed.
        //
        // The leak was mockkStatic(Dispatchers::class) -- absent here, keep it that
        // way. Avoiding setMain as well was the actual bug: with no setMain,
        // Dispatchers.Main is the JVM's "missing" dispatcher, and switchProfile's
        // _switched.tryEmit resumes collectors onto Main. Once ANY earlier class in
        // the same test JVM has installed and then reset a TestMainDispatcher,
        // dispatching to Main throws -- which is exactly why this class passed 5/5
        // in isolation but lost 4 tests in full-suite runs (2x DispatchException
        // "Dispatchers.Main threw an exception", 2x "test body did not run to
        // completion"). Every other test class here already does this.
        Dispatchers.setMain(testDispatcher)
        // Drive the coordinator's network hops on the test dispatcher instead of a
        // live IO thread pool. With real Dispatchers.IO the mocked calls were
        // recorded from a different thread and the Ordering.SEQUENCE assertions
        // became load-dependent -- green on an idle machine, 2 failures while the
        // emulator saturated the CPU.
        ProfileSwitchCoordinator.ioDispatcher = testDispatcher

        mockkObject(ApiClient)
        mockApi = mockk(relaxed = true)
        every { ApiClient.hermesApi } returns mockApi

        mockkObject(AuthManager)
        every { AuthManager.setActiveProfileId(any()) } returns Unit
        every { AuthManager.authGenerationFlow } returns MutableStateFlow(0L)

        mockkObject(HermesWsClient)
        every { HermesWsClient.disconnect(any()) } returns Unit
        every { HermesWsClient.connect() } returns Unit
    }

    @After
    fun tearDown() {
        ProfileSwitchCoordinator.ioDispatcher = Dispatchers.IO
        Dispatchers.resetMain()
        unmockkAll()
    }

    @Test
    fun `success persists local selection then re-dials socket without touching the server`() =
        runTest {
            val result = ProfileSwitchCoordinator.switchProfile("meow")

            assertTrue(result is NetworkResult.Success)
            // #1764: the server's sticky profile is shared by all clients; never flip it.
            coVerify(exactly = 0) { mockApi.setActiveProfile(any()) }
            // Ordering.ORDERED, not SEQUENCE: the point of this test is the relative
            // ORDER of the switch steps. SEQUENCE also demands that NO other call
            // touches the mocked objects in between, which is untestable in a shared
            // test JVM -- real-thread tests (HermesWsClientTest) leave background
            // ticket-mint retries calling AuthManager.getBaseUrl()/getServerStore()
            // for the rest of the process. Under load those 18 foreign calls landed
            // inside the verification window and failed the exact-count check even
            // though all 5 steps fired in the correct order (proven by the MockK
            // call trace: 1) setActiveProfileId 2) rebuild ... 21) sync 22)
            // disconnect 23) connect). ORDER keeps the order-pinning and ignores
            // foreign traffic.
            // Preserve local selection/broadcast before re-dial; clear old queue/replay before connecting.
            verify(ordering = Ordering.ORDERED) {
                AuthManager.setActiveProfileId("meow")
                HermesWsClient.disconnect(clearPendingMessages = true)
                HermesWsClient.connect()
            }
        }

    @Test
    fun `success broadcasts the switch so chat wipes before the re-dial`() =
        runTest {
            // Subscribe BEFORE the switch — exactly how ChatViewModel does it.
            val received = Channel<String>(Channel.UNLIMITED)
            backgroundScope.launch {
                ProfileSwitchCoordinator.switched.collect { received.send(it) }
            }
            runCurrent()

            ProfileSwitchCoordinator.switchProfile("meow")
            runCurrent()

            // The broadcast is buffered with capacity 1, so chat observes the
            // wipe BEFORE gateway.ready arrives on the re-dialed socket and
            // auto-creates the fresh session (desktop requestFreshSession).
            assertEquals("meow", received.tryReceive().getOrNull())
        }

    @Test
    fun `new profile receives draft cookies and token before selection`() =
        runTest {
            val profile = ConnectionProfile(id = "candidate", name = "gateway", baseUrl = "https://gateway.example/")
            val url = profile.baseUrl!!.toHttpUrl()
            val cookies = listOf(checkNotNull(Cookie.parse(url, "hermes_session_at=new; Secure; Path=/")))
            mockkObject(CookieManager)
            val jar = mockk<PersistentCookieJar>(relaxed = true)
            every { CookieManager.cookieJar } returns jar
            every { AuthManager.getSelectedProfileId() } returns "active"
            every { AuthManager.setProfileToken("candidate", "ticket") } returns Unit
            every { AuthManager.appendConnectionProfile(profile) } returns Unit
            every { AuthManager.setSelectedProfileId("candidate") } returns Unit
            coEvery { AuthManager.syncCookieStoreForProfile("candidate") } returns Unit
            every { ApiClient.rebuild() } returns Unit

            assertTrue(ProfileSwitchCoordinator.addConnectionProfile(profile, "active", url, "ticket", cookies, 0L))
            coVerify(ordering = Ordering.ORDERED) {
                jar.stageNewProfile("candidate", url, cookies)
                AuthManager.setProfileToken("candidate", "ticket")
                AuthManager.appendConnectionProfile(profile)
                HermesWsClient.disconnect(clearPendingMessages = true)
                AuthManager.setSelectedProfileId("candidate")
                AuthManager.syncCookieStoreForProfile("candidate")
                ApiClient.rebuild()
                HermesWsClient.connect()
            }
        }

    @Test
    fun `stale add attempt does not write or disconnect a newly selected gateway`() =
        runTest {
            val url = "https://gateway.example/".toHttpUrl()
            val profile = ConnectionProfile(id = "candidate", name = url.host, baseUrl = url.toString())
            every { AuthManager.getSelectedProfileId() } returns "other"

            assertFalse(ProfileSwitchCoordinator.addConnectionProfile(profile, "active", url, "token", emptyList(), 0L))
            verify(exactly = 0) { AuthManager.appendConnectionProfile(any()) }
            verify(exactly = 0) { AuthManager.setProfileToken(any(), any()) }
            verify(exactly = 0) { HermesWsClient.disconnect(any()) }
        }

    @Test
    fun `connection switch re-homes selection retrofit and socket in order`() =
        runTest {
            every { AuthManager.setSelectedProfileId(any()) } returns Unit
            every { ApiClient.rebuild() } returns Unit
            coEvery { AuthManager.syncCookieStoreForProfile(any()) } returns Unit

            ProfileSwitchCoordinator.switchConnectionProfile("prof-2")

            // Disconnect first so no in-flight socket can observe a partially
            // switched REST/cookie configuration. Selection and cookie sync must
            // complete before Retrofit is rebuilt and the switch is broadcast.
            coVerify(ordering = Ordering.ORDERED) {
                HermesWsClient.disconnect(clearPendingMessages = true)
                AuthManager.setSelectedProfileId("prof-2")
                AuthManager.syncCookieStoreForProfile("prof-2")
                ApiClient.rebuild()
            }
            coVerify(exactly = 1) { HermesWsClient.connect() }
        }

    @Test
    fun `prepare connection profile rehomes state without dialing socket`() =
        runTest {
            every { AuthManager.setSelectedProfileId(any()) } returns Unit
            every { ApiClient.rebuild() } returns Unit
            coEvery { AuthManager.syncCookieStoreForProfile(any()) } returns Unit

            ProfileSwitchCoordinator.prepareConnectionProfile("prof-2")

            coVerify(ordering = Ordering.ORDERED) {
                HermesWsClient.disconnect(clearPendingMessages = true)
                AuthManager.setSelectedProfileId("prof-2")
                AuthManager.syncCookieStoreForProfile("prof-2")
                ApiClient.rebuild()
            }
            verify(exactly = 0) { HermesWsClient.connect() }
        }

    @Test
    fun `connection switch broadcasts so chat wipes before the re-dial`() =
        runTest {
            every { AuthManager.setSelectedProfileId(any()) } returns Unit
            every { ApiClient.rebuild() } returns Unit
            coEvery { AuthManager.syncCookieStoreForProfile(any()) } returns Unit
            // Subscribe BEFORE the switch — exactly how ChatViewModel does it.
            val received = Channel<String>(Channel.UNLIMITED)
            backgroundScope.launch {
                ProfileSwitchCoordinator.connectionSwitched.collect { received.send(it) }
            }
            runCurrent()

            ProfileSwitchCoordinator.switchConnectionProfile("prof-2")
            runCurrent()

            assertEquals("prof-2", received.tryReceive().getOrNull())
        }

    @Test
    fun `concurrent switches serialize and execute sequentially under switch mutex`() =
        runTest {
            val order = mutableListOf<String>()
            every { AuthManager.setActiveProfileId(any()) } answers { order.add("${firstArg<String?>()}-set") }
            every { HermesWsClient.connect() } answers { order.add("connect") }

            val job1 = launch { ProfileSwitchCoordinator.switchProfile("p1") }
            val job2 = launch { ProfileSwitchCoordinator.switchProfile("p2") }
            job1.join()
            job2.join()

            // p1 finished completely before p2 began (mutex serialization)
            assertEquals(listOf("p1-set", "connect", "p2-set", "connect"), order)
        }

    @Test
    fun `guard is evaluated after the preceding profile switch completes`() =
        runTest {
            var stillValid = true
            every { AuthManager.setActiveProfileId("p1") } answers { stillValid = false }
            val first = launch { ProfileSwitchCoordinator.switchProfile("p1") }
            val widget =
                launch {
                    assertEquals(false, ProfileSwitchCoordinator.switchProfileIf("widget") { stillValid })
                }
            first.join()
            widget.join()
            verify(exactly = 0) { AuthManager.setActiveProfileId("widget") }
            verify(exactly = 1) { HermesWsClient.connect() }
        }

    @Test
    fun `profile lock refuses another profile before any server call`() =
        runTest {
            ProfileLock.setStoreForTest(ProfileLockStore(FakeSharedPreferences()))
            try {
                ProfileLock.enable(ProfileLockTarget("home", "kids"), "4826")

                val result = ProfileSwitchCoordinator.switchProfile("default")

                assertEquals(
                    ProfileSwitchCoordinator.LOCKED_HTTP_CODE,
                    ((result as NetworkResult.Failure).error as NetworkError.Http).code,
                )
                coVerify(exactly = 0) { mockApi.setActiveProfile(any()) }
                verify(exactly = 0) { AuthManager.setActiveProfileId(any()) }
                verify(exactly = 0) { HermesWsClient.disconnect(any()) }
            } finally {
                ProfileLock.setStoreForTest(null)
            }
        }

    @Test
    fun `profile lock still allows re-homing to its own target`() =
        runTest {
            ProfileLock.setStoreForTest(ProfileLockStore(FakeSharedPreferences()))
            try {
                ProfileLock.enable(ProfileLockTarget("home", "kids"), "4826")

                assertTrue(ProfileSwitchCoordinator.switchProfile("kids") is NetworkResult.Success)
                verify { AuthManager.setActiveProfileId("kids") }
            } finally {
                ProfileLock.setStoreForTest(null)
            }
        }

    @Test
    fun `profile lock refuses other connections without touching the socket`() =
        runTest {
            every { AuthManager.setSelectedProfileId(any()) } returns Unit
            every { ApiClient.rebuild() } returns Unit
            ProfileLock.setStoreForTest(ProfileLockStore(FakeSharedPreferences()))
            try {
                ProfileLock.enable(ProfileLockTarget("home", "kids"), "4826")

                ProfileSwitchCoordinator.switchConnectionProfile("work")
                ProfileSwitchCoordinator.prepareConnectionProfile(null)

                verify(exactly = 0) { HermesWsClient.disconnect(any()) }
                verify(exactly = 0) { AuthManager.setSelectedProfileId(any()) }
                verify(exactly = 0) { ApiClient.rebuild() }
            } finally {
                ProfileLock.setStoreForTest(null)
            }
        }

    @Test
    fun `fetchActiveProfile prefers the local profile over the server's sticky one`() =
        runTest {
            every { AuthManager.activeProfileId } returns kotlinx.coroutines.flow.MutableStateFlow("kids")

            val result = fetchActiveProfile()

            assertEquals("kids", (result as NetworkResult.Success).data.active)
            coVerify(exactly = 0) { mockApi.getActiveProfile() }
        }
}
