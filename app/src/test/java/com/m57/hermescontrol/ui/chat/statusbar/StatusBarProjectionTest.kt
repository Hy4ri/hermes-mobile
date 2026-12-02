package com.m57.hermescontrol.ui.chat.statusbar

import com.m57.hermescontrol.data.model.AccountUsageResponse
import com.m57.hermescontrol.data.model.NousUsageDollars
import com.m57.hermescontrol.data.model.UsageSnapshotResponse
import com.m57.hermescontrol.data.ws.ConnectionStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusBarProjectionTest {
    private fun project(
        connectionStatus: ConnectionStatus = ConnectionStatus.CONNECTED,
        model: String? = "openrouter/claude-sonnet-5",
        sessionUsage: UsageSnapshotResponse? = null,
        accountUsage: AccountUsageResponse? = null,
        usedContextTokens: Long? = 181_000L,
        fullContextTokens: Long? = 262_144L,
        latestTps: Double? = 42.3,
    ) = projectStatusBarChips(
        connectionStatus = connectionStatus,
        currentSessionModel = model,
        sessionUsage = sessionUsage,
        accountUsage = accountUsage,
        usedContextTokens = usedContextTokens,
        fullContextTokens = fullContextTokens,
        latestTps = latestTps,
    )

    private fun ids(projection: StatusBarProjection) = projection.chips.map { it.id }

    @Test
    fun `chips render in priority order`() {
        val projection =
            project(
                sessionUsage = UsageSnapshotResponse(cacheHitPercent = 71),
                accountUsage = AccountUsageResponse(lines = listOf("Provider: openrouter", "Credits balance: $6.11")),
            )
        assertEquals(
            listOf("connection", "model", "context", "tps", "cache", "spend"),
            ids(projection),
        )
    }

    @Test
    fun `connection chip is dot-only when online and worded otherwise`() {
        // Online: empty text — the renderer draws a bare green dot.
        val online = project(ConnectionStatus.CONNECTED).chips.first()
        assertEquals("", online.text)
        assertEquals("Connection: online", online.contentDescription)

        assertEquals("offline", project(ConnectionStatus.DISCONNECTED).chips.first().text)
        assertEquals("reconnecting", project(ConnectionStatus.RECONNECTING).chips.first().text)
        assertEquals("no network", project(ConnectionStatus.NO_NETWORK).chips.first().text)
        assertEquals("auth expired", project(ConnectionStatus.AUTH_EXPIRED).chips.first().text)
        assertEquals("connecting", project(ConnectionStatus.CONNECTING).chips.first().text)
    }

    @Test
    fun `model chip carries the open-picker action`() {
        var tapped = false
        val projection =
            projectStatusBarChips(
                connectionStatus = ConnectionStatus.CONNECTED,
                currentSessionModel = "openrouter/claude-sonnet-5",
                sessionUsage = null,
                accountUsage = null,
                usedContextTokens = null,
                fullContextTokens = null,
                latestTps = null,
                onModelTap = { tapped = true },
            )
        val modelChip = projection.chips.first { it.id == "model" }
        assertNotNull(modelChip.onClick)
        modelChip.onClick?.invoke()
        assertTrue(tapped)
        // Read-only rule: every other chip stays non-clickable.
        projection.chips.filter { it.id != "model" }.forEach { assertNull(it.onClick) }
    }

    @Test
    fun `model chip shows the leaf name and never drops to silence`() {
        val projection = project(model = "openrouter/claude-sonnet-5")
        val modelChip = projection.chips.first { it.id == "model" }
        assertEquals("claude-sonnet-5", modelChip.text)
        assertEquals("Model: openrouter/claude-sonnet-5", modelChip.contentDescription)

        val unknown = project(model = null)
        assertEquals("—", unknown.chips.first { it.id == "model" }.text)
        assertEquals("no model reported yet", unknown.diagnostics["model"])
    }

    @Test
    fun `context chip renders used slash full with percent`() {
        val projection = project(usedContextTokens = 181_000L, fullContextTokens = 262_144L)
        val chip = projection.chips.first { it.id == "context" }
        assertEquals("181k/262k · 69%", chip.text)
    }

    @Test
    fun `context chip degrades to the half it has instead of hiding`() {
        val noUsed = project(usedContextTokens = null, fullContextTokens = 262_144L)
        assertEquals("—/262k", noUsed.chips.first { it.id == "context" }.text)
        assertTrue(noUsed.diagnostics.containsKey("context").not())

        val noWindow = project(usedContextTokens = 100L, fullContextTokens = null)
        assertNull(noWindow.chips.firstOrNull { it.id == "context" })
        assertNotNull(noWindow.diagnostics["context"])
    }

    @Test
    fun `tps chip rounds and omits non-positive samples`() {
        assertEquals("42 tok/s", project(latestTps = 42.3).chips.first { it.id == "tps" }.text)
        assertNull(project(latestTps = 0.0).chips.firstOrNull { it.id == "tps" })
        assertEquals("no throughput sample yet", project(latestTps = null).diagnostics["tps"])
    }

    @Test
    fun `cache chip renders hit percent`() {
        val projection = project(sessionUsage = UsageSnapshotResponse(cacheHitPercent = 88))
        assertEquals("cache 88%", projection.chips.first { it.id == "cache" }.text)
    }

    @Test
    fun `wire-shaped case - provider present and costUsd null renders zero cost with balance`() {
        // This is what the gateway actually sends: session.usage frames carry
        // no cost_usd; only the session-detail REST call supplies it later.
        // A known balance is always shown — a new chat reads $0 / $6.11.
        val projection =
            project(
                sessionUsage = UsageSnapshotResponse(provider = "openrouter", costUsd = null),
                accountUsage = AccountUsageResponse(lines = listOf("Provider: openrouter", "Credits balance: $6.11")),
            )
        val chip = projection.chips.first { it.id == "spend" }
        assertEquals("$0 / $6.11", chip.text)
    }

    @Test
    fun `spend chip shows zero cost with balance when no usage snapshot exists yet`() {
        val projection =
            project(
                sessionUsage = null,
                accountUsage = AccountUsageResponse(lines = listOf("Provider: openrouter", "Credits balance: $6.12")),
            )
        val chip = projection.chips.first { it.id == "spend" }
        assertEquals("$0 / $6.12", chip.text)
    }

    @Test
    fun `spend chip uses the provider readout without the redundant label`() {
        val projection =
            project(
                sessionUsage = UsageSnapshotResponse(provider = "openrouter", costUsd = 0.0222, costStatus = "actual"),
                accountUsage = AccountUsageResponse(lines = listOf("Provider: openrouter", "Credits balance: $6.11")),
            )
        assertEquals("$0.0222 / $6.11", projection.chips.first { it.id == "spend" }.text)
    }

    @Test
    fun `custom route with no account block degrades to session cost only`() {
        // Dipesh's default lane: custom:local-qwen3.8-flash-next:8893 returns
        // lines: [] — the bar must survive it and show what it has.
        val projection =
            project(
                sessionUsage = UsageSnapshotResponse(provider = "custom", costUsd = 0.0031, costStatus = "estimated"),
                accountUsage = AccountUsageResponse(lines = emptyList()),
            )
        assertEquals("$0.0031", projection.chips.first { it.id == "spend" }.text)
    }

    @Test
    fun `nous structured dollars render total spendable`() {
        val projection =
            project(
                sessionUsage = UsageSnapshotResponse(provider = "nous", costUsd = 0.25, costStatus = "estimated"),
                accountUsage =
                    AccountUsageResponse(
                        nousRoute = true,
                        nousUsage = NousUsageDollars(available = true, totalSpendableUsd = 14.0),
                    ),
            )
        assertEquals("$0.2500 / $14.00", projection.chips.first { it.id == "spend" }.text)
    }

    @Test
    fun `spend chip omits unknown cost status`() {
        val projection =
            project(
                sessionUsage = UsageSnapshotResponse(provider = "openrouter", costUsd = 1.0, costStatus = "unknown"),
                accountUsage = AccountUsageResponse(),
            )
        assertNull(projection.chips.firstOrNull { it.id == "spend" })
        assertNotNull(projection.diagnostics["spend"])
    }

    @Test
    fun `empty projection is distinguishable and traces every omission`() {
        val projection =
            project(
                model = null,
                sessionUsage = null,
                accountUsage = null,
                usedContextTokens = null,
                fullContextTokens = null,
                latestTps = null,
            )
        // Connection and model never drop, so the bar is never blank — but
        // every chip without data leaves a trace (the model chip renders a
        // "—" placeholder AND traces the reason, since a placeholder is a
        // degraded readout, not data).
        assertEquals(listOf("connection", "model"), ids(projection))
        assertEquals(
            setOf("model", "context", "tps", "cache", "spend"),
            projection.diagnostics.keys,
        )
    }

    @Test
    fun `spend chip warns when the remaining balance is under a dollar`() {
        val low =
            project(
                accountUsage = AccountUsageResponse(lines = listOf("Provider: openrouter", "Credits balance: $0.84")),
            )
        assertTrue(low.chips.first { it.id == "spend" }.warning)

        val healthy =
            project(
                accountUsage = AccountUsageResponse(lines = listOf("Provider: openrouter", "Credits balance: $6.12")),
            )
        assertFalse(healthy.chips.first { it.id == "spend" }.warning)
    }

    @Test
    fun `enabled chip ids keep only the requested chips and their traces`() {
        val projection =
            projectStatusBarChips(
                connectionStatus = ConnectionStatus.CONNECTED,
                currentSessionModel = "openrouter/claude-sonnet-5",
                sessionUsage = UsageSnapshotResponse(cacheHitPercent = 71),
                accountUsage = AccountUsageResponse(lines = listOf("Provider: openrouter", "Credits balance: $6.11")),
                usedContextTokens = 181_000L,
                fullContextTokens = 262_144L,
                latestTps = 42.3,
                enabledChipIds = setOf("tps", "cache", "spend"),
            )
        assertEquals(listOf("tps", "cache", "spend"), ids(projection))
        assertTrue(projection.diagnostics.isEmpty())
    }

    @Test
    fun `projection with no chips at all reports empty`() {
        // Defensive: the renderer uses isEmpty to decide the "no data" trace.
        val projection = StatusBarProjection(chips = emptyList(), diagnostics = mapOf("x" to "y"))
        assertTrue(projection.isEmpty)
    }
}
