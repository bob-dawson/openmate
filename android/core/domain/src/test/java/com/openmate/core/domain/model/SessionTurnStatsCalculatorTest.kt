package com.openmate.core.domain.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SessionTurnStatsCalculatorTest {

    @Test
    fun statsForTurn_matchesTuiDurationAndTokensPerSecond() {
        val messages = listOf(
            SessionMessage(
                id = "user",
                sessionId = "session",
                type = "user",
                data = "{}",
                timeCreated = 1_000L,
                timeUpdated = 1_000L,
                roundMark = true,
            ),
            SessionMessage(
                id = "step-1",
                sessionId = "session",
                type = "assistant",
                data = """{"time":{"created":1100,"firstToken":1200,"streamed":1400},"tokens":{"output":100,"reasoning":20}}""",
                timeCreated = 1_100L,
                timeUpdated = 1_400L,
                completedAt = 1_500L,
                roundMark = false,
            ),
            SessionMessage(
                id = "final",
                sessionId = "session",
                type = "assistant",
                data = """{"time":{"created":2000,"firstToken":2100,"streamed":2400},"tokens":{"output":200,"reasoning":30}}""",
                timeCreated = 2_000L,
                timeUpdated = 3_000L,
                completedAt = 3_000L,
                roundMark = true,
            ),
        )

        val stats = SessionTurnStatsCalculator.statsForTurn(messages, "final")

        assertThat(stats).isEqualTo(SessionTurnStats(durationMs = 2_000L, tokensPerSecond = 700.0))
    }

    @Test
    fun statsForTurn_missingStreamBoundary_keepsDurationWithoutSpeed() {
        val messages = listOf(
            SessionMessage(
                id = "user",
                sessionId = "session",
                type = "user",
                data = "{}",
                timeCreated = 1_000L,
                timeUpdated = 1_000L,
            ),
            SessionMessage(
                id = "final",
                sessionId = "session",
                type = "assistant",
                data = """{"time":{"created":2000},"tokens":{"output":200,"reasoning":30}}""",
                timeCreated = 2_000L,
                timeUpdated = 3_000L,
                completedAt = 3_000L,
            ),
        )

        val stats = SessionTurnStatsCalculator.statsForTurn(messages, "final")

        assertThat(stats).isEqualTo(SessionTurnStats(durationMs = 2_000L, tokensPerSecond = null))
    }

    @Test
    fun statsForTurn_truncatedWindowWithoutInput_returnsNull() {
        val messages = listOf(
            SessionMessage(
                id = "final",
                sessionId = "session",
                type = "assistant",
                data = """{"time":{"created":2000,"firstToken":2100,"streamed":2400},"tokens":{"output":200,"reasoning":30}}""",
                timeCreated = 2_000L,
                timeUpdated = 3_000L,
                completedAt = 3_000L,
            ),
            SessionMessage(
                id = "idle",
                sessionId = "session",
                type = "idle",
                data = "{}",
                timeCreated = 3_100L,
                timeUpdated = 3_100L,
            ),
        )

        val stats = SessionTurnStatsCalculator.statsForTurn(messages, "final")

        assertThat(stats).isNull()
    }

    @Test
    fun statsForTurn_wakeTurnStartsFromSyntheticNotice() {
        val messages = listOf(
            SessionMessage(
                id = "user-old",
                sessionId = "session",
                type = "user",
                data = "{}",
                timeCreated = 1_000L,
                timeUpdated = 1_000L,
            ),
            SessionMessage(
                id = "assistant-old",
                sessionId = "session",
                type = "assistant",
                data = """{"time":{"created":1100,"firstToken":1200,"streamed":1400},"tokens":{"output":100,"reasoning":20}}""",
                timeCreated = 1_100L,
                timeUpdated = 1_500L,
                completedAt = 1_500L,
            ),
            SessionMessage(
                id = "idle",
                sessionId = "session",
                type = "idle",
                data = "{}",
                timeCreated = 1_600L,
                timeUpdated = 1_600L,
            ),
            SessionMessage(
                id = "synthetic",
                sessionId = "session",
                type = "synthetic",
                data = "{}",
                timeCreated = 10_000L,
                timeUpdated = 10_000L,
            ),
            SessionMessage(
                id = "final",
                sessionId = "session",
                type = "assistant",
                data = """{"time":{"created":10100,"firstToken":10200,"streamed":10400},"tokens":{"output":200,"reasoning":30}}""",
                timeCreated = 10_100L,
                timeUpdated = 12_000L,
                completedAt = 12_000L,
            ),
        )

        val stats = SessionTurnStatsCalculator.statsForTurn(messages, "final")

        assertThat(stats).isEqualTo(SessionTurnStats(durationMs = 2_000L, tokensPerSecond = 230_000.0 / 200.0))
    }
}
