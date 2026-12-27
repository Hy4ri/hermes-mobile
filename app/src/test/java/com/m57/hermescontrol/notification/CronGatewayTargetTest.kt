package com.m57.hermescontrol.notification

import android.content.Context
import android.content.Intent
import com.m57.hermescontrol.ChatScreen
import com.m57.hermescontrol.CronJobsScreen
import com.m57.hermescontrol.data.config.ConnectionProfile
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.session.ProfileSwitchCoordinator
import com.m57.hermescontrol.profilelock.ProfileLock
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CronGatewayTargetTest {
    private val target = NotificationGatewayTarget("other", "http://b.local/", "work", "epoch-1")
    private val profile = ConnectionProfile(id = target.profileId, name = "B", baseUrl = target.baseUrl)
    private var selected = "primary"
    private var agent = "default"
    private val context = mockk<Context>(relaxed = true)
    private val fakeIntent = mockk<Intent>(relaxed = true)

    @Before
    fun setUp() {
        mockkObject(AuthManager, ProfileLock, ProfileSwitchCoordinator)
        every { AuthManager.getConnectionProfiles() } returns listOf(profile)
        every { AuthManager.isNotifyCronCompletions() } returns true
        every { AuthManager.isNotifyCronAcrossConnections() } returns true
        every { AuthManager.isNotifySessionCompletions() } returns false
        every { AuthManager.getSelectedProfileId() } answers { selected }
        every { AuthManager.getProfileToken(target.profileId) } returns "test-token"
        every { AuthManager.destructiveProfileId() } answers { agent }
        every { AuthManager.currentDataScope() } answers {
            DataScope(selected, if (selected == target.profileId) target.baseUrl else "http://a.local/", agent)
        }
        every { AuthManager.notificationEnrollment(any()) } returns "epoch-1"
        every { ProfileLock.isLocked } returns false
        every { ProfileLock.allows(CronJobsScreen) } returns true
        every { ProfileLock.allows(ChatScreen) } returns true
        every { ProfileLock.allowsConnection(target.profileId) } returns true
        every { ProfileLock.allowsActiveProfile(target.activeProfileId) } returns true
        coEvery { ProfileSwitchCoordinator.switchConnectionProfile(target.profileId) } coAnswers {
            selected = target.profileId
        }
        coEvery { ProfileSwitchCoordinator.switchProfile(target.activeProfileId) } coAnswers {
            agent = target.activeProfileId
            NetworkResult.Success(Unit)
        }
    }

    @After
    fun tearDown() {
        unmockkObject(AuthManager, ProfileLock, ProfileSwitchCoordinator)
    }

    @Test
    fun opensExactGatewayAndAgent() =
        runTest {
            assertTrue(target.applySelection(CronJobsScreen) { true })
            coVerify(ordering = io.mockk.Ordering.ORDERED) {
                ProfileSwitchCoordinator.switchConnectionProfile(target.profileId)
                ProfileSwitchCoordinator.switchProfile(target.activeProfileId)
            }
        }

    @Test
    fun rejectsRemovedEditedLockedOrSignedOutTarget() =
        runTest {
            every { AuthManager.getConnectionProfiles() } returns emptyList()
            assertFalse(target.applySelection(CronJobsScreen) { true })
            every { AuthManager.getConnectionProfiles() } returns listOf(profile.copy(baseUrl = "http://c.local/"))
            assertFalse(target.applySelection(CronJobsScreen) { true })
            every { AuthManager.getConnectionProfiles() } returns listOf(profile)
            every { ProfileLock.allowsConnection(target.profileId) } returns false
            assertFalse(target.applySelection(CronJobsScreen) { true })
            every { ProfileLock.allowsConnection(target.profileId) } returns true
            every { AuthManager.getProfileToken(target.profileId) } returns null
            assertFalse(target.applySelection(CronJobsScreen) { true })
            coVerify(exactly = 0) { ProfileSwitchCoordinator.switchConnectionProfile(any()) }
            coVerify(exactly = 0) { ProfileSwitchCoordinator.switchProfile(any()) }
        }

    @Test
    fun chatDestinationOpensEvenWhenSessionCompletionsToggleIsOff() =
        runTest {
            every { AuthManager.isNotifySessionCompletions() } returns false
            val routed =
                NotificationRouterActivity.routeNotificationDestination(
                    context = context,
                    destination = NotificationDestination.Chat(target, "sess-approval-1"),
                    intentFactory = { fakeIntent },
                )
            assertNotNull(routed)
            coVerify(ordering = io.mockk.Ordering.ORDERED) {
                ProfileSwitchCoordinator.switchConnectionProfile(target.profileId)
                ProfileSwitchCoordinator.switchProfile(target.activeProfileId)
            }
        }

    @Test
    fun chatDestinationStillRespectsProfileLockAndEnrollment() =
        runTest {
            every { ProfileLock.allowsConnection(target.profileId) } returns false
            assertNull(
                NotificationRouterActivity.routeNotificationDestination(
                    context = context,
                    destination = NotificationDestination.Chat(target, "sess-approval-1"),
                    intentFactory = { fakeIntent },
                ),
            )
            every { ProfileLock.allowsConnection(target.profileId) } returns true
            every { AuthManager.notificationEnrollment(any()) } returns "epoch-2"
            assertNull(
                NotificationRouterActivity.routeNotificationDestination(
                    context = context,
                    destination = NotificationDestination.Chat(target, "sess-approval-1"),
                    intentFactory = { fakeIntent },
                ),
            )
            coVerify(exactly = 0) { ProfileSwitchCoordinator.switchConnectionProfile(any()) }
        }
}
