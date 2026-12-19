package com.openmate.core.domain.model

data class SessionTurnStats(
    val durationMs: Long,
    val tokensPerSecond: Double?,
)
