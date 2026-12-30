package com.m57.hermescontrol.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SlashCommandDispatcherTest {
    private val dispatcher = SlashCommandDispatcher()

    @Test
    fun `client-owned commands are intercepted case-insensitively`() {
        // #589: /model is not recognized by the gateway's command dispatcher.
        // #862 and #864: the gateway cannot complete these interactive commands.
        val cases =
            mapOf(
                "/stop" to SlashResult.Stop,
                "/interrupt" to SlashResult.Interrupt,
                "/new" to SlashResult.NewSession,
                "/reset" to SlashResult.NewSession,
                "/NEW" to SlashResult.NewSession,
                "/New" to SlashResult.NewSession,
                "/retry" to SlashResult.Retry,
                "/RETRY" to SlashResult.Retry,
                "/reload skills" to SlashResult.ReloadSkills,
                "/reload mcp" to SlashResult.ReloadMcp(),
                "/reload mcp now" to SlashResult.ReloadMcp(confirm = true),
                "/reload mcp always" to SlashResult.ReloadMcp(always = true),
                "/fork" to SlashResult.SessionBranch,
                "/branch" to SlashResult.SessionBranch,
                "/FORK hello" to SlashResult.SessionBranch,
                "/model" to SlashResult.ModelSwitch,
                "/MODEL openai/gpt-4o --session" to SlashResult.ModelSwitch,
                "/Model" to SlashResult.ModelSwitch,
                "/update" to SlashResult.Update,
                "/UPDATE now" to SlashResult.Update,
                "/Update" to SlashResult.Update,
                "/resume" to SlashResult.OpenHistory,
                "/RESUME" to SlashResult.OpenHistory,
                "/history" to SlashResult.OpenHistory,
                "/History" to SlashResult.OpenHistory,
            )
        for ((input, expected) in cases) assertRoute(input, expected)
    }

    @Test
    fun `commands with client-parsed arguments retain text and accept blank tails`() {
        val cases =
            mapOf(
                "/reasoning" to SlashResult.ReasoningSwitch(""),
                "/reasoning high" to SlashResult.ReasoningSwitch("high"),
                "/REASONING HIGH" to SlashResult.ReasoningSwitch("HIGH"),
                "/Reasoning ultra" to SlashResult.ReasoningSwitch("ultra"),
                "/btw what model is this?" to SlashResult.SideQuestion("what model is this?"),
                "/BTW what model is this?" to SlashResult.SideQuestion("what model is this?"),
                "/btw" to SlashResult.SideQuestion(""),
                "/btw   " to SlashResult.SideQuestion(""),
                "/undo" to SlashResult.Undo(""),
                "/undo 2" to SlashResult.Undo("2"),
                "/UNDO 3" to SlashResult.Undo("3"),
                "/Undo" to SlashResult.Undo(""),
                "/steer focus on tests" to SlashResult.Steer("focus on tests"),
                "/s wrap it up" to SlashResult.Steer("wrap it up"),
                "/bg run audit" to SlashResult.Background("run audit"),
                "/rollback" to SlashResult.Rollback(""),
                "/rollback diff abc123" to SlashResult.Rollback("diff abc123"),
                "/agents" to SlashResult.Agents(""),
                "/tasks pause" to SlashResult.Agents("pause"),
                "/compress" to SlashResult.Compress(""),
                "/compact" to SlashResult.Compress(""),
                "/compress auth decisions" to SlashResult.Compress("auth decisions"),
                "/compact auth decisions" to SlashResult.Compress("auth decisions"),
                "/compress   " to SlashResult.Compress(""),
            )
        for ((input, expected) in cases) assertRoute(input, expected)
    }

    @Test
    fun `queue strips the prefix for transcript deduplication and only intercepts real management syntax`() {
        // A queued bubble must match the server echo (#892). Only a bare command retains the prefix.
        val cases =
            mapOf(
                "/queue do the thing" to SlashResult.QueuePrompt("do the thing"),
                "/q hi" to SlashResult.QueuePrompt("hi"),
                "/QUEUE hi" to SlashResult.QueuePrompt("hi"),
                "/queue" to SlashResult.QueuePrompt("/queue"),
                "/q" to SlashResult.QueuePrompt("/q"),
                "/queue list" to SlashResult.QueueManage("list"),
                "/q CLEAR" to SlashResult.QueueManage("clear"),
                "/queue rm 2" to SlashResult.QueueManage("rm"),
                "/queue move 1 3" to SlashResult.QueueManage("move"),
                "/queue edit" to SlashResult.QueueManage("edit"),
                "/queue list the files" to SlashResult.QueuePrompt("list the files"),
                "/queue remove the dead code" to SlashResult.QueuePrompt("remove the dead code"),
                "/queue edit 2 files" to SlashResult.QueueManage("edit"),
                "/queue rewrite it" to SlashResult.QueuePrompt("rewrite it"),
            )
        for ((input, expected) in cases) assertRoute(input, expected)
    }

    @Test
    fun `pet and hatch commands route client-side and are not blocklisted`() {
        org.junit.Assert.assertFalse(
            com.m57.hermescontrol.data.ws.CommandBlocklist
                .contains("/pet"),
        )
        org.junit.Assert.assertFalse(
            com.m57.hermescontrol.data.ws.CommandBlocklist
                .contains("/hatch"),
        )
        val cases =
            mapOf(
                "/pet" to SlashResult.Pet(PetSlashAction.OpenSettings),
                "/pet   " to SlashResult.Pet(PetSlashAction.OpenSettings),
                "/PET" to SlashResult.Pet(PetSlashAction.OpenSettings),
                "/pet boba" to SlashResult.Pet(PetSlashAction.Select("boba")),
                "/pet off" to SlashResult.Pet(PetSlashAction.Disable),
                "/PET OFF" to SlashResult.Pet(PetSlashAction.Disable),
                "/pet scale 0.5" to SlashResult.Pet(PetSlashAction.SetScale(0.5)),
                "/pet SCALE 1.25" to SlashResult.Pet(PetSlashAction.SetScale(1.25)),
                "/pet 0.75" to SlashResult.Pet(PetSlashAction.SetScale(0.75)),
                "/pet scale nope" to SlashResult.Pet(PetSlashAction.InvalidScale("nope")),
                "/pet scale" to SlashResult.Pet(PetSlashAction.InvalidScale("")),
                "/hatch" to SlashResult.Hatch(""),
                "/hatch a red fox" to SlashResult.Hatch("a red fox"),
                "/HATCH   a sleepy owl  " to SlashResult.Hatch("a sleepy owl"),
            )
        for ((input, expected) in cases) assertRoute(input, expected)
    }

    @Test
    fun `reload mcp and skills pass through while unsupported reload actions stay blocked`() {
        val allowed =
            mapOf(
                "/reload mcp" to SlashResult.ReloadMcp(),
                "/reload mcp now" to SlashResult.ReloadMcp(confirm = true),
                "/reload mcp always" to SlashResult.ReloadMcp(always = true),
                "/RELOAD   MCP  NOW" to SlashResult.ReloadMcp(confirm = true),
                "/reload skills" to SlashResult.ReloadSkills,
                "/RELOAD SKILLS" to SlashResult.ReloadSkills,
                "/reload-mcp" to SlashResult.RpcDispatch,
                "/reload_mcp" to SlashResult.RpcDispatch,
                "/reload-skills" to SlashResult.RpcDispatch,
                "/reload_skills" to SlashResult.RpcDispatch,
            )
        for ((input, expected) in allowed) {
            org.junit.Assert.assertFalse(
                "Expected allowed: $input",
                com.m57.hermescontrol.data.ws.CommandBlocklist
                    .contains(input),
            )
            assertRoute(input, expected)
        }

        val blocked = listOf("/reload", "/RELOAD", "/reload   ", "/reload env", "/reload config")
        for (input in blocked) {
            org.junit.Assert.assertTrue(
                "Expected blocked: $input",
                com.m57.hermescontrol.data.ws.CommandBlocklist
                    .contains(input),
            )
        }
        assertEquals(
            "/reload",
            com.m57.hermescontrol.data.ws.CommandBlocklist
                .blockedLabel("/reload"),
        )
        assertEquals(
            "/reload env",
            com.m57.hermescontrol.data.ws.CommandBlocklist
                .blockedLabel("/reload env"),
        )

        val v1Catalog =
            com.m57.hermescontrol.data.ws.CommandCatalog(
                pairs = listOf(listOf("/reload", "Reload"), listOf("/clear", "Clear"), listOf("/status", "Status")),
                sub = mapOf("/reload" to listOf("mcp", "skills", "env")),
            )
        assertEquals(
            listOf("/reload mcp", "/reload skills", "/status"),
            com.m57.hermescontrol.data.ws.CommandBlocklist
                .visibleCatalogCommands(v1Catalog),
        )

        val legacyCatalog =
            com.m57.hermescontrol.data.ws.CommandCatalog(
                pairs = listOf(listOf("/reload-mcp", "Reload MCP"), listOf("/reload-skills", "Reload skills")),
            )
        assertEquals(
            listOf("/reload-mcp", "/reload-skills"),
            com.m57.hermescontrol.data.ws.CommandBlocklist
                .visibleCatalogCommands(legacyCatalog),
        )
    }

    @Test
    fun `desktop_bare_only catalog metadata allows bare command and blocks argument forms`() {
        val catalog =
            com.m57.hermescontrol.data.ws.CommandCatalog(
                pairs = listOf(listOf("/suggestions", "Suggestions")),
                sub = mapOf("/suggestions" to listOf("accept", "catalog", "dismiss")),
                canon = mapOf("/suggest" to "/suggestions"),
                meta =
                    mapOf(
                        "/suggestions" to
                            com.m57.hermescontrol.data.ws.CommandCatalogMeta(
                                desktop = true,
                                desktopBareOnly = true,
                                slashExec = "read",
                            ),
                    ),
            )
        assertEquals(
            listOf("/suggestions"),
            com.m57.hermescontrol.data.ws.CommandBlocklist
                .visibleCatalogCommands(catalog),
        )
        assertFalse(
            com.m57.hermescontrol.data.ws.CommandBlocklist
                .isBlockedByCatalog("/suggestions", catalog),
        )
        assertFalse(
            com.m57.hermescontrol.data.ws.CommandBlocklist
                .isBlockedByCatalog("/suggest", catalog),
        )
        assertTrue(
            com.m57.hermescontrol.data.ws.CommandBlocklist
                .isBlockedByCatalog("/suggestions accept 1", catalog),
        )
        assertTrue(
            com.m57.hermescontrol.data.ws.CommandBlocklist
                .isBlockedByCatalog("/suggest catalog", catalog),
        )
        assertEquals(
            "/suggestions accept",
            com.m57.hermescontrol.data.ws.CommandBlocklist
                .blockedLabel("/suggestions accept 1", catalog),
        )
    }

    @Test
    fun `unhandled commands fall through to the gateway`() {
        for (input in listOf("/foo bar", "/help", "/status", "/", "", "/definitely-not-real")) {
            assertRoute(input, SlashResult.RpcDispatch)
        }
    }

    private fun assertRoute(
        input: String,
        expected: SlashResult,
    ) {
        assertEquals(input, expected, dispatcher.dispatch(input))
    }
}
