package com.openmate.feature.session

import com.google.common.truth.Truth.assertThat
import com.openmate.core.domain.model.SessionMessage
import org.junit.Test

class SessionBusyTimerCalculatorTest {

    @Test
    fun displayDuration_whenBusy_showsOnlyCurrentRoundElapsed() {
        val duration = SessionBusyTimerCalculator.displayDuration(
            totalDuration = 9_000L,
            currentBusyStart = 2_000L,
            now = 5_500L,
        )

        assertThat(duration).isEqualTo(3_500L)
    }

    @Test
    fun displayDuration_whenIdle_showsAccumulatedDuration() {
        val duration = SessionBusyTimerCalculator.displayDuration(
            totalDuration = 9_000L,
            currentBusyStart = null,
            now = 5_500L,
        )

        assertThat(duration).isEqualTo(9_000L)
    }

    @Test
    fun lastRoundDuration_usesLatestUserRoundAndLastMessageTime() {
        val messages = listOf(
            user(id = "user_old", timeCreated = 1_000L, roundMark = true),
            assistant(id = "assistant_old", timeCreated = 1_100L, completedAt = 1_200L, roundMark = true),
            user(id = "user_current", timeCreated = 5_000L, roundMark = true),
            assistant(id = "assistant_current", timeCreated = 6_000L, completedAt = 9_500L, roundMark = true),
        )

        val duration = SessionBusyTimerCalculator.lastRoundDuration(messages)

        assertThat(duration).isEqualTo(4_500L)
    }

    @Test
    fun lastRoundDuration_wakeTurnAfterIdle_startsFromSyntheticNotice() {
        val messages = listOf(
            user(id = "user_old", timeCreated = 1_000L, roundMark = true),
            assistant(id = "assistant_old", timeCreated = 1_100L, completedAt = 2_000L, roundMark = true),
            message(id = "idle_1", type = "idle", timeCreated = 2_100L),
            message(id = "synthetic_shell", type = "synthetic", timeCreated = 10_000L),
            assistant(id = "assistant_wake", timeCreated = 10_100L, completedAt = 12_000L, roundMark = true),
            message(id = "idle_2", type = "idle", timeCreated = 12_100L),
        )

        val duration = SessionBusyTimerCalculator.lastRoundDuration(messages)

        assertThat(duration).isEqualTo(2_000L)
    }

    @Test
    fun lastRoundDuration_steerMidTurn_keepsInitialInputStart() {
        val messages = listOf(
            message(id = "idle_1", type = "idle", timeCreated = 500L),
            user(id = "user_initial", timeCreated = 1_000L, roundMark = true),
            assistant(id = "assistant_step", timeCreated = 1_500L, completedAt = 2_000L, roundMark = false),
            user(id = "user_steer", timeCreated = 2_500L, roundMark = false),
            assistant(id = "assistant_final", timeCreated = 3_000L, completedAt = 5_000L, roundMark = true),
            message(id = "idle_2", type = "idle", timeCreated = 5_100L),
        )

        val duration = SessionBusyTimerCalculator.lastRoundDuration(messages)

        assertThat(duration).isEqualTo(4_000L)
    }

    @Test
    fun lastRoundDuration_ignoresEarlierCompletedAssistantBeforeMinimum() {
        val messages = listOf(
            user(id = "user_old", timeCreated = 1_000L, roundMark = true),
            assistant(id = "assistant_old", timeCreated = 1_100L, completedAt = 2_000L, roundMark = true),
            message(id = "idle_1", type = "idle", timeCreated = 2_100L),
            user(id = "user_current", timeCreated = 10_000L, roundMark = true),
            assistant(id = "assistant_running", timeCreated = 10_100L, completedAt = null, roundMark = false),
        )

        val duration = SessionBusyTimerCalculator.lastRoundDuration(messages, minimumCompletedAt = 10_000L)

        assertThat(duration).isNull()
    }

    @Test
    fun lastRoundDuration_truncatedWindowWithoutTurnInput_returnsNull() {
        val messages = listOf(
            assistant(id = "assistant_step", timeCreated = 10_000L, completedAt = 11_000L, roundMark = false),
            assistant(id = "assistant_final", timeCreated = 19_000L, completedAt = 20_000L, roundMark = true),
            message(id = "idle_1", type = "idle", timeCreated = 20_100L),
        )

        val duration = SessionBusyTimerCalculator.lastRoundDuration(messages)

        assertThat(duration).isNull()
    }

    @Test
    fun findBusyStart_afterIdle_usesSyntheticNoticeTime() {
        val messages = listOf(
            user(id = "user_old", timeCreated = 1_000L, roundMark = true),
            assistant(id = "assistant_old", timeCreated = 1_100L, completedAt = 2_000L, roundMark = true),
            message(id = "idle_1", type = "idle", timeCreated = 2_100L),
            message(id = "synthetic_shell", type = "synthetic", timeCreated = 10_000L),
            assistant(id = "assistant_wake", timeCreated = 10_100L, completedAt = null, roundMark = false),
        )

        val start = SessionBusyTimerCalculator.findBusyStart(messages)

        assertThat(start).isEqualTo(10_000L)
    }

    @Test
    fun findBusyStart_steerMidTurn_keepsInitialInputStart() {
        val messages = listOf(
            message(id = "idle_1", type = "idle", timeCreated = 500L),
            user(id = "user_initial", timeCreated = 1_000L, roundMark = true),
            assistant(id = "assistant_step", timeCreated = 1_500L, completedAt = 2_000L, roundMark = false),
            user(id = "user_steer", timeCreated = 2_500L, roundMark = false),
            assistant(id = "assistant_running", timeCreated = 3_000L, completedAt = null, roundMark = false),
        )

        val start = SessionBusyTimerCalculator.findBusyStart(messages)

        assertThat(start).isEqualTo(1_000L)
    }

    @Test
    fun findBusyStart_afterIdleWithoutInput_usesRunningAssistantTime() {
        val messages = listOf(
            user(id = "user_old", timeCreated = 1_000L, roundMark = true),
            assistant(id = "assistant_old", timeCreated = 1_100L, completedAt = 2_000L, roundMark = true),
            message(id = "idle_1", type = "idle", timeCreated = 2_100L),
            assistant(id = "assistant_running", timeCreated = 4_000L, completedAt = null, roundMark = false),
        )

        val start = SessionBusyTimerCalculator.findBusyStart(messages)

        assertThat(start).isEqualTo(4_000L)
    }

    @Test
    fun syncedCurrentRoundUserWithoutAssistantYet_startsFromUserTime() {
        val messages = listOf(
            user(id = "user_old", timeCreated = 1_000L, roundMark = true),
            assistant(id = "assistant_done", timeCreated = 1_100L, completedAt = 1_200L, roundMark = true),
            user(id = "user_current", timeCreated = 2_000L, roundMark = true),
        )

        val start = SessionBusyTimerCalculator.findBusyStart(messages)

        assertThat(start).isEqualTo(2_000L)
    }

    @Test
    fun staleRoundMarkedUserFromCompletedTurn_isIgnored() {
        val messages = listOf(
            user(id = "user_old", timeCreated = 1_000L, roundMark = true),
            assistant(id = "assistant_done", timeCreated = 1_100L, completedAt = 1_200L, roundMark = true),
            assistant(id = "assistant_running", timeCreated = 2_000L, completedAt = null, roundMark = false),
        )

        val start = SessionBusyTimerCalculator.findBusyStart(messages)

        assertThat(start).isNull()
    }

    @Test
    fun latestRoundMarkedUserWithoutCompletedAssistantAfterIt_isUsed() {
        val messages = listOf(
            user(id = "user_old", timeCreated = 1_000L, roundMark = true),
            assistant(id = "assistant_done", timeCreated = 1_100L, completedAt = 1_200L, roundMark = true),
            user(id = "user_current", timeCreated = 2_000L, roundMark = true),
            assistant(id = "assistant_running", timeCreated = 2_100L, completedAt = null, roundMark = false),
        )

        val start = SessionBusyTimerCalculator.findBusyStart(messages)

        assertThat(start).isEqualTo(2_000L)
    }

    private fun user(id: String, timeCreated: Long, roundMark: Boolean) =
        SessionMessage(
            id = id,
            sessionId = "session",
            type = "user",
            data = "{}",
            timeCreated = timeCreated,
            timeUpdated = timeCreated,
            roundMark = roundMark,
        )

    private fun message(id: String, type: String, timeCreated: Long) =
        SessionMessage(
            id = id,
            sessionId = "session",
            type = type,
            data = "{}",
            timeCreated = timeCreated,
            timeUpdated = timeCreated,
            roundMark = true,
        )

    private fun assistant(id: String, timeCreated: Long, completedAt: Long?, roundMark: Boolean) =
        SessionMessage(
            id = id,
            sessionId = "session",
            type = "assistant",
            data = "{}",
            timeCreated = timeCreated,
            timeUpdated = completedAt ?: timeCreated,
            completedAt = completedAt,
            roundMark = roundMark,
        )
}
