package com.m57.hermescontrol.data.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayTestingNoticeStoreTest {
    @Test
    fun shouldShow_returnsTrueOnlyForNonPlayUndismissedWithoutUpdateNotice() {
        assertTrue(
            PlayTestingNoticeStore.shouldShow(
                isPlayDistribution = false,
                isDismissed = false,
                hasUpdateNotice = false,
            ),
        )
    }

    @Test
    fun shouldShow_returnsFalseForPlayDistribution() {
        assertFalse(
            PlayTestingNoticeStore.shouldShow(
                isPlayDistribution = true,
                isDismissed = false,
                hasUpdateNotice = false,
            ),
        )
    }

    @Test
    fun shouldShow_returnsFalseWhenDismissed() {
        assertFalse(
            PlayTestingNoticeStore.shouldShow(
                isPlayDistribution = false,
                isDismissed = true,
                hasUpdateNotice = false,
            ),
        )
    }

    @Test
    fun shouldShow_returnsFalseWhenUpdateNoticeIsVisible() {
        assertFalse(
            PlayTestingNoticeStore.shouldShow(
                isPlayDistribution = false,
                isDismissed = false,
                hasUpdateNotice = true,
            ),
        )
    }
}
