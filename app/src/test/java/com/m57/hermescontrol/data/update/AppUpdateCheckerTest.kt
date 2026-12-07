package com.m57.hermescontrol.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure logic of the in-app updater (issue #867): version comparison and
 * GitHub release JSON parsing. No Android/network dependencies.
 */
class AppUpdateCheckerTest {
    // ── Version comparison ──────────────────────────────────────────────

    @Test
    fun isNewerVersion_newerCoreOutranksDevBuild() {
        // Local dev default "1.0-dev" must still see a real release as newer.
        assertTrue(isNewerVersion("1.21.0", "1.0-dev"))
        assertTrue(isNewerVersion("v1.21.0", "1.0-dev"))
    }

    @Test
    fun isNewerVersion_preReleaseSuffixesSortBelowStableBase() {
        // A versionName built from a release-candidate tag ("1.25.0-rc.1",
        // or the dot-form "1.25.rc.1") must see the stable release of the
        // same base as a NEWER update. Previously the "rc" segment parsed
        // as 0 with a stray trailing segment, so an installed rc compared
        // GREATER than the stable tag and the update prompt never fired.
        assertTrue(isNewerVersion("v1.25", "1.25.rc.1"))
        assertTrue(isNewerVersion("v1.25", "1.25.0-rc.1"))
        assertTrue(isNewerVersion("v1.25", "1.25-rc.9"))
        assertTrue(isNewerVersion("v1.26.0", "1.25.0-rc.2"))
        assertTrue(isNewerVersion("v1.28.1", "1.28.0-rc.3"))
        assertTrue(isNewerVersion("1.25.0-rc.3", "1.25.0-rc.2"))
        // Equal versions — including rc == rc — must stay silent.
        assertFalse(isNewerVersion("v1.25", "1.25"))
        assertFalse(isNewerVersion("v1.25.0-rc.2", "1.25.0-rc.2"))
        // A stable install must not be prompted by a same-base rc release.
        assertFalse(isNewerVersion("v1.25.0-rc.2", "1.25.0"))
        // Numeric growth still wins over any pre-release marker.
        assertTrue(isNewerVersion("v1.26", "1.25.0-rc.5"))
        // Local dev builds still see any real release as newer.
        assertTrue(isNewerVersion("v1.21.0", "1.0-dev"))
    }

    @Test
    fun isNewerVersion_unparseableNeverClaimsUpdate() {
        assertFalse(isNewerVersion("not-a-version", "1.21.0"))
        assertFalse(isNewerVersion("1.21.0", ""))
        assertFalse(isNewerVersion("", "1.21.0"))
    }

    @Test
    fun isNewerVersion_rejectsMalformedVersionsOnEitherSide() {
        listOf("garbage", "1..25", "1.25-", "1.25+", "1.25_rc.1", "1.25!", "99999999999999999999").forEach {
            assertFalse(it, isNewerVersion(it, "1.25"))
            assertFalse(it, isNewerVersion("1.25", it))
        }
    }

    // ── Release JSON parsing ────────────────────────────────────────────

    // ── Release candidate channel (opt-in) ──────────────────────────────

    private fun release(
        tag: String,
        draft: Boolean = false,
        prerelease: Boolean = false,
        withApk: Boolean = true,
        apkUrl: String = "https://example.com/$tag.apk",
    ): UpdateInfo =
        UpdateInfo(
            tagName = tag,
            draft = draft,
            prerelease = prerelease,
            assets =
                if (withApk) {
                    listOf(
                        UpdateInfo.Asset(
                            name = "hermes-mobile-$tag.apk",
                            size = 1L,
                            browserDownloadUrl = apkUrl,
                        ),
                    )
                } else {
                    listOf(
                        UpdateInfo.Asset(
                            name = "version.txt",
                            size = 1L,
                            browserDownloadUrl = "https://example.com/version.txt",
                        ),
                    )
                },
        )

    @Test
    fun selectLatestUpdate_skipsDraftsAndReleasesWithoutApk() {
        val releases =
            listOf(
                release("v1.30.0", draft = true),
                release("v1.29.0", withApk = false),
                release("v1.28.0"),
            )

        assertEquals("v1.28.0", selectLatestUpdate(releases)?.tagName)
    }

    @Test
    fun selectLatestUpdate_excludesRcUnlessOptedIn() {
        val releases =
            listOf(
                release("v1.25.0-rc.3", prerelease = true),
                release("v1.24.2"),
            )

        assertEquals("v1.24.2", selectLatestUpdate(releases)?.tagName)
        assertEquals("v1.25.0-rc.3", selectLatestUpdate(releases, includeReleaseCandidates = true)?.tagName)
    }

    @Test
    fun selectLatestUpdate_neverOffersAlphaOrBetaEvenWhenOptedIn() {
        val releases =
            listOf(
                release("v1.30.0-alpha.1", prerelease = true),
                release("v1.29.0-beta.4", prerelease = true),
                release("v1.28.0-rc.1", prerelease = true),
            )

        assertEquals("v1.28.0-rc.1", selectLatestUpdate(releases, includeReleaseCandidates = true)?.tagName)
        assertNull(selectLatestUpdate(releases))
    }

    @Test
    fun selectLatestUpdate_prefersStableWhenItIsNewerThanTheRc() {
        val releases =
            listOf(
                release("v1.26.0"),
                release("v1.25.0-rc.3", prerelease = true),
            )

        // List order is publication order, not version order — the stable
        // release must win on semantics, not on position.
        assertEquals("v1.26.0", selectLatestUpdate(releases, includeReleaseCandidates = true)?.tagName)
    }

    @Test
    fun selectLatestUpdate_prefersNewerRcOverOlderStable() {
        val releases =
            listOf(
                release("v1.24.2"),
                release("v1.25.0-rc.3", prerelease = true),
            )

        assertEquals("v1.25.0-rc.3", selectLatestUpdate(releases, includeReleaseCandidates = true)?.tagName)
    }

    @Test
    fun selectLatestUpdate_rejectsPrereleaseTagsMislabelledAsStable() {
        val releases =
            listOf(
                release("v1.30.0-rc.1"),
                release("v1.29.0-alpha.1"),
                release("v1.28.0-beta.2"),
                release("v1.27.0"),
            )

        assertEquals("v1.27.0", selectLatestUpdate(releases)?.tagName)
        assertEquals("v1.30.0-rc.1", selectLatestUpdate(releases, includeReleaseCandidates = true)?.tagName)
    }

    @Test
    fun selectLatestUpdate_ignoresInvalidTagsAndUnusableApkUrls() {
        val releases =
            listOf(
                release("not-a-version"),
                release("v1.30.0", apkUrl = " "),
                release("v1.29.0"),
            )

        assertEquals("v1.29.0", selectLatestUpdate(releases)?.tagName)
    }

    @Test
    fun selectLatestUpdate_rejectsMalformedAndNonHttpsApkUrls() {
        val releases =
            listOf(
                release("v1.32.0", apkUrl = "https://bad host/release.apk"),
                release("v1.31.0", apkUrl = "file:///tmp/release.apk"),
                release("v1.30.0", apkUrl = "http://localhost/release.apk"),
            )

        assertNull(selectLatestUpdate(releases))
    }

    @Test
    fun selectLatestUpdate_stableOutranksRcForSameVersion() {
        val releases =
            listOf(
                release("v1.25.0-rc.10", prerelease = true),
                release("v1.25.0"),
            )

        assertEquals("v1.25.0", selectLatestUpdate(releases, includeReleaseCandidates = true)?.tagName)
    }
}
