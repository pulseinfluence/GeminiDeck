package com.yash.geminideck.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.spotify.android.appremote.api.ConnectionParams
import com.spotify.android.appremote.api.Connector
import com.spotify.android.appremote.api.SpotifyAppRemote
import com.spotify.protocol.types.Image
import com.spotify.protocol.types.Track
import com.yash.geminideck.GeminiDeckApp
import com.yash.geminideck.MainActivity
import com.yash.geminideck.R
import com.yash.geminideck.audio.SpeakReason
import com.yash.geminideck.data.db.DjEventEntity
import com.yash.geminideck.data.model.ChatMessage
import com.yash.geminideck.data.model.DeckPreferences
import com.yash.geminideck.data.model.DeckStatus
import com.yash.geminideck.data.model.DemoCatalog
import com.yash.geminideck.data.model.SpotifyDevice
import com.yash.geminideck.data.model.TraceTone
import com.yash.geminideck.data.model.TrackItem
import com.yash.geminideck.data.remote.SpotifyWebApiClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

data class DeckRuntimeState(
    val ipcConnected: Boolean = false,
    val isPlaying: Boolean = false,
    val isSpeaking: Boolean = false,
    val isDucked: Boolean = false,
    val isScratching: Boolean = false,
    val isCurating: Boolean = false,
    val shuffleEnabled: Boolean = false,
    val currentTrack: TrackItem? = null,
    val progressMs: Long = 0L,
    val durationMs: Long = 0L,
    val queue: List<TrackItem> = emptyList(),
    val queueIndex: Int = -1,
    val playlistTitle: String = "CURATED SETLIST QUEUE",
    val playlistSubtitle: String = "Tracks queued by Gemini AI DJ",
    val devices: List<SpotifyDevice> = emptyList(),
    val selectedDeviceId: String = "",
    val chatMessages: List<ChatMessage> = emptyList(),
    val latestAiLine: String = "Standing by in the booth. What's the sonic brief?",
    val latestMeLine: String = "Tap mic or type a vibe...",
    val bannerError: String? = null
) {
    val deckStatus: DeckStatus
        get() = when {
            isScratching -> DeckStatus.SCRATCHING
            isSpeaking && isDucked -> DeckStatus.DUCKING_DJ
            isSpeaking -> DeckStatus.DJ_SPEAKING
            isPlaying -> DeckStatus.SPINNING
            else -> DeckStatus.STANDBY
        }
}

/**
 * Central coordinator shared across DjMediaService (IPC + Foreground Playback) and MainViewModel.
 */
class DeckController(private val app: GeminiDeckApp) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(DeckRuntimeState())
    val state: StateFlow<DeckRuntimeState> = _state.asStateFlow()

    @Volatile
    private var appRemote: SpotifyAppRemote? = null

    private var demoTickerJob: Job? = null
    @Volatile
    private var trackStartedAtMs: Long = 0L
    @Volatile
    private var lastTtsProvider: String = "groq"
    @Volatile
    private var lastTtsLatencyMs: Long = 0L
    private var tracksSinceLastSegue: Int = 0
    private var nextSegueThreshold: Int = Random.nextInt(4, 6) // 4..5 natural track changes
    @Volatile
    private var manualActionAtMs: Long = 0L
    @Volatile
    private var extendingQueue: Boolean = false
    private var chatSeq = 1L

    init {
        val (_, daypart) = app.gemini.getDaypartContext()
        val greeting = "Booth live for this ${daypart.lowercase()} run. Drop a genre, producer, or mood."
        appendChat("AI", greeting)
    }

    fun startService(context: Context) {
        val intent = Intent(context, DjMediaService::class.java)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }.onFailure { err ->
            app.trace.log("SERVICE", "Foreground start deferred: ${err.message}", TraceTone.WARN)
        }
    }

    fun connectSpotifyAppRemote(context: Context) {
        scope.launch {
            val prefs = app.vault.getPreferences()
            if (prefs.demoMode) {
                startDemoIfEmpty()
                return@launch
            }
            val clientId = app.vault.getCredentials().spotifyClientId.trim()
            if (clientId.isBlank()) {
                app.trace.log("SPOTIFY_IPC", "Client ID missing — open Vault to configure.", TraceTone.WARN)
                return@launch
            }

            SpotifyAppRemote.disconnect(appRemote)
            appRemote = null

            val params = ConnectionParams.Builder(clientId)
                .setRedirectUri(SpotifyWebApiClient.REDIRECT_URI)
                .showAuthView(true)
                .build()

            app.trace.log("SPOTIFY_IPC", "Connecting to local Spotify App Remote...", TraceTone.INFO)
            SpotifyAppRemote.connect(context, params, object : Connector.ConnectionListener {
                override fun onConnected(remote: SpotifyAppRemote) {
                    appRemote = remote
                    _state.update { it.copy(ipcConnected = true, bannerError = null) }
                    app.trace.log("SPOTIFY_IPC", "Connected via IPC! Subscribing to PlayerState.", TraceTone.SUCCESS)

                    remote.playerApi.subscribeToPlayerState().setEventCallback { playerState ->
                        onIpcTrackUpdate(
                            track = playerState.track,
                            isPaused = playerState.isPaused,
                            playbackPosition = playerState.playbackPosition
                        )
                    }.setErrorCallback { err ->
                        app.trace.log("SPOTIFY_IPC", "PlayerState error: ${err.message}", TraceTone.ERROR)
                    }
                }

                override fun onFailure(error: Throwable) {
                    appRemote = null
                    _state.update { it.copy(ipcConnected = false) }
                    app.trace.log("SPOTIFY_IPC", error.message ?: "Connect failed", TraceTone.WARN)
                }
            })
        }
    }

    fun disconnectAppRemote() {
        SpotifyAppRemote.disconnect(appRemote)
        appRemote = null
        _state.update { it.copy(ipcConnected = false) }
    }

    private fun onIpcTrackUpdate(track: Track?, isPaused: Boolean, playbackPosition: Long) {
        if (track == null) return
        val current = _state.value.currentTrack
        val sameTrack = current?.uri == track.uri

        if (sameTrack) {
            if (!_state.value.isScratching) {
                _state.update {
                    it.copy(
                        isPlaying = !isPaused,
                        progressMs = playbackPosition,
                        durationMs = if (track.duration > 0L) track.duration else it.durationMs
                    )
                }
            }
            return
        }

        // Natural or manual track transition -> log Room telemetry for previous track!
        val prevTrack = current
        if (prevTrack != null && trackStartedAtMs > 0L) {
            logTrackTelemetry(prevTrack, System.currentTimeMillis() - trackStartedAtMs)
        }
        trackStartedAtMs = System.currentTimeMillis()

        val artistNames = track.artists?.mapNotNull { it.name }?.joinToString(", ")
            ?.takeIf { it.isNotBlank() } ?: track.artist?.name.orEmpty()
        val existingCover = _state.value.queue.firstOrNull { it.uri == track.uri }?.coverUrl.orEmpty()
        val nextItem = TrackItem(
            uri = track.uri,
            name = track.name ?: "Unknown Track",
            artist = artistNames,
            coverUrl = existingCover,
            durationMs = track.duration.takeIf { it > 0L } ?: 200_000L
        )

        val matchedIdx = _state.value.queue.indexOfFirst { it.uri == nextItem.uri }
        _state.update {
            it.copy(
                currentTrack = nextItem,
                isPlaying = !isPaused,
                progressMs = playbackPosition,
                durationMs = nextItem.durationMs,
                queueIndex = if (matchedIdx >= 0) matchedIdx else it.queueIndex
            )
        }

        // Fetch crisp bitmap artwork from Spotify App Remote ImagesApi & extract LED palette
        appRemote?.imagesApi?.getImage(track.imageUri, Image.Dimension.LARGE)?.setResultCallback { bmp ->
            if (bmp != null) {
                val (p, s, a) = extractPaletteFromBitmap(bmp)
                _state.update { st ->
                    if (st.currentTrack?.uri == nextItem.uri) {
                        st.copy(
                            currentTrack = st.currentTrack.copy(
                                artworkBitmap = bmp,
                                palettePrimary = p,
                                paletteSecondary = s,
                                paletteAccent = a
                            )
                        )
                    } else st
                }
            }
        }

        // Proactive 4-track queue extension when queueIndex >= queue.size - 2
        if (matchedIdx >= 0 && matchedIdx >= _state.value.queue.size - 2) {
            proactivelyExtendQueue(nextItem)
        }

        // Natural track change radio segue every 4-5 songs
        val recentlyManual = System.currentTimeMillis() - manualActionAtMs < 7_000L
        if (prevTrack != null && !isPaused && !recentlyManual) {
            handleNaturalTrackChangeSegue(prevTrack, nextItem)
        }
    }

    private fun handleNaturalTrackChangeSegue(prevTrack: TrackItem, nextTrack: TrackItem) {
        scope.launch {
            val prefs = app.vault.getPreferences()
            if (!prefs.radioSegueEnabled || prefs.voiceMuted || _state.value.isSpeaking) return@launch
            tracksSinceLastSegue += 1
            if (tracksSinceLastSegue < nextSegueThreshold) {
                app.trace.log(
                    "RADIO",
                    "Track transition ($tracksSinceLastSegue/$nextSegueThreshold before next RJ break)",
                    TraceTone.INFO
                )
                return@launch
            }
            tracksSinceLastSegue = 0
            nextSegueThreshold = Random.nextInt(4, 6)

            val creds = app.vault.getCredentials()
            val script = if (creds.geminiApiKey.isNotBlank() && !prefs.demoMode) {
                runCatching {
                    app.gemini.generateRadioSegue(
                        apiKey = creds.geminiApiKey,
                        primaryModel = prefs.primaryGeminiModel,
                        prevTrack = prevTrack,
                        nextTrack = nextTrack
                    )
                }.getOrElse {
                    "Off ${prevTrack.name} straight into ${nextTrack.artist} with ${nextTrack.name}."
                }
            } else {
                "Off ${prevTrack.name} into ${nextTrack.artist}'s ${nextTrack.name}. Locked in the pocket."
            }
            speakAndLog(script, SpeakReason.RADIO_SEGUE, prefs)
        }
    }

    private fun proactivelyExtendQueue(currentTrack: TrackItem) {
        if (extendingQueue) return
        scope.launch {
            val prefs = app.vault.getPreferences()
            val creds = app.vault.getCredentials()
            if (!prefs.radioSegueEnabled) return@launch
            if (!prefs.demoMode && (creds.geminiApiKey.isBlank() || !creds.hasSpotifyToken)) return@launch

            extendingQueue = true
            app.trace.log("QUEUE", "queueIndex >= size-2 — extending +4 tracks proactively...", TraceTone.INFO)
            try {
                val addedTracks = if (prefs.demoMode) {
                    DemoCatalog.tracks.shuffled().take(4)
                } else {
                    val taste = app.spotifyWeb.getTasteSummaryCached()
                    val recentNames = _state.value.queue.takeLast(5).map { "${it.name} - ${it.artist}" }
                    val queries = app.gemini.generateContinuationQueries(
                        apiKey = creds.geminiApiKey,
                        primaryModel = prefs.primaryGeminiModel,
                        currentTrack = currentTrack,
                        recentTrackNames = recentNames,
                        tasteSummary = taste
                    )
                    queries.map { q ->
                        async(Dispatchers.IO) { runCatching { app.spotifyWeb.searchTrack(q) }.getOrNull() }
                    }.awaitAll().filterNotNull()
                }

                if (addedTracks.isNotEmpty()) {
                    _state.update { it.copy(queue = it.queue + addedTracks) }
                    if (!prefs.demoMode) {
                        val devId = _state.value.selectedDeviceId.takeIf { it.isNotBlank() }
                        for (track in addedTracks) {
                            runCatching { app.spotifyWeb.pushTrackToQueue(track.uri, devId) }
                        }
                        runCatching { app.spotifyWeb.appendToLivePlaylist(addedTracks.map { it.uri }) }
                    }
                    app.trace.log("QUEUE", "Pushed +${addedTracks.size} continuing tracks via /me/player/queue.", TraceTone.SUCCESS)
                }
            } catch (e: Exception) {
                app.trace.log("QUEUE_ERR", e.message ?: "Queue extension failed", TraceTone.WARN)
            } finally {
                extendingQueue = false
            }
        }
    }

    fun submitUserPrompt(rawPrompt: String) {
        val prompt = rawPrompt.trim()
        if (prompt.isBlank()) return
        scope.launch {
            val prefs = app.vault.getPreferences()
            val creds = app.vault.getCredentials()

            appendChat("me", prompt)
            _state.update { it.copy(isCurating = true, bannerError = null) }
            app.trace.log("USER", prompt, TraceTone.INFO)

            try {
                if (prefs.demoMode) {
                    val picked = DemoCatalog.tracks.shuffled().take(4)
                    val ratio = prefs.discoveryRatio
                    val intro = "Locking ${100 - ratio}% familiar / $ratio% discovery for \"$prompt\". Starting with ${picked.first().name}."
                    _state.update {
                        it.copy(
                            queue = picked,
                            queueIndex = 0,
                            playlistTitle = "DEMO SET // ${prompt.take(18).uppercase()}",
                            playlistSubtitle = "${picked.size} tracks • Demo Mode",
                            isCurating = false
                        )
                    }
                    loadDemoTrack(picked.first(), autoPlay = true)
                    speakAndLog(intro, SpeakReason.DIRECT_PROMPT, prefs)
                    return@launch
                }

                if (creds.geminiApiKey.isBlank()) {
                    _state.update { it.copy(isCurating = false, bannerError = "Add your Gemini API Key in Settings Vault.") }
                    return@launch
                }
                if (!creds.hasSpotifyToken) {
                    _state.update { it.copy(isCurating = false, bannerError = "Connect Spotify OAuth or enable Demo Mode.") }
                    return@launch
                }

                val taste = app.spotifyWeb.getTasteSummaryCached()
                val recentEvents = app.database.djEventDao().getRecentSnapshot()
                val earlySkips = recentEvents.filter { it.skippedEarly }.map { it.artist }.distinct().take(4).joinToString(", ")

                val curation = app.gemini.curateSet(
                    apiKey = creds.geminiApiKey,
                    primaryModel = prefs.primaryGeminiModel,
                    userPrompt = prompt,
                    discoveryPct = prefs.discoveryRatio,
                    nowPlaying = _state.value.currentTrack,
                    tasteSummary = taste,
                    earlySkipHints = earlySkips
                )

                var resolved = curation.queries.map { q ->
                    async(Dispatchers.IO) { runCatching { app.spotifyWeb.searchTrack(q) }.getOrNull() }
                }.awaitAll().filterNotNull()

                if (resolved.isEmpty()) {
                    app.trace.log("SEARCH_FALLBACK", "Search yielded 0 hits — pulling user top tracks.", TraceTone.WARN)
                    resolved = app.spotifyWeb.getTopTracksFallback(4)
                }
                if (resolved.isEmpty()) {
                    throw IllegalStateException("No matching Spotify tracks found.")
                }

                val devId = _state.value.selectedDeviceId.takeIf { it.isNotBlank() }
                manualActionAtMs = System.currentTimeMillis()
                tracksSinceLastSegue = 0
                nextSegueThreshold = Random.nextInt(4, 6)

                _state.update {
                    it.copy(
                        queue = resolved,
                        queueIndex = 0,
                        shuffleEnabled = false,
                        playlistTitle = curation.playlistName.uppercase(),
                        playlistSubtitle = "${resolved.size} tracks • Auto-extends at #3",
                        isCurating = false
                    )
                }

                // Feb 2026 Spotify Web API: force shuffle=false & repeat=off, then /playlists/{id}/items
                app.spotifyWeb.forceLinearPlaybackOrder(devId)
                val uris = resolved.map { it.uri }
                val contextUri = runCatching {
                    app.spotifyWeb.replaceOrCreateLiveSetPlaylist(curation.playlistName, uris)
                }.getOrNull()

                val remote = appRemote
                if (contextUri != null) {
                    runCatching { app.spotifyWeb.playContext(contextUri, devId) }
                        .onFailure {
                            if (remote != null && remote.isConnected) {
                                remote.playerApi.play(contextUri)
                            } else {
                                app.spotifyWeb.playUris(uris, devId)
                            }
                        }
                } else {
                    if (remote != null && remote.isConnected) {
                        remote.playerApi.play(uris.first())
                        uris.drop(1).forEach { remote.playerApi.queue(it) }
                    } else {
                        app.spotifyWeb.playUris(uris, devId)
                    }
                }

                // Immediate optimistic deck display (App Remote IPC PlayerState confirms & fetches artwork)
                trackStartedAtMs = System.currentTimeMillis()
                _state.update {
                    it.copy(
                        currentTrack = resolved.first(),
                        isPlaying = true,
                        progressMs = 0L,
                        durationMs = resolved.first().durationMs
                    )
                }
                speakAndLog(curation.djIntro, SpeakReason.DIRECT_PROMPT, prefs)
            } catch (e: Exception) {
                val msg = e.message ?: "Curation failed"
                app.trace.log("CURATION_ERR", msg, TraceTone.ERROR)
                _state.update { it.copy(isCurating = false, bannerError = msg) }
            }
        }
    }

    private fun speakAndLog(script: String, reason: SpeakReason, prefs: DeckPreferences) {
        scope.launch {
            appendChat("AI", script)
            if (prefs.voiceMuted) return@launch
            val creds = app.vault.getCredentials()
            val res = app.audioEngine.speakWithDucking(
                script = script,
                reason = reason,
                groqApiKey = creds.groqApiKey,
                groqVoice = prefs.groqVoice,
                geminiApiKey = creds.geminiApiKey,
                geminiVoice = prefs.geminiVoice
            ) { speaking, ducked ->
                _state.update { it.copy(isSpeaking = speaking, isDucked = ducked) }
            }
            lastTtsProvider = res.provider
            lastTtsLatencyMs = res.latencyMs
        }
    }

    private fun logTrackTelemetry(track: TrackItem, listenedMs: Long) {
        val safeListened = listenedMs.coerceAtLeast(0L)
        val skippedEarly = safeListened in 1_000L..29_999L
        scope.launch(Dispatchers.IO) {
            app.database.djEventDao().insertEvent(
                DjEventEntity(
                    timestampMs = System.currentTimeMillis(),
                    trackUri = track.uri,
                    artist = track.artist.ifBlank { track.name },
                    listenedMs = safeListened,
                    skippedEarly = skippedEarly,
                    ttsProvider = lastTtsProvider,
                    ttsLatencyMs = lastTtsLatencyMs
                )
            )
            app.trace.log(
                "ROOM",
                "Logged ${track.name} (${safeListened / 1000}s, earlySkip=$skippedEarly, tts=$lastTtsProvider)",
                TraceTone.INFO
            )
        }
    }

    fun togglePlayPause() {
        scope.launch {
            val prefs = app.vault.getPreferences()
            if (prefs.demoMode) {
                if (_state.value.currentTrack == null) {
                    startDemoIfEmpty(autoPlay = true)
                } else {
                    val nextPlay = !_state.value.isPlaying
                    _state.update { it.copy(isPlaying = nextPlay) }
                    if (nextPlay) startDemoTicker() else demoTickerJob?.cancel()
                }
                return@launch
            }
            manualActionAtMs = System.currentTimeMillis()
            val remote = appRemote
            if (remote != null && remote.isConnected) {
                if (_state.value.isPlaying) remote.playerApi.pause() else remote.playerApi.resume()
            } else {
                val devId = _state.value.selectedDeviceId.takeIf { it.isNotBlank() }
                runCatching {
                    if (_state.value.isPlaying) app.spotifyWeb.pause(devId) else app.spotifyWeb.resume(devId)
                    _state.update { it.copy(isPlaying = !it.isPlaying) }
                }.onFailure { err -> _state.update { it.copy(bannerError = err.message) } }
            }
        }
    }

    fun skipNext() {
        scope.launch {
            val prefs = app.vault.getPreferences()
            if (prefs.demoMode) {
                stepDemoQueue(1)
                return@launch
            }
            manualActionAtMs = System.currentTimeMillis()
            val remote = appRemote
            if (remote != null && remote.isConnected) {
                remote.playerApi.skipNext()
            } else {
                val devId = _state.value.selectedDeviceId.takeIf { it.isNotBlank() }
                runCatching { app.spotifyWeb.next(devId) }
                    .onFailure { err -> _state.update { it.copy(bannerError = err.message) } }
            }
        }
    }

    fun skipPrevious() {
        scope.launch {
            val prefs = app.vault.getPreferences()
            if (prefs.demoMode) {
                stepDemoQueue(-1)
                return@launch
            }
            manualActionAtMs = System.currentTimeMillis()
            val remote = appRemote
            if (remote != null && remote.isConnected) {
                remote.playerApi.skipPrevious()
            } else {
                val devId = _state.value.selectedDeviceId.takeIf { it.isNotBlank() }
                runCatching { app.spotifyWeb.previous(devId) }
                    .onFailure { err -> _state.update { it.copy(bannerError = err.message) } }
            }
        }
    }

    fun toggleShuffle() {
        scope.launch {
            val next = !_state.value.shuffleEnabled
            _state.update { it.copy(shuffleEnabled = next) }
            val prefs = app.vault.getPreferences()
            if (prefs.demoMode) return@launch
            val remote = appRemote
            if (remote != null && remote.isConnected) {
                remote.playerApi.setShuffle(next)
            } else {
                val devId = _state.value.selectedDeviceId.takeIf { it.isNotBlank() }
                runCatching { app.spotifyWeb.setShuffle(next, devId) }
            }
        }
    }

    fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceIn(0L, max(1L, _state.value.durationMs))
        _state.update { it.copy(progressMs = clamped) }
        scope.launch {
            val prefs = app.vault.getPreferences()
            if (prefs.demoMode) return@launch
            val remote = appRemote
            if (remote != null && remote.isConnected) {
                remote.playerApi.seekTo(clamped)
            } else {
                val devId = _state.value.selectedDeviceId.takeIf { it.isNotBlank() }
                runCatching { app.spotifyWeb.seek(clamped, devId) }
            }
        }
    }

    fun setScratching(scratching: Boolean, scratchDeltaRad: Float = 0f, seekDeltaMs: Long = 0L) {
        _state.update { st ->
            val updatedPos = if (st.durationMs > 0L && seekDeltaMs != 0L) {
                (st.progressMs + seekDeltaMs).coerceIn(0L, st.durationMs)
            } else st.progressMs
            st.copy(isScratching = scratching, progressMs = updatedPos)
        }
        if (scratching && scratchDeltaRad != 0f) {
            scope.launch {
                if (app.vault.getPreferences().scratchFxEnabled) {
                    app.audioEngine.playScratchBurst(scratchDeltaRad)
                }
            }
        } else if (!scratching) {
            seekTo(_state.value.progressMs)
        }
    }

    fun playQueueIndex(index: Int) {
        val track = _state.value.queue.getOrNull(index) ?: return
        scope.launch {
            val prefs = app.vault.getPreferences()
            _state.update { it.copy(queueIndex = index) }
            if (prefs.demoMode) {
                loadDemoTrack(track, autoPlay = true)
                return@launch
            }
            manualActionAtMs = System.currentTimeMillis()
            val remote = appRemote
            if (remote != null && remote.isConnected) {
                remote.playerApi.play(track.uri)
            } else {
                val devId = _state.value.selectedDeviceId.takeIf { it.isNotBlank() }
                runCatching { app.spotifyWeb.playUris(listOf(track.uri), devId) }
            }
        }
    }

    fun pushQueueItem(index: Int) {
        val track = _state.value.queue.getOrNull(index) ?: return
        scope.launch {
            val prefs = app.vault.getPreferences()
            if (prefs.demoMode) {
                app.trace.log("QUEUE", "Queued ${track.name} (Demo)", TraceTone.SUCCESS)
                return@launch
            }
            val remote = appRemote
            if (remote != null && remote.isConnected) {
                remote.playerApi.queue(track.uri)
                app.trace.log("QUEUE", "Queued ${track.name} via App Remote.", TraceTone.SUCCESS)
            } else {
                val devId = _state.value.selectedDeviceId.takeIf { it.isNotBlank() }
                runCatching { app.spotifyWeb.pushTrackToQueue(track.uri, devId) }
                    .onSuccess { app.trace.log("QUEUE", "Queued ${track.name} via Web API.", TraceTone.SUCCESS) }
                    .onFailure { e -> _state.update { it.copy(bannerError = e.message) } }
            }
        }
    }

    fun refreshDevices() {
        scope.launch {
            val prefs = app.vault.getPreferences()
            if (prefs.demoMode) {
                _state.update {
                    it.copy(
                        devices = listOf(SpotifyDevice("demo", "GEMINI DECK Virtual Turntable", "Phone", true, 80, true)),
                        selectedDeviceId = "demo"
                    )
                }
                return@launch
            }
            runCatching { app.spotifyWeb.getDevices() }
                .onSuccess { list ->
                    val activeId = list.firstOrNull { it.isActive }?.id ?: list.firstOrNull()?.id.orEmpty()
                    _state.update { it.copy(devices = list, selectedDeviceId = activeId) }
                }
        }
    }

    fun selectDevice(id: String) {
        _state.update { it.copy(selectedDeviceId = id) }
    }

    fun startDemoIfEmpty(autoPlay: Boolean = false) {
        if (_state.value.queue.isEmpty()) {
            _state.update {
                it.copy(
                    queue = DemoCatalog.tracks,
                    queueIndex = 0,
                    playlistTitle = "DEMO SETLIST",
                    playlistSubtitle = "Simulated turntable & AI DJ booth"
                )
            }
        }
        if (_state.value.currentTrack == null) {
            loadDemoTrack(_state.value.queue.first(), autoPlay)
        }
    }

    private fun loadDemoTrack(track: TrackItem, autoPlay: Boolean) {
        val prev = _state.value.currentTrack
        if (prev != null && trackStartedAtMs > 0L) {
            logTrackTelemetry(prev, System.currentTimeMillis() - trackStartedAtMs)
        }
        trackStartedAtMs = System.currentTimeMillis()
        _state.update {
            it.copy(
                currentTrack = track,
                isPlaying = autoPlay,
                progressMs = 0L,
                durationMs = track.durationMs
            )
        }
        if (autoPlay) startDemoTicker() else demoTickerJob?.cancel()
    }

    private fun startDemoTicker() {
        demoTickerJob?.cancel()
        demoTickerJob = scope.launch {
            while (isActive) {
                delay(250L)
                val st = _state.value
                if (!st.isPlaying || st.isScratching || st.durationMs <= 0L) continue
                val nextPos = st.progressMs + 250L
                if (nextPos >= st.durationMs) {
                    stepDemoQueue(1)
                } else {
                    _state.update { it.copy(progressMs = nextPos) }
                }
            }
        }
    }

    private fun stepDemoQueue(delta: Int) {
        val q = _state.value.queue.ifEmpty { DemoCatalog.tracks }
        val prev = _state.value.currentTrack
        val nextIdx = ((_state.value.queueIndex.coerceAtLeast(0)) + delta + q.size) % q.size
        val nextTrack = q[nextIdx]
        _state.update { it.copy(queue = q, queueIndex = nextIdx) }
        loadDemoTrack(nextTrack, autoPlay = true)

        if (nextIdx >= q.size - 2) proactivelyExtendQueue(nextTrack)
        if (prev != null && delta != 0) handleNaturalTrackChangeSegue(prev, nextTrack)
    }

    fun dismissBanner() {
        _state.update { it.copy(bannerError = null) }
    }

    fun showError(message: String) {
        _state.update { it.copy(bannerError = message) }
    }

    private fun appendChat(role: String, text: String) {
        val msg = ChatMessage(id = chatSeq++, role = role, text = text)
        _state.update { st ->
            st.copy(
                chatMessages = (st.chatMessages + msg).takeLast(80),
                latestAiLine = if (role == "AI") text else st.latestAiLine,
                latestMeLine = if (role == "me") text else st.latestMeLine
            )
        }
    }

    private fun extractPaletteFromBitmap(bitmap: Bitmap): Triple<Long, Long, Long> {
        var scaled: Bitmap? = null
        return try {
            scaled = Bitmap.createScaledBitmap(bitmap, 24, 24, true)
            var bestR = 29
            var bestG = 185
            var bestB = 84
            var maxSat = -1f
            for (y in 0 until 24 step 2) {
                for (x in 0 until 24 step 2) {
                    val px = scaled.getPixel(x, y)
                    val r = AndroidColor.red(px)
                    val g = AndroidColor.green(px)
                    val b = AndroidColor.blue(px)
                    val mx = maxOf(r, g, b)
                    val mn = minOf(r, g, b)
                    val sat = if (mx == 0) 0f else (mx - mn).toFloat() / mx
                    if (sat > maxSat && mx > 68) {
                        maxSat = sat
                        bestR = r; bestG = g; bestB = b
                    }
                }
            }
            val primary = (0xFFL shl 24) or (bestR.toLong() shl 16) or (bestG.toLong() shl 8) or bestB.toLong()
            val secR = max(20, bestR - 45)
            val secG = max(20, bestG - 45)
            val secB = max(20, bestB - 45)
            val secondary = (0xFFL shl 24) or (secR.toLong() shl 16) or (secG.toLong() shl 8) or secB.toLong()
            val accR = min(255, bestR + 40)
            val accG = min(255, bestG + 40)
            val accB = min(255, bestB + 40)
            val accent = (0xFFL shl 24) or (accR.toLong() shl 16) or (accG.toLong() shl 8) or accB.toLong()
            Triple(primary, secondary, accent)
        } catch (_: Exception) {
            Triple(0xFF1DB954L, 0xFF115E59L, 0xFF22D3EEL)
        } finally {
            if (scaled != null && scaled !== bitmap) {
                scaled.recycle()
            }
        }
    }

    fun release() {
        demoTickerJob?.cancel()
        disconnectAppRemote()
        scope.cancel()
    }
}

class DjMediaService : Service() {

    companion object {
        private const val CHANNEL_ID = "geminideck_playback"
        private const val NOTIF_ID = 2026
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        val app = application as GeminiDeckApp
        val notification = buildNotification("Standing by in the booth", "GEMINI DECK")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIF_ID, notification)
        }

        app.controller.connectSpotifyAppRemote(this)

        serviceScope.launch {
            app.controller.state
                .map { st ->
                    Triple(
                        st.currentTrack?.name ?: "GEMINI DECK",
                        st.currentTrack?.artist.orEmpty(),
                        st.deckStatus.badgeText
                    )
                }
                .distinctUntilChanged()
                .collect { (trackTitle, artist, badge) ->
                    val subtitle = if (artist.isNotBlank()) "$artist • $badge" else "AI DJ • $badge"
                    runCatching {
                        val mgr = getSystemService(NotificationManager::class.java)
                        mgr?.notify(NOTIF_ID, buildNotification(subtitle, trackTitle))
                    }
                }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        serviceScope.cancel()
        (application as GeminiDeckApp).controller.disconnectAppRemote()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.dj_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.dj_channel_description)
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(text: String, title: String): Notification {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_dj_vinyl)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(pi)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
    }
}
