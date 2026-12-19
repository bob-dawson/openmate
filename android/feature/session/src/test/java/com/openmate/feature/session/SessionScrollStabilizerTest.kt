package com.openmate.feature.session

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SessionScrollStabilizerTest {

    @Test
    fun firstItemGrowsWhilePartiallyScrolledOff_adjustsOffsetToKeepFollowingContentStable() {
        val adjusted = SessionScrollStabilizer.adjustScrollOffset(
            lastFirstVisibleKey = "msg_prev",
            lastFirstVisibleSize = 9_237,
            firstVisibleKey = "msg_prev",
            firstVisibleSize = 9_918,
            scrollOffset = 9_225,
        )

        assertThat(adjusted).isEqualTo(9_906)
    }

    @Test
    fun firstItemAtViewportTopGrows_doesNotAdjust() {
        val adjusted = SessionScrollStabilizer.adjustScrollOffset(
            lastFirstVisibleKey = "msg_prev",
            lastFirstVisibleSize = 9_237,
            firstVisibleKey = "msg_prev",
            firstVisibleSize = 9_918,
            scrollOffset = 0,
        )

        assertThat(adjusted).isNull()
    }

    @Test
    fun differentFirstVisibleItem_doesNotAdjust() {
        val adjusted = SessionScrollStabilizer.adjustScrollOffset(
            lastFirstVisibleKey = "msg_prev",
            lastFirstVisibleSize = 9_237,
            firstVisibleKey = "msg_other",
            firstVisibleSize = 9_918,
            scrollOffset = 9_225,
        )

        assertThat(adjusted).isNull()
    }

    @Test
    fun firstItemShrinksBelowOffset_clampsAtTop() {
        val adjusted = SessionScrollStabilizer.adjustScrollOffset(
            lastFirstVisibleKey = "msg_prev",
            lastFirstVisibleSize = 10_000,
            firstVisibleKey = "msg_prev",
            firstVisibleSize = 8_000,
            scrollOffset = 9_000,
        )

        assertThat(adjusted).isEqualTo(7_000)
    }
}
