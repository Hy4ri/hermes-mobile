package com.m57.hermescontrol.data.local

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import com.m57.hermescontrol.data.config.ConnectionProfile
import com.m57.hermescontrol.profilelock.FakeSharedPreferences
import com.m57.hermescontrol.profilelock.ProfileLock
import com.m57.hermescontrol.profilelock.ProfileLockStore
import com.m57.hermescontrol.profilelock.ProfileLockTarget
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.async
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TestContext(
    private val tempDir: java.io.File,
    baseContext: Context,
) : android.content.ContextWrapper(baseContext) {
    override fun getFilesDir(): java.io.File = tempDir

    override fun getApplicationContext(): Context = this
}

class AuthManagerTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var mockPrefs: SharedPreferences
    private lateinit var mockEditor: SharedPreferences.Editor
    private lateinit var mockContext: Context
    private lateinit var testContext: Context

    @Before
    fun setUp() {
        mockPrefs = mockk(relaxed = true)
        every { mockPrefs.getString("server_custom_headers", null) } returns null
        every { mockPrefs.getString("ssh_tunnel_configs", null) } returns null
        mockEditor = mockk(relaxed = true)
        mockContext = mockk(relaxed = true)

        every { mockPrefs.edit() } returns mockEditor
        every { mockEditor.putString(any(), any()) } returns mockEditor
        every { mockEditor.putInt(any(), any()) } returns mockEditor
        every { mockEditor.putBoolean(any(), any()) } returns mockEditor
        every { mockPrefs.getBoolean("migrated_to_datastore", any()) } returns true

        // Mock Log to prevent "Method d in android.util.Log not mocked"
        mockkStatic(android.util.Log::class)
        every { android.util.Log.d(any(), any()) } returns 0
        every { android.util.Log.e(any(), any()) } returns 0
        every { android.util.Log.e(any(), any(), any()) } returns 0
        every { android.util.Log.w(any(), any<String>()) } returns 0
        every { android.util.Log.i(any(), any()) } returns 0

        // Mock filesDir to point to temporary directory for DataStore
        testContext = TestContext(tempFolder.root, mockContext)

        // Mock EncryptedSharedPreferences static methods
        @Suppress("DEPRECATION")
        mockkStatic(EncryptedSharedPreferences::class)
        @Suppress("DEPRECATION")
        every {
            EncryptedSharedPreferences.create(
                any<String>(),
                any<String>(),
                any<Context>(),
                any<EncryptedSharedPreferences.PrefKeyEncryptionScheme>(),
                any<EncryptedSharedPreferences.PrefValueEncryptionScheme>(),
            )
        } returns mockPrefs

        @Suppress("DEPRECATION")
        mockkStatic(MasterKeys::class)
        @Suppress("DEPRECATION")
        every { MasterKeys.getOrCreate(any()) } returns "mockMasterKey"

        // Reset prefs singleton instance using reflection
        val field = AuthManager::class.java.getDeclaredField("prefsDeferred")
        field.isAccessible = true
        field.set(AuthManager, null)

        val storeField = AuthManager::class.java.getDeclaredField("_serverStore")
        storeField.isAccessible = true
        storeField.set(AuthManager, null)

        kotlinx.coroutines.runBlocking { AuthManager.resetAndAwaitForTest() }

        // Initialise AuthManager
        AuthManager.init(testContext)

        // Wait for async initialization to complete to prevent coroutine leaks
        kotlinx.coroutines.runBlocking { AuthManager.awaitInitialization() }

        // Wait for ServerStore initialization to complete
        AuthManager.serverStore.getLatestState()
    }

    @After
    fun tearDown() {
        // Cancel the init() appScope (DataStore collector) so it does not leak
        // into later classes — leaked collectors re-touch deleted/recreated
        // server_store.json and surface as UncaughtExceptionsBeforeTest
        // phantoms in whichever test class runs next.
        kotlinx.coroutines.runBlocking { AuthManager.resetAndAwaitForTest() }
        unmockkAll()
    }

    @Suppress("DEPRECATION")
    @Test
    fun delayedKeystoreDoesNotBlockCallerOrExpireAfterTwoSeconds() =
        kotlinx.coroutines.runBlocking {
            AuthManager.resetAndAwaitForTest()
            val entered = java.util.concurrent.CountDownLatch(1)
            val release = java.util.concurrent.CountDownLatch(1)
            every { MasterKeys.getOrCreate(any()) } answers {
                entered.countDown()
                check(release.await(10, java.util.concurrent.TimeUnit.SECONDS))
                "mockMasterKey"
            }
            AuthManager.init(testContext)
            try {
                org.junit.Assert.assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS))
                assertEquals(AuthManager.InitializationState.Loading, AuthManager.initializationState.value)
                val waiter = async { AuthManager.awaitInitialization() }
                kotlinx.coroutines.delay(2100)
                org.junit.Assert.assertFalse(waiter.isCompleted)
                release.countDown()
                waiter.await()
                assertEquals(AuthManager.InitializationState.Ready, AuthManager.initializationState.value)
            } finally {
                release.countDown()
            }
        }

    @Suppress("DEPRECATION")
    @Test
    fun failedKeystoreCanRetryWithoutClearingCredentials() =
        kotlinx.coroutines.runBlocking {
            AuthManager.resetAndAwaitForTest()
            every { MasterKeys.getOrCreate(any()) } throws IllegalStateException("keystore unavailable")
            AuthManager.init(testContext)
            val failure = runCatching { AuthManager.awaitInitialization() }.exceptionOrNull()
            org.junit.Assert.assertTrue(failure is IllegalStateException)
            assertEquals(AuthManager.InitializationState.Failed, AuthManager.initializationState.value)
            every { MasterKeys.getOrCreate(any()) } returns "mockMasterKey"
            every { mockPrefs.getString("token_default", null) } returns "restored-token"
            AuthManager.init(testContext)
            AuthManager.awaitInitialization()
            assertEquals("restored-token", AuthManager.getToken())
            assertEquals(AuthManager.InitializationState.Ready, AuthManager.initializationState.value)
        }

    @Test
    fun databaseKeyIsCreatedOnceAndCacheReturnsDefensiveCopies() =
        kotlinx.coroutines.runBlocking {
            every { mockPrefs.getString("db_password", null) } returns null
            every { mockEditor.commit() } returns true
            val first = AuthManager.getDatabasePassword()
            val original = first.copyOf()
            first.fill(0)
            org.junit.Assert.assertArrayEquals(original, AuthManager.getDatabasePassword())
            assertEquals(32, original.size)
            verify(exactly = 1) { mockPrefs.getString("db_password", null) }
            verify(exactly = 1) { mockEditor.commit() }
        }

    @Test
    fun existingDatabaseKeyIsPreserved() =
        kotlinx.coroutines.runBlocking {
            val original = ByteArray(32) { it.toByte() }
            every { mockPrefs.getString("db_password", null) } returns
                java.util.Base64
                    .getEncoder()
                    .encodeToString(original)
            org.junit.Assert.assertArrayEquals(original, AuthManager.getDatabasePassword())
            verify(exactly = 0) { mockEditor.commit() }
        }

    @Test
    fun failedDatabaseKeyWriteDoesNotCacheUnsavedPassword() =
        kotlinx.coroutines.runBlocking {
            every { mockPrefs.getString("db_password", null) } returns null
            every { mockEditor.commit() } returns false
            org.junit.Assert.assertTrue(runCatching { AuthManager.getDatabasePassword() }.isFailure)
            every { mockEditor.commit() } returns true
            assertEquals(32, AuthManager.getDatabasePassword().size)
            verify(exactly = 2) { mockEditor.commit() }
        }

    @Test
    fun defaultTokenUpdateDoesNotPopulateAnotherConnectionCache() {
        AuthManager.saveConnectionProfiles(listOf(ConnectionProfile(id = "other", name = "Other")))
        every { mockPrefs.getString("token_other", null) } returns null
        every { mockPrefs.getString("token_default", null) } returns "old"
        AuthManager.setSelectedProfileId("other")
        assertNull(AuthManager.getToken())
        every { mockPrefs.getString("token_default", null) } returns "new"
        AuthManager.setProfileToken("default", "new")
        assertNull(AuthManager.getToken())
        assertNull(AuthManager.tokenFlow.value)
    }

    @Test
    fun testGetAndSetToken() {
        AuthManager.ensureDefaultProfile()
        AuthManager.setSelectedProfileId(AuthManager.DEFAULT_PROFILE_ID)
        AuthManager.setToken("dummy_token_123")
        assertEquals("dummy_token_123", AuthManager.getToken())
        verify { mockEditor.putString("token_${AuthManager.DEFAULT_PROFILE_ID}", "dummy_token_123") }
        verify { mockEditor.apply() }
    }

    @Test
    fun testGetAndSetToken_null() {
        AuthManager.ensureDefaultProfile()
        AuthManager.setSelectedProfileId(AuthManager.DEFAULT_PROFILE_ID)
        AuthManager.setToken(null)
        assertNull(AuthManager.getToken())
        verify { mockEditor.putString("token_${AuthManager.DEFAULT_PROFILE_ID}", null) }
        verify { mockEditor.apply() }
    }

    @Test
    fun testGetAndSetLastKnownLatestTag() {
        AuthManager.ensureDefaultProfile()
        assertNull(AuthManager.getLastKnownLatestTag())
        AuthManager.setLastKnownLatestTag("v1.22.0")
        assertEquals("v1.22.0", AuthManager.getLastKnownLatestTag())
    }

    @Test
    fun testGetHostAndPortFromBaseUrl() {
        AuthManager.setBaseUrl("https://10.0.0.1:9090/")
        assertEquals("10.0.0.1", AuthManager.getHost())
        assertEquals(9090, AuthManager.getPort())
    }

    @Test
    fun testSetSelectedProfileId_refreshesBaseUrlFlow() {
        AuthManager.ensureDefaultProfile()
        AuthManager.setBaseUrl("http://10.0.0.1:9119/")
        AuthManager.saveConnectionProfiles(
            listOf(
                ConnectionProfile(
                    id = AuthManager.DEFAULT_PROFILE_ID,
                    name = "Default",
                    baseUrl = "http://10.0.0.1:9119/",
                ),
                ConnectionProfile(
                    id = "prof-2",
                    name = "Home",
                    baseUrl = "http://10.0.0.2:9220/",
                ),
            ),
        )

        AuthManager.setSelectedProfileId("prof-2")

        // contextFlow consumers must see the NEW server's URL after a
        // connection-profile switch, not the previous one (split-brain fix).
        assertEquals("http://10.0.0.2:9220/", AuthManager.baseUrlFlow.value)
    }

    @Test
    fun testGetAndSetAutoReconnect() {
        AuthManager.setAutoReconnect(false)
        assertEquals(false, AuthManager.isAutoReconnect())
    }

    @Test
    fun testBaseUrl() {
        AuthManager.setBaseUrl("https://hermes.local:1234/")
        assertEquals("https://hermes.local:1234/", AuthManager.getBaseUrl())
    }

    @Test
    fun testTokenCaching() {
        AuthManager.ensureDefaultProfile()
        every { mockPrefs.getString("token_${AuthManager.DEFAULT_PROFILE_ID}", null) } returns "first-token"
        AuthManager.setSelectedProfileId(AuthManager.DEFAULT_PROFILE_ID)
        assertEquals("first-token", AuthManager.getToken())

        // Update the mockPrefs directly, but since getToken uses the cache, it should still return the first token
        every { mockPrefs.getString("token_${AuthManager.DEFAULT_PROFILE_ID}", null) } returns "second-token"
        assertEquals("first-token", AuthManager.getToken())

        // Clear token initialized manually since this happens upon selecting profile id
        AuthManager.setSelectedProfileId(AuthManager.DEFAULT_PROFILE_ID)
        assertEquals("second-token", AuthManager.getToken())

        // Test setToken
        AuthManager.setToken("third-token")
        assertEquals("third-token", AuthManager.getToken())
    }

    @Test
    fun testWsUrl() {
        AuthManager.ensureDefaultProfile()
        every { mockPrefs.getString("token_${AuthManager.DEFAULT_PROFILE_ID}", null) } returns "token123"
        AuthManager.setSelectedProfileId(AuthManager.DEFAULT_PROFILE_ID)
        AuthManager.setBaseUrl("https://hermes.local:1234/")
        // Scheme tracks the canonical base URL (default https) → wss.
        assertEquals("wss://hermes.local:1234/api/ws?token=token123", AuthManager.wsUrl())
    }

    @Test
    fun testWsUrl_nullToken() {
        AuthManager.ensureDefaultProfile()
        every { mockPrefs.getString("token_${AuthManager.DEFAULT_PROFILE_ID}", null) } returns null
        AuthManager.setSelectedProfileId(AuthManager.DEFAULT_PROFILE_ID)
        AuthManager.setBaseUrl("https://hermes.local:1234/")
        assertEquals("wss://hermes.local:1234/api/ws?token=", AuthManager.wsUrl())
    }

    // ── TEST-08: Token routing through selected profile ─────────────────

    @Test
    fun testGetToken_usesProfileTokenWhenSelected() {
        val profile1 = ConnectionProfile(id = "prof-1", name = "Profile 1", baseUrl = "http://127.0.0.1:9119/")
        AuthManager.saveConnectionProfiles(listOf(profile1))
        every { mockPrefs.getString("token_prof-1", null) } returns "profile-specific-token"
        AuthManager.setSelectedProfileId("prof-1")
        assertEquals("profile-specific-token", AuthManager.getToken())
    }

    @Test
    fun testGetToken_profileWithoutToken_doesNotFallBackToDefault() {
        val profile1 = ConnectionProfile(id = "prof-1", name = "Profile 1", baseUrl = "http://127.0.0.1:9119/")
        AuthManager.saveConnectionProfiles(listOf(profile1))
        every { mockPrefs.getString("token_prof-1", null) } returns null
        every { mockPrefs.getString("token_${AuthManager.DEFAULT_PROFILE_ID}", null) } returns "connection-token"
        AuthManager.setSelectedProfileId("prof-1")
        assertNull(AuthManager.getToken())
    }

    @Test
    fun testSetToken_writesToProfileTokenWhenSelected() {
        val profile1 = ConnectionProfile(id = "prof-1", name = "Profile 1", baseUrl = "http://127.0.0.1:9119/")
        AuthManager.saveConnectionProfiles(listOf(profile1))
        AuthManager.setSelectedProfileId("prof-1")

        AuthManager.setToken("new-profile-token")

        verify { mockEditor.putString("token_prof-1", "new-profile-token") }
        verify { mockEditor.apply() }
        // Should NOT write to a global token key
        verify(exactly = 0) { mockEditor.putString("auth_token", any()) }
    }

    @Test
    fun testSetToken_writesToDefaultProfileWhenNoSelection() {
        AuthManager.ensureDefaultProfile()

        AuthManager.setToken("default-token")

        verify { mockEditor.putString("token_${AuthManager.DEFAULT_PROFILE_ID}", "default-token") }
        verify { mockEditor.apply() }
        verify(exactly = 0) { mockEditor.putString("auth_token", any()) }
    }

    @Test
    fun testGetHost_usesProfileHostWhenSelected() {
        val profile = ConnectionProfile(id = "prof-1", name = "Work", baseUrl = "http://10.0.0.1:9220/")
        AuthManager.saveConnectionProfiles(listOf(profile))
        AuthManager.setSelectedProfileId("prof-1")

        assertEquals("10.0.0.1", AuthManager.getHost())
    }

    @Test
    fun testGetPort_usesProfilePortWhenSelected() {
        val profile = ConnectionProfile(id = "prof-1", name = "Work", baseUrl = "http://10.0.0.1:9220/")
        AuthManager.saveConnectionProfiles(listOf(profile))
        AuthManager.setSelectedProfileId("prof-1")

        assertEquals(9220, AuthManager.getPort())
    }

    @Test
    fun testGetHost_fallsBackToDefaultWhenSelectedProfileIdNotFound() {
        AuthManager.ensureDefaultProfile()
        AuthManager.setSelectedProfileId("nonexistent")
        AuthManager.saveConnectionProfiles(emptyList())
        AuthManager.setBaseUrl("http://192.168.1.1:9119/")

        assertEquals("192.168.1.1", AuthManager.getHost())
    }

    @Test
    fun testSetBaseUrl_updatesProfileWhenSelected() {
        val profile = ConnectionProfile(id = "prof-1", name = "Home", baseUrl = "http://10.0.0.1:9119/")
        AuthManager.saveConnectionProfiles(listOf(profile))
        AuthManager.setSelectedProfileId("prof-1")

        AuthManager.setBaseUrl("http://10.0.0.99:9999/")

        val updated = AuthManager.getConnectionProfiles().first()
        assertEquals("http://10.0.0.99:9999/", updated.resolvedBaseUrl)
    }

    @Test
    fun testProfileTokenRoundTrip() {
        AuthManager.ensureDefaultProfile()
        AuthManager.setProfileToken("prof-a", "token-a")

        verify { mockEditor.putString("token_prof-a", "token-a") }
        verify { mockEditor.apply() }

        // Mock read-back
        every { mockPrefs.getString("token_prof-a", null) } returns "token-a"
        assertEquals("token-a", AuthManager.getProfileToken("prof-a"))
    }

    @Test
    fun testConnectionProfiles_roundTrip() {
        val profiles =
            listOf(
                ConnectionProfile(id = "a", name = "A", baseUrl = "http://10.0.0.1:9119/"),
                ConnectionProfile(id = "b", name = "B", baseUrl = "http://10.0.0.2:9220/"),
            )
        AuthManager.saveConnectionProfiles(profiles)

        val loaded = AuthManager.getConnectionProfiles()
        assertEquals(2, loaded.size)
        assertEquals("A", loaded[0].name)
        assertEquals("http://10.0.0.2:9220/", loaded[1].resolvedBaseUrl)
    }

    // ── TEST-11: Multi-profile token scenarios ─────────────────────────

    @Test
    fun testGetToken_switchesTokenWhenProfileChanges() {
        val profileA = ConnectionProfile(id = "prof-a", name = "Profile A", baseUrl = "http://127.0.0.1:9119/")
        val profileB = ConnectionProfile(id = "prof-b", name = "Profile B", baseUrl = "http://127.0.0.1:9119/")
        AuthManager.saveConnectionProfiles(listOf(profileA, profileB))

        // Profile A selected → returns token_a
        every { mockPrefs.getString("token_prof-a", null) } returns "token-for-a"
        AuthManager.setSelectedProfileId("prof-a")
        assertEquals("token-for-a", AuthManager.getToken())

        // Switch to Profile B → returns token_b
        every { mockPrefs.getString("token_prof-b", null) } returns "token-for-b"
        AuthManager.setSelectedProfileId("prof-b") // Required to clear token cache
        assertEquals("token-for-b", AuthManager.getToken())

        // Switch back to Profile A → still returns token_a
        every { mockPrefs.getString("token_prof-a", null) } returns "token-for-a"
        AuthManager.setSelectedProfileId("prof-a") // Required to clear token cache
        assertEquals("token-for-a", AuthManager.getToken())
    }

    @Test
    fun testGetToken_profileWithoutToken_doesNotFallBackToDefaultToken() {
        val profileA = ConnectionProfile(id = "prof-a", name = "Profile A", baseUrl = "http://127.0.0.1:9119/")
        val profileB = ConnectionProfile(id = "prof-b", name = "Profile B", baseUrl = "http://127.0.0.1:9119/")
        AuthManager.saveConnectionProfiles(listOf(profileA, profileB))

        // The default profile carries the connection token.
        every { mockPrefs.getString("token_${AuthManager.DEFAULT_PROFILE_ID}", null) } returns "conn-token"

        // Profile A is selected but has no token → remains isolated from the default token
        every { mockPrefs.getString("token_prof-a", null) } returns null
        AuthManager.setSelectedProfileId("prof-a")
        assertNull(AuthManager.getToken())

        // Profile B also has no token → remains isolated
        every { mockPrefs.getString("token_prof-b", null) } returns null
        AuthManager.setSelectedProfileId("prof-b")
        assertNull(AuthManager.getToken())

        // When even the default has no token → null
        every { mockPrefs.getString("token_${AuthManager.DEFAULT_PROFILE_ID}", null) } returns null
        AuthManager.setSelectedProfileId("prof-a")
        assertNull(AuthManager.getToken())
    }

    @Test
    fun testGetToken_selectiveProfileTokens_areIsolatedWhenMissing() {
        val profileA = ConnectionProfile(id = "prof-a", name = "Profile A", baseUrl = "http://127.0.0.1:9119/")
        val profileB = ConnectionProfile(id = "prof-b", name = "Profile B", baseUrl = "http://127.0.0.1:9119/")
        val profileC = ConnectionProfile(id = "prof-c", name = "Profile C", baseUrl = "http://127.0.0.1:9119/")
        AuthManager.saveConnectionProfiles(listOf(profileA, profileB, profileC))

        every { mockPrefs.getString("token_${AuthManager.DEFAULT_PROFILE_ID}", null) } returns "conn-token"

        // Profile A has a token → its own wins
        every { mockPrefs.getString("token_prof-a", null) } returns "token-a"
        AuthManager.setSelectedProfileId("prof-a")
        assertEquals("token-a", AuthManager.getToken())

        // Profile B has no token → remains isolated from the default token
        every { mockPrefs.getString("token_prof-b", null) } returns null
        AuthManager.setSelectedProfileId("prof-b")
        assertNull(AuthManager.getToken())

        // Profile C has its own token too → its own wins
        every { mockPrefs.getString("token_prof-c", null) } returns "token-c"
        AuthManager.setSelectedProfileId("prof-c")
        assertEquals("token-c", AuthManager.getToken())
    }

    @Test
    fun testSetToken_switchingProfiles_maintainsSeparateTokens() {
        val profileA = ConnectionProfile(id = "prof-a", name = "Profile A", baseUrl = "http://127.0.0.1:9119/")
        val profileB = ConnectionProfile(id = "prof-b", name = "Profile B", baseUrl = "http://127.0.0.1:9119/")
        AuthManager.saveConnectionProfiles(listOf(profileA, profileB))

        // Set a token while Profile A is selected
        AuthManager.setSelectedProfileId("prof-a")
        AuthManager.setToken("set-while-on-profile-a")
        verify { mockEditor.putString("token_prof-a", "set-while-on-profile-a") }
        verify { mockEditor.apply() }

        // Switch to Profile B
        AuthManager.setSelectedProfileId("prof-b")

        // Set a different token for Profile B
        AuthManager.setToken("set-while-on-profile-b")
        verify { mockEditor.putString("token_prof-b", "set-while-on-profile-b") }
        verify(exactly = 0) { mockEditor.putString("auth_token", any()) }
    }

    @Test
    fun testSetToken_toNull_clearsProfileToken() {
        val profileA = ConnectionProfile(id = "prof-a", name = "Profile A", baseUrl = "http://127.0.0.1:9119/")
        AuthManager.saveConnectionProfiles(listOf(profileA))

        AuthManager.setSelectedProfileId("prof-a")

        AuthManager.setToken(null)

        verify { mockEditor.putString("token_prof-a", null) }
        verify { mockEditor.apply() }
    }

    @Test
    fun testGetSelectedProfileId_returnsNullForEmptyString() {
        AuthManager.setSelectedProfileId("")
        assertNull(AuthManager.getSelectedProfileId())

        AuthManager.setSelectedProfileId("  ")
        assertNull(AuthManager.getSelectedProfileId())
    }

    @Test
    fun testEnsureDefaultProfile_createsDefaultWhenMissing() {
        AuthManager.saveConnectionProfiles(emptyList())
        AuthManager.setSelectedProfileId(null)

        AuthManager.ensureDefaultProfile()

        val profiles = AuthManager.getConnectionProfiles()
        assertEquals(1, profiles.size)
        assertEquals(AuthManager.DEFAULT_PROFILE_ID, profiles[0].id)
        assertEquals(AuthManager.DEFAULT_PROFILE_NAME, profiles[0].name)
        assertEquals(AuthManager.DEFAULT_PROFILE_ID, AuthManager.getSelectedProfileId())
    }

    @Test
    fun testEnsureDefaultProfile_doesNotDuplicateExisting() {
        val existing = ConnectionProfile(id = "prof-1", name = "Work", baseUrl = "http://10.0.0.1:9119/")
        AuthManager.saveConnectionProfiles(listOf(existing))
        AuthManager.setSelectedProfileId("prof-1")

        AuthManager.ensureDefaultProfile()

        val profiles = AuthManager.getConnectionProfiles()
        assertEquals(1, profiles.size)
        assertEquals("prof-1", AuthManager.getSelectedProfileId())
    }

    @Test
    fun testMigrateLegacyToken_foldsIntoDefaultProfile() {
        // Simulate a legacy install: no profiles, a global auth_token, and a selected id of null.
        every { mockPrefs.getString("auth_token", null) } returns "legacy-standalone-token"
        every { mockPrefs.getBoolean("legacy_default_migrated", false) } returns false

        // Re-initialize so init() runs the one-time migration
        kotlinx.coroutines.runBlocking { AuthManager.resetAndAwaitForTest() }
        AuthManager.init(testContext)
        kotlinx.coroutines.runBlocking { AuthManager.awaitInitialization() }

        // token should now be persisted under the default profile key, and the legacy key removed
        verify { mockEditor.putString("token_${AuthManager.DEFAULT_PROFILE_ID}", "legacy-standalone-token") }
        verify { mockEditor.remove("auth_token") }
        verify { mockEditor.putBoolean("legacy_default_migrated", true) }
    }

    // ── Active Hermes profile (server-side scope) ─────────────────────────

    /**
     * THE live profile-switch regression (2026-08-06 logcat): the coordinator
     * persisted the server profile via setSelectedProfileId, but
     * ServerStore.selfHealed() clamps ids that have no local
     * ConnectionProfile — "meow" never exists locally, so the scope silently
     * fell back to default and the re-dialed socket created the fresh session
     * in the WRONG profile. The active profile state is deliberately NOT
     * routed through the server store, so no clamp can touch it.
     */
    @Test
    fun testActiveProfileId_notClampedByLocalConnectionProfiles() {
        // The OLD path (server store) clamps ids with no local ConnectionProfile:
        // this is the bug the live logcat exposed. Prove the clamp still bites
        // there, and that the NEW active-profile state carries the same id.
        AuthManager.setSelectedProfileId("meow")
        assertNull(AuthManager.getSelectedProfileId())

        AuthManager.setActiveProfileId("meow")
        assertEquals("meow", AuthManager.activeProfileId.value)
        // Connection-level selection is untouched by the scope change — the
        // clamp already nulled it, and setActiveProfileId does not revive it.
        assertNull(AuthManager.getSelectedProfileId())
    }

    @Test
    fun testActiveProfileId_persistedToPrefs() {
        AuthManager.setActiveProfileId("meow")

        verify { mockEditor.putString("active_profile_id", "meow") }
    }

    @Test
    fun testActiveProfileId_restoredFromPrefsAfterRestart() {
        every { mockPrefs.getString("active_profile_id", null) } returns "meow"

        kotlinx.coroutines.runBlocking { AuthManager.resetAndAwaitForTest() }
        AuthManager.init(testContext)
        kotlinx.coroutines.runBlocking { AuthManager.awaitInitialization() }

        assertEquals("meow", AuthManager.activeProfileId.value)

        // Cancel the second init's appScope so its DataStore collector does
        // not leak into later test classes (leaked scopes re-touch mocked
        // prefs/DataStore state and break subsequent mockkObject(AuthManager)
        // classes — the "Missing mocked calls" / UncaughtExceptionsBeforeTest
        // suite-order failures).
        kotlinx.coroutines.runBlocking { AuthManager.resetAndAwaitForTest() }
    }

    @Test
    fun testActiveProfileId_blankAndNullClear() {
        AuthManager.setActiveProfileId("meow")
        AuthManager.setActiveProfileId("")
        assertNull(AuthManager.activeProfileId.value)

        AuthManager.setActiveProfileId("meow")
        AuthManager.setActiveProfileId(null)
        assertNull(AuthManager.activeProfileId.value)
    }

    @Test
    fun profileLock_refusesOtherSelectionsAndProfiles() {
        AuthManager.setActiveProfileId("kids")
        val lockedConnection = AuthManager.getSelectedProfileId()
        ProfileLock.setStoreForTest(ProfileLockStore(FakeSharedPreferences()))
        try {
            ProfileLock.enable(ProfileLockTarget(lockedConnection, "kids"), "4826")

            AuthManager.setActiveProfileId("default")
            AuthManager.setActiveProfileId(null)
            assertEquals("kids", AuthManager.activeProfileId.value)

            AuthManager.setSelectedProfileId("prof-2")
            assertEquals(lockedConnection, AuthManager.getSelectedProfileId())
            assertEquals("kids", AuthManager.activeProfileId.value)
        } finally {
            ProfileLock.setStoreForTest(null)
        }
        // Lock off: the same calls work again.
        AuthManager.setActiveProfileId("default")
        assertEquals("default", AuthManager.activeProfileId.value)
    }

    @Test
    fun groupConsecutiveTools_defaultsToFalseAndUpdatesState() {
        assertEquals(false, AuthManager.isGroupConsecutiveTools())
        AuthManager.setGroupConsecutiveTools(true)
        assertEquals(true, AuthManager.isGroupConsecutiveTools())
        AuthManager.setGroupConsecutiveTools(false)
        assertEquals(false, AuthManager.isGroupConsecutiveTools())
    }
}
