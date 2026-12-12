package com.m57.hermescontrol.data.ws

import com.m57.hermescontrol.data.model.BotAvatarMeta
import com.m57.hermescontrol.data.model.BotRosterMeta
import com.m57.hermescontrol.data.model.ProfileInfo
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.encodeToJsonElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** #2040: gateway-stored bot avatars (`profiles.get_asset`) shown when ui_meta has no image. */
class ProfileAvatarAssetsTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Before
    fun setUp() {
        ProfileAvatarAssets.clearCacheForTests()
    }

    private fun profile(
        name: String = "scout",
        hasAvatar: Boolean? = true,
        avatar: BotAvatarMeta? = null,
        withMeta: Boolean = true,
    ): ProfileInfo =
        ProfileInfo(
            name = name,
            has_avatar = hasAvatar,
            ui_meta =
                if (withMeta) {
                    mapOf("hermes-bots" to json.encodeToJsonElement(BotRosterMeta(avatar = avatar)))
                } else {
                    null
                },
        )

    @Test
    fun displayAvatarPrefersExplicitUiMetaImageOverServerAsset() {
        val explicit = profile(avatar = BotAvatarMeta(image_url = "https://example.com/a.png"))
        val withServer = explicit.withServerAvatarDataUrl("data:image/png;base64,U0VSVkVS")

        assertEquals("https://example.com/a.png", withServer.displayAvatarMeta?.image_url)
    }

    @Test
    fun displayAvatarUsesServerAssetWhenUiMetaImageBlankPreservingShapeColorIcon() {
        val withServer =
            profile(avatar = BotAvatarMeta(shape = "hexagon", color = "#E91E63", icon = "robot"))
                .withServerAvatarDataUrl("data:image/png;base64,U0VSVkVS")

        val display = withServer.displayAvatarMeta
        assertEquals("data:image/png;base64,U0VSVkVS", display?.image_url)
        assertEquals("hexagon", display?.shape)
        assertEquals("#E91E63", display?.color)
        assertEquals("robot", display?.icon)
    }

    @Test
    fun displayAvatarUsesServerAssetWhenProfileHasNoBotMeta() {
        val withServer =
            profile(withMeta = false).withServerAvatarDataUrl("data:image/png;base64,U0VSVkVS")

        assertEquals("data:image/png;base64,U0VSVkVS", withServer.displayAvatarMeta?.image_url)
    }

    @Test
    fun rawBotMetaStaysUntouchedByServerAssetSoItIsNeverPersistedToUiMeta() {
        val withServer =
            profile(avatar = BotAvatarMeta(shape = "circle"))
                .withServerAvatarDataUrl("data:image/png;base64,U0VSVkVS")

        assertNull(withServer.botMeta()?.avatar?.image_url)
        assertEquals("data:image/png;base64,U0VSVkVS", withServer.displayAvatarMeta?.image_url)
    }

    @Test
    fun displayAvatarFallsBackToMetaWhenNoServerAsset() {
        val p = profile(avatar = BotAvatarMeta(shape = "square", icon = "code"))

        assertEquals("square", p.displayAvatarMeta?.shape)
        assertNull(p.displayAvatarMeta?.image_url)
        assertNull(profile(withMeta = false).displayAvatarMeta)
    }

    @Test
    fun enrichFetchesOnlyForHasAvatarWithBlankUiMetaImage() =
        runTest {
            var calls = 0
            val fetch: suspend (String) -> String? = {
                calls++
                "data:image/png;base64,AAA"
            }
            val profiles =
                listOf(
                    profile(name = "needs", hasAvatar = true),
                    profile(name = "explicit", hasAvatar = true, avatar = BotAvatarMeta(image_url = "https://x/y.png")),
                    profile(name = "noasset", hasAvatar = false),
                    profile(name = "unknown", hasAvatar = null),
                )

            val enriched = ProfileAvatarAssets.enrich(profiles, scopeKey = { "s" }, fetch = fetch)

            assertEquals(1, calls)
            assertEquals("data:image/png;base64,AAA", enriched[0].serverAvatarDataUrl)
            assertNull(enriched[1].serverAvatarDataUrl)
            assertNull(enriched[2].serverAvatarDataUrl)
            assertNull(enriched[3].serverAvatarDataUrl)
            // Originals are untouched (enrichment returns copies).
            assertNull(profiles[0].serverAvatarDataUrl)
        }

    @Test
    fun enrichCachesPerProfileAndForceRefreshRefetches() =
        runTest {
            var calls = 0
            val fetch: suspend (String) -> String? = {
                calls++
                "data:image/png;base64,AAA"
            }
            val profiles = listOf(profile())

            ProfileAvatarAssets.enrich(profiles, scopeKey = { "s" }, fetch = fetch)
            ProfileAvatarAssets.enrich(profiles, scopeKey = { "s" }, fetch = fetch)
            assertEquals(1, calls)

            ProfileAvatarAssets.enrich(profiles, forceRefresh = true, scopeKey = { "s" }, fetch = fetch)
            assertEquals(2, calls)
        }

    @Test
    fun enrichLeavesProfileUnchangedWhenFetchFails() =
        runTest {
            val enriched =
                ProfileAvatarAssets.enrich(listOf(profile()), scopeKey = { "s" }) {
                    throw IllegalStateException("gateway down")
                }

            assertNull(enriched.single().serverAvatarDataUrl)
            assertNull(enriched.single().displayAvatarMeta?.image_url)
        }

    @Test
    fun cachePutAndRemoveDriveEnrichmentWithoutFetch() =
        runTest {
            ProfileAvatarAssets.cachePut("scout", "data:image/png;base64,Q0FDS0VE") { "s" }
            var calls = 0

            val cached =
                ProfileAvatarAssets.enrich(listOf(profile()), scopeKey = { "s" }) {
                    calls++
                    null
                }
            assertEquals(0, calls)
            assertEquals("data:image/png;base64,Q0FDS0VE", cached.single().serverAvatarDataUrl)

            ProfileAvatarAssets.cacheRemove("scout") { "s" }
            ProfileAvatarAssets.enrich(listOf(profile()), scopeKey = { "s" }) {
                calls++
                "data:image/png;base64,AAA"
            }
            assertEquals(1, calls)
        }

    @Test
    fun dataUrlOrNullAcceptsDataUrlAndWrapsBareBase64() {
        assertEquals(
            "data:image/png;base64,AAA",
            ProfileAvatarAssets.dataUrlOrNull(true, "image/png", 3, "data:image/png;base64,AAA"),
        )
        assertEquals(
            "data:image/jpeg;base64,AAA",
            ProfileAvatarAssets.dataUrlOrNull(true, "image/jpeg", 3, "AAA"),
        )
        assertEquals(
            "data:image/png;base64,AAA",
            ProfileAvatarAssets.dataUrlOrNull(true, null, 3, "AAA"),
        )
    }

    @Test
    fun dataUrlOrNullRejectsAbsentBlankAndOversizedAssets() {
        assertNull(ProfileAvatarAssets.dataUrlOrNull(false, "image/png", 3, "AAA"))
        assertNull(ProfileAvatarAssets.dataUrlOrNull(true, "image/png", 3, " "))
        assertNull(ProfileAvatarAssets.dataUrlOrNull(true, "image/png", null, null))
        assertNull(
            ProfileAvatarAssets.dataUrlOrNull(
                true,
                "image/png",
                ProfileAvatarAssets.MAX_ASSET_BYTES + 1,
                "AAA",
            ),
        )
        // No reported size: payload alone already exceeds the cap when decoded (~3/4 of chars).
        val hugePayload = "A".repeat(ProfileAvatarAssets.MAX_ASSET_BYTES * 2)
        assertNull(ProfileAvatarAssets.dataUrlOrNull(true, "image/png", null, hugePayload))
        assertTrue(
            ProfileAvatarAssets.dataUrlOrNull(true, "image/png", null, "data:image/png;base64,AAA") != null,
        )
    }
}
