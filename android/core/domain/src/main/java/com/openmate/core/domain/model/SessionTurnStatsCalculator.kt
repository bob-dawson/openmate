package com.openmate.core.domain.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

object SessionTurnStatsCalculator {
    /**
     * Stats for a completed turn identified by its final assistant message. Returns null when the
     * turn input cannot be located in [messages] (for example a truncated recent window), so the
     * caller can fall back to querying the full session history.
     */
    fun statsForTurn(messages: List<SessionMessage>, finalAssistantId: String): SessionTurnStats? {
        val endIndex = messages.indexOfFirst { it.id == finalAssistantId }
        if (endIndex < 0) return null
        val finalAssistant = messages[endIndex]
        if (finalAssistant.type != "assistant") return null
        val completedAt = finalAssistant.completedAt ?: return null
        val legacy = messages.none { it.type == "idle" }
        val inputIndex = inputIndex(messages, endIndex, legacy)
        if (inputIndex < 0) return null
        val startTime = messages[inputIndex].timeCreated
        if (completedAt < startTime) return null
        val steps = messages.subList(inputIndex + 1, endIndex + 1).filter { it.type == "assistant" }
        return SessionTurnStats(
            durationMs = completedAt - startTime,
            tokensPerSecond = tokensPerSecond(steps),
        )
    }

    /**
     * Stats from a known turn start and the turn's assistant steps (ordered oldest to newest,
     * including the final assistant message).
     */
    fun statsForTurnSlice(
        startTime: Long,
        completedAt: Long,
        steps: List<SessionMessage>,
    ): SessionTurnStats? {
        if (completedAt < startTime) return null
        return SessionTurnStats(
            durationMs = completedAt - startTime,
            tokensPerSecond = tokensPerSecond(steps),
        )
    }

    /**
     * Matches opencode TUI SessionTurn.tokensPerSecond: output+reasoning tokens across all steps
     * divided by summed provider streaming windows (firstToken -> streamed). Returns null when
     * any step lacks a streaming boundary or totals are not positive.
     */
    private fun tokensPerSecond(steps: List<SessionMessage>): Double? {
        if (steps.isEmpty()) return null
        var outputTokens = 0L
        var streamingMs = 0L
        for (step in steps) {
            val obj = runCatching { Json.parseToJsonElement(step.data).jsonObject }.getOrNull() ?: return null
            val timeObj = obj["time"]?.jsonObject ?: return null
            val streamed = timeObj["streamed"]?.jsonPrimitive?.longOrNull ?: return null
            val created = timeObj["created"]?.jsonPrimitive?.longOrNull ?: step.timeCreated
            val firstToken = timeObj["firstToken"]?.jsonPrimitive?.longOrNull ?: created
            streamingMs += maxOf(0L, streamed - firstToken)
            val tokensObj = obj["tokens"]?.jsonObject
            outputTokens += (tokensObj?.get("output")?.jsonPrimitive?.longOrNull ?: 0L) +
                (tokensObj?.get("reasoning")?.jsonPrimitive?.longOrNull ?: 0L)
        }
        if (outputTokens <= 0L || streamingMs <= 0L) return null
        return outputTokens * 1000.0 / streamingMs
    }

    private fun inputIndex(messages: List<SessionMessage>, endExclusive: Int, legacy: Boolean): Int {
        var input = -1
        for (index in endExclusive - 1 downTo 0) {
            val message = messages[index]
            if (message.type == "idle") return input
            if (message.type != "user" && message.type != "synthetic") continue
            if (legacy) return index
            input = index
        }
        return input
    }
}
