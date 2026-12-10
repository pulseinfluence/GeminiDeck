package com.yash.geminideck.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Base64
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.yash.geminideck.data.model.TraceTone
import com.yash.geminideck.data.model.TtsPlaybackResult
import com.yash.geminideck.util.TraceLogger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

enum class SpeakReason {
    DIRECT_PROMPT,
    RADIO_SEGUE
}

class DjAudioEngine(
    private val context: Context,
    private val http: OkHttpClient,
    private val gson: Gson,
    private val trace: TraceLogger
) {
    companion object {
        private const val GROQ_SPEECH_URL = "https://api.groq.com/openai/v1/audio/speech"
        private const val GROQ_MODEL = "canopylabs/orpheus-v1-english"
        private const val GEMINI_TTS_MODEL = "gemini-3.8-flash-lite-tts"
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    }

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val speakMutex = Mutex()

    @Volatile
    private var activeTrack: AudioTrack? = null

    @Volatile
    private var systemTts: TextToSpeech? = null

    @Volatile
    private var systemTtsReady = false

    private var groqCooldownUntilMs = 0L
    private var geminiTtsCooldownUntilMs = 0L
    private val utteranceCallbacks = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()
    private val lastScratchAtMs = AtomicLong(0L)
    private val scratchBusy = AtomicBoolean(false)

    private val speechAudioAttrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANT)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    init {
        initSystemTts()
    }

    private fun initSystemTts() {
        runCatching {
            systemTts = TextToSpeech(context.applicationContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    systemTts?.language = Locale.US
                    systemTts?.setAudioAttributes(speechAudioAttrs)
                    systemTts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {}
                        override fun onDone(utteranceId: String?) {
                            utteranceId?.let { utteranceCallbacks.remove(it)?.complete(true) }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            utteranceId?.let { utteranceCallbacks.remove(it)?.complete(false) }
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            utteranceId?.let { utteranceCallbacks.remove(it)?.complete(false) }
                        }
                    })
                    systemTtsReady = true
                }
            }
        }
    }

    fun stopSpeaking() {
        runCatching { activeTrack?.stop() }
        runCatching { activeTrack?.release() }
        activeTrack = null
        runCatching { systemTts?.stop() }
        utteranceCallbacks.values.forEach { it.complete(false) }
        utteranceCallbacks.clear()
    }

    /**
     * Synthesizes a subtle tactile vinyl scratch grain burst via AudioTrack.
     */
    fun playScratchBurst(angularDeltaRad: Float) {
        val speed = min(2.4f, abs(angularDeltaRad) * 14f)
        if (speed < 0.08f) return
        val now = System.currentTimeMillis()
        if (now - lastScratchAtMs.get() < 50L) return
        if (!scratchBusy.compareAndSet(false, true)) return
        lastScratchAtMs.set(now)

        engineScope.launch {
            try {
                val sampleRate = 22050
                val sampleCount = (sampleRate * 0.040f).toInt()
                val pcm = ShortArray(sampleCount)
                var prev = 0f
                val cutoff = (0.18f + speed * 0.14f).coerceIn(0.15f, 0.7f)
                val amp = min(0.16f, speed * 0.06f)
                for (i in 0 until sampleCount) {
                    val env = sin((i.toFloat() / sampleCount) * PI).toFloat()
                    val white = (Math.random().toFloat() * 2f - 1f)
                    prev += cutoff * (white - prev)
                    pcm[i] = (prev * env * amp * Short.MAX_VALUE).toInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                }
                playPcmBlocking(pcm, sampleRate, AudioAttributes.USAGE_MEDIA, AudioAttributes.CONTENT_TYPE_SONIFICATION)
            } catch (_: Exception) {
            } finally {
                scratchBusy.set(false)
            }
        }
    }

    suspend fun speakWithDucking(
        script: String,
        reason: SpeakReason,
        groqApiKey: String,
        groqVoice: String,
        geminiApiKey: String,
        geminiVoice: String,
        onStateChanged: (speaking: Boolean, ducked: Boolean) -> Unit
    ): TtsPlaybackResult = speakMutex.withLock {
        val clean = script.replace(Regex("""\s+"""), " ").trim()
        if (clean.isBlank()) {
            return@withLock TtsPlaybackResult("system", 0L, false)
        }

        val focusReq = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(speechAudioAttrs)
            .setAcceptsDelayedFocusGain(false)
            .setWillPauseWhenDucked(false)
            .build()

        val focusResult = audioManager.requestAudioFocus(focusReq)
        val ducked = focusResult == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (ducked) {
            trace.log("AUDIOFOCUS", "Granted AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK", TraceTone.INFO)
        }

        onStateChanged(true, ducked)
        val startedAt = System.currentTimeMillis()
        var providerUsed = "system"
        var success = false

        try {
            playCallChime(connect = true)

            val now = System.currentTimeMillis()
            val canGroq = groqApiKey.isNotBlank() && now >= groqCooldownUntilMs
            val canGemini = geminiApiKey.isNotBlank() && now >= geminiTtsCooldownUntilMs

            when (reason) {
                SpeakReason.DIRECT_PROMPT -> {
                    // Direct user prompts -> Groq Orpheus first (saving Gemini TTS for 4-5 song segues)
                    if (canGroq) {
                        success = speakGroqOrpheus(clean, groqApiKey, groqVoice)
                        if (success) providerUsed = "groq"
                    }
                    if (!success && canGemini) {
                        success = speakGeminiTts(clean, geminiApiKey, geminiVoice)
                        if (success) providerUsed = "gemini"
                    }
                }
                SpeakReason.RADIO_SEGUE -> {
                    // 4-5 song radio segues -> Google Gemini TTS first -> Groq Orpheus fallback
                    if (canGemini) {
                        success = speakGeminiTts(clean, geminiApiKey, geminiVoice)
                        if (success) providerUsed = "gemini"
                    }
                    if (!success && canGroq) {
                        success = speakGroqOrpheus(clean, groqApiKey, groqVoice)
                        if (success) providerUsed = "groq"
                    }
                }
            }

            if (!success) {
                providerUsed = "system"
                success = speakSystemTts(clean)
            }

            playCallChime(connect = false)
        } finally {
            audioManager.abandonAudioFocusRequest(focusReq)
            onStateChanged(false, false)
            if (ducked) {
                trace.log("AUDIOFOCUS", "Abandoned transient duck focus.", TraceTone.INFO)
            }
        }

        val latency = System.currentTimeMillis() - startedAt
        trace.log("TTS", "Spoke via $providerUsed in ${latency}ms (ok=$success)", if (success) TraceTone.SUCCESS else TraceTone.WARN)
        TtsPlaybackResult(provider = providerUsed, latencyMs = latency, succeeded = success)
    }

    suspend fun previewGroqVoice(groqApiKey: String, voice: String): TtsPlaybackResult {
        val sample = "Checking levels on $voice. Gemini Deck booth is live and locked."
        return previewDirect(sample, "groq") {
            speakGroqOrpheus(sample, groqApiKey, voice)
        }
    }

    suspend fun previewGeminiVoice(geminiApiKey: String, voice: String): TtsPlaybackResult {
        val sample = "Voice check on $voice. Analog warmth ready for your next four-track run."
        return previewDirect(sample, "gemini") {
            speakGeminiTts(sample, geminiApiKey, voice)
        }
    }

    suspend fun previewSystemVoice(): TtsPlaybackResult {
        val sample = "Offline Android voice safety net ready on Gemini Deck."
        return previewDirect(sample, "system") {
            speakSystemTts(sample)
        }
    }

    private suspend fun previewDirect(
        @Suppress("UNUSED_PARAMETER") sample: String,
        provider: String,
        block: suspend () -> Boolean
    ): TtsPlaybackResult = speakMutex.withLock {
        val focusReq = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(speechAudioAttrs)
            .build()
        audioManager.requestAudioFocus(focusReq)
        val t0 = System.currentTimeMillis()
        val ok = try {
            playCallChime(connect = true)
            block().also { playCallChime(connect = false) }
        } finally {
            audioManager.abandonAudioFocusRequest(focusReq)
        }
        val latency = System.currentTimeMillis() - t0
        trace.log("TTS_PREVIEW", "$provider preview ok=$ok (${latency}ms)", if (ok) TraceTone.SUCCESS else TraceTone.WARN)
        TtsPlaybackResult(provider, latency, ok)
    }

    /**
     * Groq Orpheus V1 English: chunked <= 190 chars to respect Groq's 200-char limit.
     */
    private suspend fun speakGroqOrpheus(
        text: String,
        apiKey: String,
        voice: String
    ): Boolean = withContext(Dispatchers.IO) {
        val chunks = chunkText(text, maxLen = 190).take(2)
        if (chunks.isEmpty()) return@withContext false

        for (chunk in chunks) {
            val bodyJson = JsonObject().apply {
                addProperty("model", GROQ_MODEL)
                addProperty("voice", voice.ifBlank { "troy" })
                addProperty("input", chunk)
                addProperty("response_format", "wav")
            }
            val req = Request.Builder()
                .url(GROQ_SPEECH_URL)
                .header("Authorization", "Bearer ${apiKey.trim()}")
                .post(gson.toJson(bodyJson).toRequestBody(JSON_MEDIA))
                .build()

            try {
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        val err = resp.body?.string().orEmpty().take(90)
                        if (resp.code == 429) {
                            groqCooldownUntilMs = System.currentTimeMillis() + 5 * 60 * 1000L
                            trace.log("TTS_QUOTA", "Groq Orpheus 429 — 5m cooldown.", TraceTone.WARN)
                        } else {
                            trace.log("TTS_ERR", "Groq Orpheus HTTP ${resp.code}: $err", TraceTone.WARN)
                        }
                        return@withContext false
                    }
                    val wavBytes = resp.body?.bytes() ?: return@withContext false
                    if (!playWavBytes(wavBytes)) return@withContext false
                }
            } catch (e: Exception) {
                trace.log("TTS_ERR", "Groq Orpheus error: ${e.message}", TraceTone.WARN)
                return@withContext false
            }
        }
        true
    }

    private suspend fun speakGeminiTts(
        text: String,
        apiKey: String,
        voiceName: String
    ): Boolean = withContext(Dispatchers.IO) {
        val clipped = if (text.length <= 220) text else text.take(220)
        val payload = JsonObject().apply {
            add("contents", JsonArray().apply {
                add(JsonObject().apply {
                    add("parts", JsonArray().apply {
                        add(JsonObject().apply { addProperty("text", clipped) })
                    })
                })
            })
            add("generationConfig", JsonObject().apply {
                add("responseModalities", JsonArray().apply { add("AUDIO") })
                add("speechConfig", JsonObject().apply {
                    add("voiceConfig", JsonObject().apply {
                        add("prebuiltVoiceConfig", JsonObject().apply {
                            addProperty("voiceName", voiceName.ifBlank { "Charon" })
                        })
                    })
                })
            })
        }

        val url = "https://generativelanguage.googleapis.com/v1beta/models/$GEMINI_TTS_MODEL:generateContent?key=${URLEncoder.encode(apiKey.trim(), "UTF-8")}"
        val req = Request.Builder()
            .url(url)
            .post(gson.toJson(payload).toRequestBody(JSON_MEDIA))
            .build()

        try {
            http.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    if (resp.code == 429) {
                        geminiTtsCooldownUntilMs = System.currentTimeMillis() + 10 * 60 * 1000L
                        trace.log("TTS_QUOTA", "$GEMINI_TTS_MODEL 429 — 10m cooldown.", TraceTone.WARN)
                    } else {
                        trace.log("TTS_ERR", "$GEMINI_TTS_MODEL HTTP ${resp.code}", TraceTone.WARN)
                    }
                    return@withContext false
                }
                val json = gson.fromJson(raw, JsonObject::class.java)
                val inlineData = json?.getAsJsonArray("candidates")
                    ?.firstOrNull()?.asJsonObject
                    ?.getAsJsonObject("content")
                    ?.getAsJsonArray("parts")
                    ?.firstOrNull()?.asJsonObject
                    ?.getAsJsonObject("inlineData")
                    ?: return@withContext false

                val b64 = inlineData.get("data")?.asString ?: return@withContext false
                val mime = inlineData.get("mimeType")?.asString.orEmpty()
                val bytes = Base64.decode(b64, Base64.DEFAULT)

                return@withContext if (bytes.size >= 4 && String(bytes, 0, 4) == "RIFF") {
                    playWavBytes(bytes)
                } else {
                    val rateMatch = Regex("""rate=(\d+)""", RegexOption.IGNORE_CASE).find(mime)
                    val sampleRate = rateMatch?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 24000
                    playRawPcm16Bytes(bytes, sampleRate)
                }
            }
        } catch (e: Exception) {
            trace.log("TTS_ERR", "Gemini TTS error: ${e.message}", TraceTone.WARN)
            false
        }
    }

    private suspend fun speakSystemTts(text: String): Boolean {
        val tts = systemTts
        if (tts == null || !systemTtsReady) return false
        val utteranceId = UUID.randomUUID().toString()
        val done = CompletableDeferred<Boolean>()
        utteranceCallbacks[utteranceId] = done
        val params = Bundle().apply {
            putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
        }
        val queued = tts.speak(text, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
        if (queued != TextToSpeech.SUCCESS) {
            utteranceCallbacks.remove(utteranceId)
            return false
        }
        return withTimeoutOrNull(11_000L) { done.await() } ?: false
    }

    private suspend fun playCallChime(connect: Boolean) = withContext(Dispatchers.IO) {
        runCatching {
            val sampleRate = 24000
            val notes = if (connect) listOf(587.33, 880.0) else listOf(783.99, 523.25)
            val noteSamples = (sampleRate * 0.085).toInt()
            val gapSamples = (sampleRate * 0.015).toInt()
            val total = notes.size * noteSamples + gapSamples
            val pcm = ShortArray(total)

            notes.forEachIndexed { idx, freq ->
                val offset = idx * (noteSamples + gapSamples)
                for (i in 0 until noteSamples) {
                    val env = sin((i.toDouble() / noteSamples) * PI)
                    val sample = sin(2.0 * PI * freq * (i.toDouble() / sampleRate)) * env * 0.14
                    val pos = offset + i
                    if (pos < pcm.size) {
                        pcm[pos] = (sample * Short.MAX_VALUE).toInt().toShort()
                    }
                }
            }
            playPcmBlocking(pcm, sampleRate, AudioAttributes.USAGE_ASSISTANT, AudioAttributes.CONTENT_TYPE_SONIFICATION)
        }
    }

    private fun playWavBytes(wav: ByteArray): Boolean {
        if (wav.size < 44 || String(wav, 0, 4) != "RIFF") return false
        var sampleRate = 24000
        var channels = 1
        var dataOffset = -1
        var dataSize = 0
        var idx = 12
        val bb = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)

        while (idx + 8 <= wav.size) {
            val chunkId = String(wav, idx, 4)
            val chunkSize = bb.getInt(idx + 4)
            if (chunkSize < 0) break
            if (chunkId == "fmt " && idx + 24 <= wav.size) {
                channels = bb.getShort(idx + 10).toInt().coerceIn(1, 2)
                sampleRate = bb.getInt(idx + 12).coerceIn(8000, 48000)
            } else if (chunkId == "data") {
                dataOffset = idx + 8
                dataSize = min(chunkSize, wav.size - dataOffset)
                break
            }
            val nextIdx = idx.toLong() + 8L + chunkSize.toLong() + (chunkSize and 1).toLong()
            if (nextIdx <= idx || nextIdx > wav.size) break
            idx = nextIdx.toInt()
        }
        if (dataOffset < 0 || dataSize <= 2) return false
        val pcmCount = dataSize / 2
        val shorts = ShortArray(pcmCount)
        bb.position(dataOffset)
        bb.asShortBuffer().get(shorts)
        applyFadeEdges(shorts, sampleRate)
        return playPcmBlocking(
            pcm = shorts,
            sampleRate = sampleRate,
            usage = AudioAttributes.USAGE_ASSISTANT,
            contentType = AudioAttributes.CONTENT_TYPE_SPEECH,
            channels = channels
        )
    }

    private fun playRawPcm16Bytes(bytes: ByteArray, sampleRate: Int): Boolean {
        val count = bytes.size / 2
        if (count <= 0) return false
        val shorts = ShortArray(count)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
        applyFadeEdges(shorts, sampleRate)
        return playPcmBlocking(
            pcm = shorts,
            sampleRate = sampleRate,
            usage = AudioAttributes.USAGE_ASSISTANT,
            contentType = AudioAttributes.CONTENT_TYPE_SPEECH,
            channels = 1
        )
    }

    private fun applyFadeEdges(pcm: ShortArray, sampleRate: Int) {
        val fadeIn = min((sampleRate * 0.012f).toInt(), pcm.size / 4)
        val fadeOut = min((sampleRate * 0.025f).toInt(), pcm.size / 3)
        for (i in 0 until fadeIn) {
            pcm[i] = (pcm[i] * (i.toFloat() / fadeIn)).toInt().toShort()
        }
        for (i in 0 until fadeOut) {
            val pos = pcm.size - 1 - i
            pcm[pos] = (pcm[pos] * (i.toFloat() / fadeOut)).toInt().toShort()
        }
    }

    private fun playPcmBlocking(
        pcm: ShortArray,
        sampleRate: Int,
        usage: Int,
        contentType: Int,
        channels: Int = 1
    ): Boolean {
        if (pcm.isEmpty()) return false
        val safeRate = sampleRate.coerceIn(8000, 48000)
        val safeChannels = channels.coerceIn(1, 2)
        val channelMask = if (safeChannels == 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
        val byteLen = pcm.size * 2
        val minBuf = AudioTrack.getMinBufferSize(safeRate, channelMask, AudioFormat.ENCODING_PCM_16BIT)
            .let { if (it <= 0) 4096 else it }

        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(usage)
                        .setContentType(contentType)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(safeRate)
                        .setChannelMask(channelMask)
                        .build()
                )
                .setBufferSizeInBytes(maxOf(minBuf, byteLen))
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
        }.getOrNull() ?: return false

        if (track.state != AudioTrack.STATE_INITIALIZED) {
            runCatching { track.release() }
            return false
        }

        activeTrack = track
        return try {
            track.write(pcm, 0, pcm.size)
            track.play()
            val durationMs = ((pcm.size.toDouble() / safeChannels / safeRate) * 1000.0).toLong() + 40L
            var elapsed = 0L
            while (elapsed < durationMs && activeTrack === track) {
                val step = min(40L, durationMs - elapsed)
                Thread.sleep(step)
                elapsed += step
            }
            activeTrack === track
        } catch (_: Exception) {
            false
        } finally {
            runCatching { track.stop() }
            runCatching { track.release() }
            if (activeTrack === track) activeTrack = null
        }
    }

    private fun chunkText(text: String, maxLen: Int): List<String> {
        val sentences = text.split(Regex("""(?<=[.!?])\s+"""))
        val result = mutableListOf<String>()
        var current = ""
        for (s in sentences) {
            val candidate = if (current.isEmpty()) s else "$current $s"
            if (candidate.length <= maxLen) {
                current = candidate
            } else {
                if (current.isNotEmpty()) result.add(current)
                current = if (s.length <= maxLen) s else s.take(maxLen)
            }
        }
        if (current.isNotEmpty()) result.add(current)
        return result
    }

    fun release() {
        stopSpeaking()
        runCatching { systemTts?.shutdown() }
    }
}
