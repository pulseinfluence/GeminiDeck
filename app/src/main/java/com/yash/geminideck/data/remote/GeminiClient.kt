package com.yash.geminideck.data.remote

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.yash.geminideck.data.model.GeminiCurationResult
import com.yash.geminideck.data.model.TraceTone
import com.yash.geminideck.data.model.TrackItem
import com.yash.geminideck.data.vault.SecureKeyVault
import com.yash.geminideck.util.TraceLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class GeminiClient(
    private val http: OkHttpClient,
    private val gson: Gson,
    private val trace: TraceLogger
) {
    companion object {
        private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models"
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    }

    fun getDaypartContext(): Pair<String, String> {
        val cal = Calendar.getInstance()
        val hr = cal.get(Calendar.HOUR_OF_DAY)
        val timeStr = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())
        val daypart = when (hr) {
            in 5..11 -> "Morning"
            in 12..16 -> "Afternoon"
            in 17..21 -> "Evening"
            else -> "Late Night"
        }
        return timeStr to daypart
    }

    /**
     * 1-call strict JSON 4-song curation.
     * Omits temperature, topK, topP, and frequency/presence penalties as required for Gemini 3.5 Flash-Lite.
     */
    suspend fun curateSet(
        apiKey: String,
        primaryModel: String,
        userPrompt: String,
        discoveryPct: Int,
        nowPlaying: TrackItem?,
        tasteSummary: String,
        earlySkipHints: String
    ): GeminiCurationResult {
        val (timeStr, daypart) = getDaypartContext()
        val nowPlayingStr = nowPlaying?.let { "${it.name} by ${it.artist}" } ?: "None"
        val skipSection = if (earlySkipHints.isNotBlank()) "\n- Avoid vibe/artists recently skipped early: $earlySkipHints" else ""

        val prompt = """
You are GEMINI DECK's RJ: a sharp, confident music-encyclopedia DJ who knows real producers, drum machines, synth patches, sample flips, and studio lore.
Context:
- Local time: $timeStr ($daypart)
- Now playing: $nowPlayingStr
- User taste: ${tasteSummary.ifBlank { "Open-format electronic, R&B, indie" }}$skipSection
- Familiar/Discovery balance: ${100 - discoveryPct}% Familiar / $discoveryPct% Discovery
- User request: "$userPrompt"

Pick 4 cohesive tracks (or 1 if the user explicitly asked for a single song) suited to the request and moment.
Rules for dj_intro:
- Strictly under 185 characters.
- Reference a real producer, synth, sample, or studio detail about the opener.
- Zero cheesy jokes, zero filler clichés like "sliding into" or "vibes".

Return ONLY valid JSON:
{"dj_intro":"...","playlist_name":"...","queries":["Track Title - Artist Name"]}
        """.trimIndent()

        val rawJson = generateWithFallback(
            apiKey = apiKey,
            primaryModel = primaryModel,
            prompt = prompt,
            jsonMode = true,
            maxOutputTokens = 320
        )

        val cleaned = rawJson
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val parsed = gson.fromJson(cleaned, JsonObject::class.java)
        val intro = clampScript(parsed.get("dj_intro")?.asString.orEmpty())
        val playlistName = parsed.get("playlist_name")?.asString?.takeIf { it.isNotBlank() } ?: "$daypart Set"
        val queries = parsed.getAsJsonArray("queries")
            ?.mapNotNull { it.asString?.trim()?.takeIf { q -> q.isNotBlank() } }
            ?.take(4)
            .orEmpty()

        if (queries.isEmpty()) throw IllegalStateException("Gemini returned empty track queries.")
        return GeminiCurationResult(
            djIntro = intro.ifBlank { "Cueing ${queries.first()} for this $daypart run." },
            playlistName = playlistName,
            queries = queries
        )
    }

    suspend fun generateContinuationQueries(
        apiKey: String,
        primaryModel: String,
        currentTrack: TrackItem?,
        recentTrackNames: List<String>,
        tasteSummary: String
    ): List<String> {
        val (timeStr, daypart) = getDaypartContext()
        val prompt = """
Continue this live DJ set with 4 fresh tracks matching the sonic pocket at $timeStr ($daypart).
Now playing: ${currentTrack?.let { "${it.name} - ${it.artist}" } ?: "None"}.
Avoid repeating: ${recentTrackNames.takeLast(5).joinToString("; ").ifBlank { "None" }}.
Taste: ${tasteSummary.ifBlank { "Eclectic nocturnal electronic & soul" }}.
Return ONLY valid JSON:
{"queries":["Song - Artist","Song - Artist","Song - Artist","Song - Artist"]}
        """.trimIndent()

        val raw = generateWithFallback(
            apiKey = apiKey,
            primaryModel = primaryModel,
            prompt = prompt,
            jsonMode = true,
            maxOutputTokens = 200
        )
        val cleaned = raw.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val parsed = gson.fromJson(cleaned, JsonObject::class.java)
        return parsed.getAsJsonArray("queries")
            ?.mapNotNull { it.asString?.trim()?.takeIf { q -> q.isNotBlank() } }
            ?.take(4)
            .orEmpty()
    }

    suspend fun generateRadioSegue(
        apiKey: String,
        primaryModel: String,
        prevTrack: TrackItem,
        nextTrack: TrackItem
    ): String {
        val (_, daypart) = getDaypartContext()
        val prompt = """
You are a sharp, music-encyclopedia Radio Jockey on a $daypart broadcast.
Transitioning from "${prevTrack.name}" by ${prevTrack.artist} into "${nextTrack.name}" by ${nextTrack.artist}.
Write 1-2 crisp spoken sentences strictly UNDER 185 characters total.
Drop one real production, synth, sample, or label lore note about ${nextTrack.artist} or "${nextTrack.name}".
No cheesy jokes, no hashtags, no emojis, no clichés.
        """.trimIndent()

        val raw = generateWithFallback(
            apiKey = apiKey,
            primaryModel = primaryModel,
            prompt = prompt,
            jsonMode = false,
            maxOutputTokens = 110
        )
        return clampScript(raw)
    }

    private suspend fun generateWithFallback(
        apiKey: String,
        primaryModel: String,
        prompt: String,
        jsonMode: Boolean,
        maxOutputTokens: Int
    ): String = withContext(Dispatchers.IO) {
        val chain = listOf(primaryModel) + SecureKeyVault.GEMINI_MODEL_CHAIN.filter { it != primaryModel }
        var lastErr = "All Gemini models busy."

        // Omit custom temperature, topK, topP, frequencyPenalty, presencePenalty!
        val genConfig = JsonObject().apply {
            addProperty("maxOutputTokens", maxOutputTokens)
            if (jsonMode) addProperty("responseMimeType", "application/json")
        }
        val payload = JsonObject().apply {
            add("contents", JsonArray().apply {
                add(JsonObject().apply {
                    add("parts", JsonArray().apply {
                        add(JsonObject().apply { addProperty("text", prompt) })
                    })
                })
            })
            add("generationConfig", genConfig)
        }
        val payloadJson = gson.toJson(payload)

        for (model in chain) {
            for (attempt in 0 until 2) {
                val url = "$BASE_URL/$model:generateContent?key=${URLEncoder.encode(apiKey.trim(), "UTF-8")}"
                val req = Request.Builder()
                    .url(url)
                    .post(payloadJson.toRequestBody(JSON_MEDIA))
                    .build()
                try {
                    http.newCall(req).execute().use { resp ->
                        val raw = resp.body?.string().orEmpty()
                        val data = runCatching { gson.fromJson(raw, JsonObject::class.java) }.getOrNull()
                        if (resp.isSuccessful) {
                            val text = data?.getAsJsonArray("candidates")
                                ?.firstOrNull()?.asJsonObject
                                ?.getAsJsonObject("content")
                                ?.getAsJsonArray("parts")
                                ?.joinToString("") { it.asJsonObject.get("text")?.asString.orEmpty() }
                                ?.trim()
                                .orEmpty()
                            if (text.isNotBlank()) {
                                if (model != primaryModel) {
                                    trace.log("GEMINI_FALLBACK", "Served via $model", TraceTone.WARN)
                                } else {
                                    trace.log("GEMINI", "Curated via $model (${text.length} chars)", TraceTone.SUCCESS)
                                }
                                return@withContext text
                            }
                            lastErr = "Empty response from $model"
                        } else {
                            lastErr = data?.getAsJsonObject("error")?.get("message")?.asString
                                ?: "Gemini HTTP ${resp.code}"
                            val transient = resp.code == 429 || resp.code >= 500 ||
                                lastErr.contains("overloaded", ignoreCase = true) ||
                                lastErr.contains("unavailable", ignoreCase = true)
                            if (!transient) throw IllegalStateException(lastErr)
                            trace.log("GEMINI_RETRY", "$model HTTP ${resp.code}, falling back...", TraceTone.WARN)
                        }
                    }
                } catch (e: Exception) {
                    val msg = e.message ?: "Network error"
                    if (msg.contains("API key not valid", true) || msg.contains("INVALID_ARGUMENT", true)) {
                        throw e
                    }
                    lastErr = msg
                    trace.log("GEMINI_RETRY", "$model error: ${msg.take(56)}", TraceTone.WARN)
                }
                delay(450L * (attempt + 1))
            }
        }
        throw IllegalStateException(lastErr)
    }

    private fun clampScript(input: String): String {
        val clean = input.replace(Regex("""\s+"""), " ").trim()
        if (clean.length <= 185) return clean
        val slice = clean.take(185)
        val endIdx = maxOf(slice.lastIndexOf('.'), slice.lastIndexOf('!'), slice.lastIndexOf('?'))
        return if (endIdx >= 70) slice.substring(0, endIdx + 1).trim() else slice.trimEnd(',', ';', ' ') + "."
    }
}
