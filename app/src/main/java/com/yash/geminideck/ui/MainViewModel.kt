package com.yash.geminideck.ui

import android.app.Activity
import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.yash.geminideck.GeminiDeckApp
import com.yash.geminideck.data.db.DjEventEntity
import com.yash.geminideck.data.model.DeckPreferences
import com.yash.geminideck.data.model.TraceEntry
import com.yash.geminideck.data.model.TraceTone
import com.yash.geminideck.data.model.VaultCredentials
import com.yash.geminideck.service.DeckRuntimeState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as GeminiDeckApp
    private val dao = app.database.djEventDao()

    val runtimeState: StateFlow<DeckRuntimeState> = app.controller.state

    val credentials: StateFlow<VaultCredentials> = app.vault.credentialsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, VaultCredentials())

    val preferences: StateFlow<DeckPreferences> = app.vault.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, DeckPreferences())

    val traceEntries: StateFlow<List<TraceEntry>> = app.trace.entries

    val recentTelemetry: StateFlow<List<DjEventEntity>> = dao.observeRecentEvents()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val totalTelemetryCount: StateFlow<Int> = dao.observeTotalCount()
        .stateIn(viewModelScope, SharingStarted.Lazily, 0)

    val earlySkipCount: StateFlow<Int> = dao.observeEarlySkipCount()
        .stateIn(viewModelScope, SharingStarted.Lazily, 0)

    val avgTtsLatencyMs: StateFlow<Long> = dao.observeAvgTtsLatency()
        .map { (it ?: 0.0).toLong() }
        .stateIn(viewModelScope, SharingStarted.Lazily, 0L)

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _isListeningMic = MutableStateFlow(false)
    val isListeningMic: StateFlow<Boolean> = _isListeningMic.asStateFlow()

    private val _isPreviewingVoice = MutableStateFlow(false)
    val isPreviewingVoice: StateFlow<Boolean> = _isPreviewingVoice.asStateFlow()

    fun setMicListening(listening: Boolean) {
        _isListeningMic.value = listening
    }

    fun clearToast() {
        _toastMessage.value = null
    }

    fun showToast(msg: String) {
        _toastMessage.value = msg
    }

    fun ensureForegroundService() {
        app.controller.startService(app)
    }

    fun reconnectAppRemote() {
        app.controller.connectSpotifyAppRemote(app)
        showToast("Connecting Spotify App Remote...")
    }

    fun submitPrompt(prompt: String) {
        app.controller.submitUserPrompt(prompt)
    }

    fun togglePlayPause() = app.controller.togglePlayPause()
    fun skipNext() = app.controller.skipNext()
    fun skipPrevious() = app.controller.skipPrevious()
    fun toggleShuffle() = app.controller.toggleShuffle()
    fun seekTo(ms: Long) = app.controller.seekTo(ms)
    fun setScratching(scratching: Boolean, deltaRad: Float = 0f, seekDeltaMs: Long = 0L) =
        app.controller.setScratching(scratching, deltaRad, seekDeltaMs)

    fun playQueueIndex(index: Int) = app.controller.playQueueIndex(index)
    fun pushQueueItem(index: Int) {
        app.controller.pushQueueItem(index)
        showToast("Added to Spotify queue")
    }

    fun refreshDevices() {
        app.controller.refreshDevices()
        showToast("Refreshing devices...")
    }

    fun selectDevice(id: String) = app.controller.selectDevice(id)
    fun dismissBanner() = app.controller.dismissBanner()

    fun startSpotifyLogin(activity: Activity) {
        viewModelScope.launch {
            val clientId = app.vault.getCredentials().spotifyClientId.trim()
            if (clientId.isBlank()) {
                showToast("Enter Spotify Client ID in Vault first")
                return@launch
            }
            app.spotifyWeb.startPkceLogin(activity, clientId)
        }
    }

    fun handleOAuthCallback(uri: Uri) {
        if (uri.scheme != "geminideck" || uri.host != "callback") return
        viewModelScope.launch {
            val res = app.spotifyWeb.handleAuthRedirect(uri)
            if (res.isSuccess) {
                app.vault.updatePreferences { it.copy(demoMode = false) }
                app.controller.refreshDevices()
                app.controller.connectSpotifyAppRemote(app)
                showToast("Spotify connected")
            } else {
                app.controller.showError(res.exceptionOrNull()?.message ?: "Spotify login failed")
            }
        }
    }

    fun disconnectSpotify() {
        viewModelScope.launch {
            app.vault.clearSpotifyTokens()
            app.controller.disconnectAppRemote()
            showToast("Spotify disconnected")
        }
    }

    fun saveVaultCredentials(
        spotifyClientId: String,
        geminiApiKey: String,
        groqApiKey: String,
        primaryModel: String
    ) {
        viewModelScope.launch {
            app.vault.saveApiKeys(spotifyClientId, geminiApiKey, groqApiKey, primaryModel)
            app.trace.log("VAULT", "Saved encrypted credentials via AndroidKeyStore AES-GCM.", TraceTone.SUCCESS)
            showToast("Encrypted Vault saved")
        }
    }

    fun setDemoMode(enabled: Boolean) {
        viewModelScope.launch {
            app.vault.updatePreferences { it.copy(demoMode = enabled) }
            if (enabled) {
                app.controller.startDemoIfEmpty(autoPlay = true)
                app.controller.refreshDevices()
                showToast("Demo Simulation active")
            } else {
                app.controller.connectSpotifyAppRemote(app)
                showToast("Live Spotify mode")
            }
        }
    }

    fun toggleRadioSegue() {
        viewModelScope.launch {
            val current = preferences.value.radioSegueEnabled
            app.vault.updatePreferences { it.copy(radioSegueEnabled = !current) }
            showToast(if (!current) "Radio segues ON" else "Radio segues OFF")
        }
    }

    fun toggleVoiceMuted() {
        viewModelScope.launch {
            val current = preferences.value.voiceMuted
            if (!current) app.audioEngine.stopSpeaking()
            app.vault.updatePreferences { it.copy(voiceMuted = !current) }
            showToast(if (!current) "DJ voice muted" else "DJ voice active")
        }
    }

    fun toggleScratchFx() {
        viewModelScope.launch {
            val current = preferences.value.scratchFxEnabled
            app.vault.updatePreferences { it.copy(scratchFxEnabled = !current) }
        }
    }

    fun cycleLedMode() {
        viewModelScope.launch {
            app.vault.updatePreferences { it.copy(ledMode = it.ledMode.next()) }
        }
    }

    fun setDiscoveryRatio(pct: Int) {
        viewModelScope.launch {
            app.vault.updatePreferences { it.copy(discoveryRatio = pct.coerceIn(0, 100)) }
        }
    }

    fun setGeminiVoice(voice: String) {
        viewModelScope.launch {
            app.vault.updatePreferences { it.copy(geminiVoice = voice) }
            showToast("Gemini voice: $voice")
        }
    }

    fun setGroqVoice(voice: String) {
        viewModelScope.launch {
            app.vault.updatePreferences { it.copy(groqVoice = voice) }
            showToast("Groq voice: $voice")
        }
    }

    fun previewGroqVoice(draftKey: String, voice: String) {
        viewModelScope.launch {
            val key = draftKey.trim().ifBlank { credentials.value.groqApiKey }
            if (key.isBlank()) {
                showToast("Enter Groq API Key first")
                return@launch
            }
            _isPreviewingVoice.value = true
            val res = app.audioEngine.previewGroqVoice(key, voice)
            _isPreviewingVoice.value = false
            showToast(
                if (res.succeeded) "Groq $voice (${res.latencyMs}ms)"
                else res.errorDetail?.take(55) ?: "Groq preview failed — check Trace"
            )
        }
    }

    fun previewGeminiVoice(draftKey: String, voice: String) {
        viewModelScope.launch {
            val key = draftKey.trim().ifBlank { credentials.value.geminiApiKey }
            if (key.isBlank()) {
                showToast("Enter Gemini API Key first")
                return@launch
            }
            _isPreviewingVoice.value = true
            val res = app.audioEngine.previewGeminiVoice(key, voice)
            _isPreviewingVoice.value = false
            showToast(
                if (res.succeeded) "Gemini $voice (${res.latencyMs}ms)"
                else res.errorDetail?.take(55) ?: "Gemini TTS preview failed — check Trace"
            )
        }
    }

    fun previewSystemVoice() {
        viewModelScope.launch {
            _isPreviewingVoice.value = true
            val res = app.audioEngine.previewSystemVoice()
            _isPreviewingVoice.value = false
            showToast(if (res.succeeded) "System TTS (${res.latencyMs}ms)" else "System TTS unavailable")
        }
    }

    fun clearTrace() = app.trace.clear()

    fun clearTelemetry() {
        viewModelScope.launch {
            dao.clearAll()
            showToast("Telemetry cleared")
        }
    }
}
