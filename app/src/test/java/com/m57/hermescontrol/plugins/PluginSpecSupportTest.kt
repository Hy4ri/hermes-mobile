package com.m57.hermescontrol.plugins

import com.m57.hermescontrol.data.model.DashboardThemeEntry
import com.m57.hermescontrol.data.ws.AgentPluginRow
import com.m57.hermescontrol.ui.chat.markdown.MdBlock
import com.m57.hermescontrol.ui.chat.markdown.parseBlocks
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginSpecSupportTest {
    @Test
    fun networkProxyRoutesLocalAssetsAndBlocksTraversal() {
        val ok =
            PluginNetworkProxy.classifyRequest(
                host = PluginNetworkProxy.HOST_DOMAIN,
                encodedPath = "/host/plugin_host.html",
                query = "mode=directive",
            )
        assertEquals(PluginNetworkProxy.RouteDecision.LocalAsset("plugin_hosts/plugin_host.html"), ok)

        val traversal =
            PluginNetworkProxy.classifyRequest(
                host = PluginNetworkProxy.HOST_DOMAIN,
                encodedPath = "/host/../secret.txt",
                query = null,
            )
        assertTrue(traversal is PluginNetworkProxy.RouteDecision.Forbidden)

        val nested =
            PluginNetworkProxy.classifyRequest(
                host = PluginNetworkProxy.HOST_DOMAIN,
                encodedPath = "/host/sub/file.js",
                query = null,
            )
        assertTrue(nested is PluginNetworkProxy.RouteDecision.Forbidden)
    }

    @Test
    fun networkProxyBlocksSensitiveCoreRoutesAndCrossPluginCalls() {
        val sensitiveRoutes =
            listOf(
                "/api/auth/login",
                "/api/env",
                "/api/config/env",
                "/api/webapp/window-ticket",
                "/api/webapp/socket-ticket",
                "/api/credentials/list",
            )
        sensitiveRoutes.forEach { path ->
            val decision =
                PluginNetworkProxy.classifyRequest(
                    host = PluginNetworkProxy.HOST_DOMAIN,
                    encodedPath = path,
                    query = null,
                )
            assertTrue("Expected Forbidden for $path", decision is PluginNetworkProxy.RouteDecision.Forbidden)
        }

        val ownPlugin =
            PluginNetworkProxy.classifyRequest(
                host = PluginNetworkProxy.HOST_DOMAIN,
                encodedPath = "/api/plugins/hermes-genui/blocks/a1b2c3d4",
                query = null,
                method = "GET",
                allowedPluginId = "hermes-genui",
            )
        assertEquals(
            PluginNetworkProxy.RouteDecision.GatewayProxy("/api/plugins/hermes-genui/blocks/a1b2c3d4"),
            ownPlugin,
        )

        val crossPlugin =
            PluginNetworkProxy.classifyRequest(
                host = PluginNetworkProxy.HOST_DOMAIN,
                encodedPath = "/api/plugins/other-plugin/secret",
                query = null,
                method = "GET",
                allowedPluginId = "hermes-genui",
            )
        assertTrue(crossPlugin is PluginNetworkProxy.RouteDecision.Forbidden)

        val readOnlyViolation =
            PluginNetworkProxy.classifyRequest(
                host = PluginNetworkProxy.HOST_DOMAIN,
                encodedPath = "/api/desktop-plugins/read",
                query = "path=a",
                method = "POST",
            )
        assertTrue(readOnlyViolation is PluginNetworkProxy.RouteDecision.Forbidden)

        val external =
            PluginNetworkProxy.classifyRequest(
                host = "example.com",
                encodedPath = "/api/plugins/foo/bar",
                query = null,
            )
        assertEquals(PluginNetworkProxy.RouteDecision.Passthrough, external)
    }

    @Test
    fun deepLinkParserValidatesSchemesAndParameters() {
        val catalogLink = PluginDeepLinkParser.parse("hermes://plugin/install?catalog=hermes-genui&enable=1")
        assertNotNull(catalogLink)
        assertEquals("hermes-genui", catalogLink?.catalogName)
        assertNull(catalogLink?.repo)
        assertTrue(catalogLink?.enableAfterInstall == true)
        assertFalse(catalogLink?.desktopOnly == true)

        val devRepoLink =
            PluginDeepLinkParser.parse("hermes-dev://plugin/install?repo=owner/repo&enable=false&force=true")
        assertNotNull(devRepoLink)
        assertNull(devRepoLink?.catalogName)
        assertEquals("owner/repo", devRepoLink?.repo)
        assertFalse(devRepoLink?.enableAfterInstall == true)
        assertTrue(devRepoLink?.force == true)

        val desktopLink = PluginDeepLinkParser.parse("hermes://plugin-desktop/install?catalog=radio")
        assertNotNull(desktopLink)
        assertTrue(desktopLink?.desktopOnly == true)

        assertNull(PluginDeepLinkParser.parse("https://evil.example/plugin/install?catalog=foo"))
        assertNull(PluginDeepLinkParser.parse("hermes://plugin/install"))
        assertNull(PluginDeepLinkParser.parse("hermes://other/install?catalog=foo"))
    }

    @Test
    fun exportBridgeBlocksUnsafeSchemesAndSanitizesFilenames() {
        assertTrue(PluginExportBridge.isSafeExternalUrl("https://hermes.dev/docs"))
        assertTrue(PluginExportBridge.isSafeExternalUrl("http://localhost:8080"))
        assertTrue(PluginExportBridge.isSafeExternalUrl("mailto:test@example.com"))
        assertFalse(PluginExportBridge.isSafeExternalUrl("javascript:alert(1)"))
        assertFalse(PluginExportBridge.isSafeExternalUrl("file:///etc/passwd"))
        assertFalse(PluginExportBridge.isSafeExternalUrl("content://com.android.providers/secret"))
        assertFalse(PluginExportBridge.isSafeExternalUrl("intent://scan/#Intent;end"))

        assertEquals("chart_1.png", PluginExportBridge.sanitizeFilename("../../chart 1.png"))
        assertEquals("export.bin", PluginExportBridge.sanitizeFilename("..."))
    }

    @Test
    fun toolMediaRendererEnforcesAgentPluginToolProvenance() {
        val snapshot =
            PluginHostSnapshot(
                toolMedia =
                    listOf(
                        PluginToolMediaContribution(
                            id = "viz:media",
                            source = "plugin:viz-plugin",
                            tools = listOf("viz_*", "terminal"),
                        ),
                    ),
                installedAgentPlugins =
                    listOf(
                        AgentPluginRow(
                            name = "viz-plugin",
                            key = "viz-plugin",
                            tools = listOf("viz_chart"),
                        ),
                    ),
            )

        assertNotNull(snapshot.findAuthorizedToolMediaRenderer("viz_chart"))
        // Even though the desktop plugin claimed "terminal", its agent package does NOT own "terminal".
        assertNull(snapshot.findAuthorizedToolMediaRenderer("terminal"))
        assertNull(snapshot.findAuthorizedToolMediaRenderer("viz_other"))
    }

    @Test
    fun markdownParserExtractsPluginDirectivesOutsideCodeFences() {
        val md =
            """
            Here is your summary.

            ::nextsteps{q1="Run unit tests", q2="Open PR", multi="1", rec="1"}

            ```markdown
            ::nextsteps{q1="Should stay inside code block"}
            ```

            ::blocks{id="a1b2c3d4"}
            """.trimIndent()

        val blocks = parseBlocks(md)
        val directives = blocks.filterIsInstance<MdBlock.Directive>()
        assertEquals(2, directives.size)
        assertEquals("nextsteps", directives[0].name)
        assertEquals("Run unit tests", directives[0].attrs["q1"])
        assertEquals("Open PR", directives[0].attrs["q2"])
        assertEquals("1", directives[0].attrs["multi"])
        assertEquals("1", directives[0].attrs["rec"])

        assertEquals("blocks", directives[1].name)
        assertEquals("a1b2c3d4", directives[1].attrs["id"])

        val codeBlocks = blocks.filterIsInstance<MdBlock.Code>()
        assertEquals(1, codeBlocks.size)
        assertTrue(codeBlocks[0].code.contains("::nextsteps"))
    }

    @Test
    fun atContextReferenceExtractorMatchesTrailingTokenOnly() {
        assertEquals(0 to "src/main", extractTrailingAtReference("@src/main"))
        assertEquals(4 to "app/build.gradle", extractTrailingAtReference("fix @app/build.gradle"))
        assertEquals(0 to "", extractTrailingAtReference("@"))
        assertNull(extractTrailingAtReference("user@example.com"))
        assertNull(extractTrailingAtReference("hello world"))
    }

    @Test
    fun legacyDashboardTabParserHandlesArrayAndWrappedObjects() {
        val wrapped =
            Json.parseToJsonElement(
                """{"plugins":[{"name":"metrics","label":"Metrics","entry":"main.js","css":"style.css"}]}""",
            )
        val tabs = PluginHostRuntime.parseLegacyDashboardTabs(wrapped)
        assertEquals(1, tabs.size)
        assertEquals("metrics", tabs[0].pluginName)
        assertEquals("Metrics", tabs[0].label)
        assertEquals("main.js", tabs[0].entry)
        assertEquals("style.css", tabs[0].css)
    }

    @Test
    fun pluginThemeRegistryStoresDashboardThemes() {
        PluginThemeRegistry.setDashboardThemes(
            listOf(
                DashboardThemeEntry(
                    name = "obsidian",
                    label = "Obsidian",
                    mode = "dark",
                    colors = mapOf("accent" to JsonPrimitive("#7c3aed")),
                ),
            ),
        )
        assertTrue(PluginThemeRegistry.themes.value.any { it.id == "dashboard:obsidian" })
        PluginThemeRegistry.selectTheme("dashboard:obsidian")
        assertEquals("dashboard:obsidian", PluginThemeRegistry.selectedThemeId.value)
        PluginThemeRegistry.selectTheme(null)
    }
}
