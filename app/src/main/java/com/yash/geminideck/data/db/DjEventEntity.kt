package com.yash.geminideck.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "dj_events")
data class DjEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMs: Long,
    val trackUri: String,
    val artist: String,
    val listenedMs: Long,
    val skippedEarly: Boolean, // true if skipped in < 30s
    val ttsProvider: String,   // "groq" | "gemini" | "system"
    val ttsLatencyMs: Long
)
