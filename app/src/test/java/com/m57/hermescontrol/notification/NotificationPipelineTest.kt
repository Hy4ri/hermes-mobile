package com.m57.hermescontrol.notification

import android.content.Context
import android.content.Intent
import com.m57.hermescontrol.CronJobsScreen
import com.m57.hermescontrol.KanbanScreen
import com.m57.hermescontrol.NavigationController
import com.m57.hermescontrol.data.config.ConnectionProfile
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.local.NotificationDeliveryDao
import com.m57.hermescontrol.data.local.NotificationDeliveryEntity
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.session.ProfileSwitchCoordinator
import com.m57.hermescontrol.profilelock.ProfileLock
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationPipelineTest {
    private val owner = DataScope("gw-1", "https://hermes.lan", "default")
    private val otherGateway = DataScope("gw-2", "https://other.lan", "default")
    private val otherProfile = DataScope("gw-1", "https://hermes.lan", "work")

    @After
    fun tearDown() {
        unmockkObject(AuthManager, ProfileLock, ProfileSwitchCoordinator)
    }

    @Test
    fun channelForPushKindMapsAlertsToDedicatedChannels() {
        assertEquals(NotificationChannels.CHAT, NotificationChannels.channelForPushKind("reply"))
        assertEquals(NotificationChannels.CHAT, NotificationChannels.channelForPushKind("agent_end"))
        assertEquals(NotificationChannels.APPROVALS, NotificationChannels.channelForPushKind("approval"))
        assertEquals(NotificationChannels.APPROVALS, NotificationChannels.channelForPushKind("clarify"))
        assertEquals(NotificationChannels.APPROVALS, NotificationChannels.channelForPushKind("credential"))
        assertEquals(NotificationChannels.AUTOMATIONS, NotificationChannels.channelForPushKind("cron"))
        assertEquals(NotificationChannels.KANBAN, NotificationChannels.channelForPushKind("kanban"))
        assertEquals(
            listOf(
                NotificationChannels.CHAT,
                NotificationChannels.APPROVALS,
                NotificationChannels.AUTOMATIONS,
                NotificationChannels.KANBAN,
            ),
            NotificationChannels.ALL_ALERT_CHANNELS,
        )
    }

    @Test
    fun foregroundSuppressionMatchesExactScopeAndSessionOnly() {
        var foreground = true
        var activeScope: DataScope? = owner
        var activeSession: String? = "sess-1"
        val policy =
            ForegroundSuppressionPolicy(
                isAppInForeground = { foreground },
                currentDataScope = { activeScope },
                activeStoredSessionId = { activeSession },
            )

        assertTrue(policy.shouldSuppress(owner, ForegroundTarget.ChatSession("sess-1")))
        assertFalse(policy.shouldSuppress(owner, ForegroundTarget.ChatSession("sess-2")))
        assertFalse(policy.shouldSuppress(otherGateway, ForegroundTarget.ChatSession("sess-1")))
        assertFalse(policy.shouldSuppress(otherProfile, ForegroundTarget.ChatSession("sess-1")))
        assertFalse(policy.shouldSuppress(owner, ForegroundTarget.CronJobs))
        assertFalse(policy.shouldSuppress(owner, ForegroundTarget.Kanban("board-1")))

        foreground = false
        assertFalse(policy.shouldSuppress(owner, ForegroundTarget.ChatSession("sess-1")))
    }

    @Test
    fun notificationHubEnforcesSuppressionDedupeAndSilentUpgrade() =
        runTest {
            val context = mockk<Context>(relaxed = true)
            val ledger = mutableMapOf<String, String>()
            val dao =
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
                        if (ledger[key] == arg<String>(3)) {
                            ledger[key] = arg(4)
                            1
                        } else {
                            0
                        }
                    }
                }
            var foreground = false
            val coalescer = SessionReplyCoalescer()
            val hub =
                NotificationHub(
                    coordinator = NotificationDeliveryCoordinator({ dao }, { "epoch-1" }),
                    suppressionPolicy =
                        ForegroundSuppressionPolicy(
                            isAppInForeground = { foreground },
                            currentDataScope = { owner },
                            activeStoredSessionId = { "sess-1" },
                        ),
                    coalescer = coalescer,
                )

            val pushEvent =
                AppNotificationEvent(
                    owner = owner,
                    enrollment = "epoch-1",
                    sourceKey = "connector-event:ev-1",
                    kind = "reply",
                    channelId = NotificationChannels.CHAT,
                    title = "Hermes",
                    body = "Done building project",
                    sessionId = "sess-1",
                    foregroundTarget = ForegroundTarget.ChatSession("sess-1"),
                    replyTransport = ReplyAlertTransport.PUSH,
                )

            val postedSilentFlags = mutableListOf<Boolean>()
            assertEquals(
                NotificationHubOutcome.POSTED,
                hub.deliver(context, pushEvent) { silent ->
                    postedSilentFlags.add(silent)
                    true
                },
            )
            assertEquals(listOf(false), postedSilentFlags)

            // Same event replayed -> deduped by ledger.
            assertEquals(
                NotificationHubOutcome.DEDUPED,
                hub.deliver(context, pushEvent) { silent ->
                    postedSilentFlags.add(silent)
                    true
                },
            )

            // Richer WS reply for same body within window -> silently upgrades.
            val wsEvent =
                pushEvent.copy(
                    sourceKey = "reply-completion:sess-1:adm-1",
                    body = "Done building project and all modules",
                    replyTransport = ReplyAlertTransport.WS_REPLY,
                )
            assertEquals(
                NotificationHubOutcome.POSTED,
                hub.deliver(context, wsEvent) { silent ->
                    postedSilentFlags.add(silent)
                    true
                },
            )
            assertEquals(listOf(false, true), postedSilentFlags)

            // Foregrounded on the same session -> suppressed.
            foreground = true
            assertEquals(
                NotificationHubOutcome.SUPPRESSED,
                hub.deliver(context, wsEvent.copy(sourceKey = "reply-completion:sess-1:adm-2")) { true },
            )
        }

    @Test
    fun routeNotificationDestinationValidatesKanbanAndChatScopes() =
        runTest {
            val context = mockk<Context>(relaxed = true)
            every { context.packageName } returns "com.m57.hermescontrol"
            mockkObject(AuthManager, ProfileLock, ProfileSwitchCoordinator)
            val profile = ConnectionProfile(id = "gw-1", name = "Main", baseUrl = "https://hermes.lan")
            var selected = "gw-1"
            var activeProfile = "default"
            every { AuthManager.getConnectionProfiles() } returns listOf(profile)
            every { AuthManager.getSelectedProfileId() } answers { selected }
            every { AuthManager.getProfileToken("gw-1") } returns "tok"
            every { AuthManager.destructiveProfileId() } answers { activeProfile }
            every { AuthManager.currentDataScope() } answers { DataScope(selected, profile.baseUrl!!, activeProfile) }
            every { AuthManager.notificationEnrollment(any()) } returns "epoch-1"
            every { AuthManager.isNotifyKanbanAlerts() } returns true
            every { AuthManager.isNotifyCronCompletions() } returns true
            every { AuthManager.isNotifyCronAcrossConnections() } returns true
            every { ProfileLock.isLocked } returns false
            every { ProfileLock.allows(any()) } returns true
            every { ProfileLock.allowsConnection("gw-1") } returns true
            every { ProfileLock.allowsActiveProfile("default") } returns true
            coEvery { ProfileSwitchCoordinator.switchConnectionProfile(any()) } coAnswers { selected = firstArg() }
            coEvery { ProfileSwitchCoordinator.switchProfile(any()) } coAnswers {
                activeProfile = firstArg()
                NetworkResult.Success(Unit)
            }

            val gateway = NotificationGatewayTarget("gw-1", "https://hermes.lan", "default", "epoch-1")
            val mockIntentFactory: (Context) -> Intent = { mockk(relaxed = true) }
            val kanbanIntent: Intent? =
                NotificationRouterActivity.routeNotificationDestination(
                    context,
                    NotificationDestination.Kanban(gateway, "roadmap", "task-7"),
                    intentFactory = mockIntentFactory,
                )
            assertNotNull(kanbanIntent)

            every { ProfileLock.allows(KanbanScreen) } returns false
            assertNull(
                NotificationRouterActivity.routeNotificationDestination(
                    context,
                    NotificationDestination.Kanban(gateway, "roadmap", "task-7"),
                    intentFactory = mockIntentFactory,
                ),
            )

            every { ProfileLock.allows(CronJobsScreen) } returns true
            assertNotNull(
                NotificationRouterActivity.routeNotificationDestination(
                    context,
                    NotificationDestination.Cron(gateway),
                    intentFactory = mockIntentFactory,
                ),
            )

            // A run filed to the Inbox opens its item through the scoped notification chat route, not the Cron list.
            NavigationController.consumeCronNotification()
            NavigationController.consumePendingChatNavigation()
            assertNotNull(
                NotificationRouterActivity.routeNotificationDestination(
                    context,
                    NotificationDestination.Cron(gateway, inboxSessionId = "run-session"),
                    intentFactory = mockIntentFactory,
                ),
            )
            assertFalse(NavigationController.pendingCronNotification)
            val opened = NavigationController.consumePendingChatNavigation()
            assertEquals("run-session", opened?.sessionId)
            assertTrue(opened?.scrollToBottom == true)
        }
}
