package com.openmate.core.database.dao

data class LastAssistantTime(
    val id: String,
    val timeCreated: Long,
    val completedAt: Long?,
)

data class MessagePosition(
    val id: String,
    val timeCreated: Long,
)
