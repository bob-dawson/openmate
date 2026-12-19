package com.openmate.feature.session

import com.openmate.core.domain.model.SessionMessage

object SessionBusyTimerCalculator {
    fun displayDuration(totalDuration: Long?, currentBusyStart: Long?, now: Long): Long? {
        return if (currentBusyStart != null) {
            maxOf(0L, now - currentBusyStart)
        } else {
            totalDuration
        }
    }

    /**
     * Duration of the last completed turn, matching opencode TUI: from the turn's first input
     * (user or synthetic message after the previous idle marker) to the last completed assistant
     * message. Uses message timestamps so delayed sync/background resume does not inflate it.
     */
    fun lastRoundDuration(messages: List<SessionMessage>, minimumCompletedAt: Long? = null): Long? {
        if (messages.isEmpty()) return null
        val legacy = messages.none { it.type == "idle" }
        val endIndex = messages.indexOfLast { message ->
            if (message.type != "assistant") return@indexOfLast false
            val completedAt = message.completedAt ?: return@indexOfLast false
            minimumCompletedAt == null || completedAt >= minimumCompletedAt
        }
        if (endIndex < 0) return null
        val finalAssistant = messages[endIndex]
        val completedAt = finalAssistant.completedAt ?: return null
        val inputIndex = inputIndex(messages, endIndex, legacy)
        if (inputIndex < 0) return null
        val start = messages[inputIndex].timeCreated
        if (completedAt < start) return null
        return (completedAt - start).takeIf { it > 0L }
    }

    fun findBusyStart(messages: List<SessionMessage>): Long? {
        if (messages.isEmpty()) return null
        val legacy = messages.none { it.type == "idle" }
        val inputIndex = inputIndex(messages, messages.size, legacy)
        if (inputIndex < 0) {
            if (legacy) return null
            val lastIdleIndex = messages.indexOfLast { it.type == "idle" }
            return messages.drop(lastIdleIndex + 1)
                .lastOrNull { it.type == "assistant" && it.completedAt == null }
                ?.timeCreated
        }
        val input = messages[inputIndex]
        if (legacy) {
            val hasCompletedAssistantAfter = messages.subList(inputIndex + 1, messages.size).any {
                it.type == "assistant" && it.completedAt != null && it.roundMark
            }
            if (hasCompletedAssistantAfter) return null
        }
        return input.timeCreated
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
