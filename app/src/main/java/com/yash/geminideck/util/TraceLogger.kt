package com.yash.geminideck.util

import com.yash.geminideck.data.model.TraceEntry
import com.yash.geminideck.data.model.TraceTone
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

class TraceLogger {
    private val seq = AtomicLong(1L)
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    private val _entries = MutableStateFlow(
        listOf(
            TraceEntry(
                id = 0L,
                timestamp = timeFmt.format(Date()),
                tag = "BOOT",
                message = "GEMINI DECK Stage 2 initialized (gemini-3.5-flash-lite + Keystore Vault).",
                tone = TraceTone.INFO
            )
        )
    )
    val entries: StateFlow<List<TraceEntry>> = _entries.asStateFlow()

    fun log(tag: String, message: String, tone: TraceTone = TraceTone.INFO) {
        val next = TraceEntry(
            id = seq.getAndIncrement(),
            timestamp = timeFmt.format(Date()),
            tag = tag,
            message = message,
            tone = tone
        )
        _entries.value = (_entries.value + next).takeLast(160)
    }

    fun clear() {
        _entries.value = listOf(
            TraceEntry(
                id = seq.getAndIncrement(),
                timestamp = timeFmt.format(Date()),
                tag = "CLEARED",
                message = "Trace log cleared.",
                tone = TraceTone.INFO
            )
        )
    }
}
