package com.yash.geminideck.ui

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.yash.geminideck.data.db.DjEventEntity
import com.yash.geminideck.data.model.ChatMessage
import com.yash.geminideck.data.model.DeckPreferences
import com.yash.geminideck.data.model.TrackItem
import com.yash.geminideck.data.model.VaultCredentials
import com.yash.geminideck.data.vault.SecureKeyVault
import com.yash.geminideck.service.DeckRuntimeState
import com.yash.geminideck.ui.components.ConnectDevicesSheet
import com.yash.geminideck.ui.components.QueueSheet
import com.yash.geminideck.ui.components.SettingsVaultSheet
import com.yash.geminideck.ui.components.TurntableCanvas
import com.yash.geminideck.ui.theme.DeckColors
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.abs

@Composable
fun DeckScreen(
    viewModel: MainViewModel,
    onMicPress: () -> Unit,
    onStartSpotifyLogin: () -> Unit
) {
    val runtime by viewModel.runtimeState.collectAsState()
    val credentials by viewModel.credentials.collectAsState()
    val preferences by viewModel.preferences.collectAsState()
    val traceEntries by viewModel.traceEntries.collectAsState()
    val recentTelemetry by viewModel.recentTelemetry.collectAsState()
    val totalTelemetry by viewModel.totalTelemetryCount.collectAsState()
    val earlySkipCount by viewModel.earlySkipCount.collectAsState()
    val avgTtsLatency by viewModel.avgTtsLatencyMs.collectAsState()
    val isListeningMic by viewModel.isListeningMic.collectAsState()
    val isPreviewingVoice by viewModel.isPreviewingVoice.collectAsState()
    val toastMessage by viewModel.toastMessage.collectAsState()

    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 4 })
    val snackbarHostState = remember { SnackbarHostState() }

    var showConnectSheet by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var directDraft by remember { mutableStateOf("") }
    var sessionDraft by remember { mutableStateOf("") }

    // Haptic detent on pager switches
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }
            .distinctUntilChanged()
            .collect {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
    }

    LaunchedEffect(toastMessage) {
        val msg = toastMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearToast()
    }

    BackHandler(enabled = showConnectSheet || showSettingsSheet || showQueueSheet) {
        showConnectSheet = false
        showSettingsSheet = false
        showQueueSheet = false
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .background(DeckColors.ObsidianBg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
        containerColor = DeckColors.ObsidianBg,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            DeckTopBar(
                runtime = runtime,
                credentials = credentials,
                preferences = preferences,
                onOpenConnect = { showConnectSheet = true },
                onOpenSettings = { showSettingsSheet = true }
            )
        },
        bottomBar = {
            PersistentMiniPlayer(
                runtime = runtime,
                onOpenTurntable = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    scope.launch {
                        pagerState.animateScrollToPage(if (pagerState.currentPage == 2) 0 else 2)
                    }
                },
                onPrevious = viewModel::skipPrevious,
                onPlayPause = viewModel::togglePlayPause,
                onNext = viewModel::skipNext,
                onOpenQueue = { showQueueSheet = true },
                onToggleShuffle = viewModel::toggleShuffle
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            runtime.bannerError?.let { errorMsg ->
                ErrorBanner(message = errorMsg, onDismiss = viewModel::dismissBanner)
            }

            // Main Matte Hardware Chassis Card with 4-page HorizontalPager
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(DeckColors.MatteSlatePanel)
                    .border(1.dp, DeckColors.HairlineBorder, RoundedCornerShape(22.dp))
                    .padding(16.dp)
            ) {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize()
                ) { page ->
                    when (page) {
                        0 -> DirectControlPage(
                            runtime = runtime,
                            preferences = preferences,
                            isListeningMic = isListeningMic,
                            draftText = directDraft,
                            onDraftChange = { directDraft = it },
                            onOpenFullChat = { scope.launch { pagerState.animateScrollToPage(1) } },
                            onMicClick = onMicPress,
                            onToggleMute = viewModel::toggleVoiceMuted,
                            onSendPrompt = {
                                viewModel.submitPrompt(directDraft)
                                directDraft = ""
                            }
                        )

                        1 -> CuratedSessionPage(
                            runtime = runtime,
                            preferences = preferences,
                            isListeningMic = isListeningMic,
                            draftText = sessionDraft,
                            onDraftChange = { sessionDraft = it },
                            onBackToMic = { scope.launch { pagerState.animateScrollToPage(0) } },
                            onToggleRadio = viewModel::toggleRadioSegue,
                            onSelectGeminiVoice = viewModel::setGeminiVoice,
                            onVibeClick = viewModel::submitPrompt,
                            onRatioChange = viewModel::setDiscoveryRatio,
                            onMicClick = onMicPress,
                            onSendPrompt = {
                                viewModel.submitPrompt(sessionDraft)
                                sessionDraft = ""
                            }
                        )

                        2 -> TurntableDeckPage(
                            runtime = runtime,
                            preferences = preferences,
                            onCycleLed = viewModel::cycleLedMode,
                            onToggleScratchFx = viewModel::toggleScratchFx,
                            onScratchChange = viewModel::setScratching,
                            onSeek = viewModel::seekTo
                        )

                        3 -> SetlistTelemetryPage(
                            runtime = runtime,
                            totalEvents = totalTelemetry,
                            earlySkipCount = earlySkipCount,
                            avgTtsLatencyMs = avgTtsLatency,
                            recentEvents = recentTelemetry,
                            onPlayTrack = viewModel::playQueueIndex,
                            onOpenFullQueue = { showQueueSheet = true },
                            onClearTelemetry = viewModel::clearTelemetry
                        )
                    }
                }
            }

            // 4-Page Hardware Indicator Dots
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val labels = listOf("DIRECT", "SESSION", "DECK", "TELEMETRY")
                labels.forEachIndexed { idx, _ ->
                    val active = pagerState.currentPage == idx
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 4.dp)
                            .height(6.dp)
                            .width(if (active) 22.dp else 6.dp)
                            .clip(CircleShape)
                            .background(if (active) DeckColors.SpotifyEmerald else Color.White.copy(alpha = 0.24f))
                            .clickable {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                scope.launch { pagerState.animateScrollToPage(idx) }
                            }
                    )
                }
            }
        }
    }

    if (showConnectSheet) {
        ConnectDevicesSheet(
            runtime = runtime,
            credentials = credentials,
            preferences = preferences,
            onDismiss = { showConnectSheet = false },
            onToggleDemo = viewModel::setDemoMode,
            onStartSpotifyLogin = onStartSpotifyLogin,
            onDisconnectSpotify = viewModel::disconnectSpotify,
            onReconnectIpc = viewModel::reconnectAppRemote,
            onRefreshDevices = viewModel::refreshDevices,
            onSelectDevice = viewModel::selectDevice
        )
    }

    if (showSettingsSheet) {
        SettingsVaultSheet(
            credentials = credentials,
            preferences = preferences,
            traceEntries = traceEntries,
            isPreviewingVoice = isPreviewingVoice,
            statusMessage = toastMessage ?: traceEntries.lastOrNull()?.let { "[${it.tag}] ${it.message}" },
            onDismiss = { showSettingsSheet = false },
            onSaveCredentials = viewModel::saveVaultCredentials,
            onSelectGeminiVoice = viewModel::setGeminiVoice,
            onSelectGroqVoice = viewModel::setGroqVoice,
            onPreviewGroq = viewModel::previewGroqVoice,
            onPreviewGemini = viewModel::previewGeminiVoice,
            onPreviewSystem = viewModel::previewSystemVoice,
            onClearTrace = viewModel::clearTrace,
            onCopyToast = viewModel::showToast
        )
    }

    if (showQueueSheet) {
        QueueSheet(
            runtime = runtime,
            onDismiss = { showQueueSheet = false },
            onPlayTrack = viewModel::playQueueIndex,
            onQueueTrack = viewModel::pushQueueItem
        )
    }
}

@Composable
private fun DeckTopBar(
    runtime: DeckRuntimeState,
    credentials: VaultCredentials,
    preferences: DeckPreferences,
    onOpenConnect: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val (dotColor, statusLabel) = when {
        preferences.demoMode -> DeckColors.AmberAccent to "DEMO"
        runtime.ipcConnected -> DeckColors.SpotifyEmerald to "IPC LIVE"
        credentials.hasSpotifyToken -> DeckColors.CyanAccent to "OAUTH"
        else -> DeckColors.DangerRed to "OFFLINE"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(DeckColors.ObsidianBg)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "DJ",
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 18.sp,
                letterSpacing = 2.sp,
                color = DeckColors.TextPrimary
            )
            Text(
                text = "GEMINI DECK",
                style = MaterialTheme.typography.labelSmall,
                color = DeckColors.TextMuted
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .height(36.dp)
                    .clip(CircleShape)
                    .background(DeckColors.MatteSlatePanel)
                    .border(1.dp, DeckColors.HairlineBorder, CircleShape)
                    .clickable(onClick = onOpenConnect)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Text(statusLabel, style = MaterialTheme.typography.labelSmall, color = DeckColors.TextPrimary)
            }

            Box {
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(DeckColors.MatteSlatePanel)
                        .border(1.dp, DeckColors.HairlineBorder, CircleShape)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = "Settings Vault",
                        tint = DeckColors.TextPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                if (!credentials.hasRequiredVaultKeys) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(DeckColors.AmberAccent)
                            .border(2.dp, DeckColors.ObsidianBg, CircleShape)
                    )
                }
            }
        }
    }
}

@Composable
private fun ErrorBanner(message: String, onDismiss: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(DeckColors.DangerRed.copy(alpha = 0.14f))
            .border(1.dp, DeckColors.DangerRed.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = Color(0xFFFCA5A5),
            modifier = Modifier.weight(1f).padding(end = 8.dp)
        )
        IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Rounded.Close, contentDescription = "Dismiss", tint = Color(0xFFFCA5A5), modifier = Modifier.size(16.dp))
        }
    }
}

// ============================================================================
// PAGE 0: DIRECT AI CONTROL (1-at-a-time AI / me cards + Large Tactile Mic)
// ============================================================================
@Composable
private fun DirectControlPage(
    runtime: DeckRuntimeState,
    preferences: DeckPreferences,
    isListeningMic: Boolean,
    draftText: String,
    onDraftChange: (String) -> Unit,
    onOpenFullChat: () -> Unit,
    onMicClick: () -> Unit,
    onToggleMute: () -> Unit,
    onSendPrompt: () -> Unit
) {
    val view = LocalView.current
    val micBg by animateColorAsState(
        targetValue = when {
            isListeningMic -> Color(0xFF7F1D1D)
            runtime.isSpeaking -> DeckColors.SpotifyEmerald.copy(alpha = 0.18f)
            else -> DeckColors.RecessedWell
        },
        label = "micBg"
    )
    val micBorder by animateColorAsState(
        targetValue = when {
            isListeningMic -> DeckColors.DangerRed
            runtime.isSpeaking -> DeckColors.SpotifyEmerald
            else -> DeckColors.HairlineStrong
        },
        label = "micBorder"
    )

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // 1-at-a-time side-by-side AI / me cards
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenFullChat),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("AI DIRECT CONTROL", style = MaterialTheme.typography.labelSmall, color = DeckColors.SpotifyEmerald)
                Text("FULL CHAT", style = MaterialTheme.typography.labelSmall)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .height(82.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(DeckColors.RecessedWell)
                        .border(1.dp, DeckColors.HairlineBorder, RoundedCornerShape(14.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("AI", style = MaterialTheme.typography.labelSmall, color = DeckColors.SpotifyEmerald)
                    Text(
                        text = runtime.latestAiLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = DeckColors.TextPrimary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .height(82.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(DeckColors.RecessedWell)
                        .border(1.dp, DeckColors.HairlineBorder, RoundedCornerShape(14.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("me", style = MaterialTheme.typography.labelSmall, color = DeckColors.CyanAccent)
                    Text(
                        text = runtime.latestMeLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = DeckColors.TextSecondary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            HorizontalDivider(color = DeckColors.HairlineBorder)
        }

        // Tactile Mic Trigger
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(96.dp)
                    .clip(CircleShape)
                    .background(micBg)
                    .border(2.dp, micBorder, CircleShape)
                    .clickable {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        onMicClick()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Mic,
                    contentDescription = "Speak with AI DJ",
                    tint = if (isListeningMic) Color(0xFFFECACA) else DeckColors.TextPrimary,
                    modifier = Modifier.size(38.dp)
                )
            }

            Text(
                text = when {
                    isListeningMic -> "Listening to your brief..."
                    runtime.isCurating -> "Curating 4-track set..."
                    runtime.isSpeaking -> "RJ on air"
                    else -> "Speak with the music aura"
                },
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = "Groq Orpheus replies directly • Gemini TTS on 4-5 song segues",
                style = MaterialTheme.typography.bodySmall,
                color = DeckColors.TextMuted
            )
        }

        // Bottom Voice Mute + Direct Prompt Input
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onToggleMute()
                },
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(DeckColors.RecessedWell)
                    .border(1.dp, DeckColors.HairlineBorder, RoundedCornerShape(12.dp))
            ) {
                Icon(
                    imageVector = if (preferences.voiceMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = "Toggle DJ Voice",
                    tint = if (preferences.voiceMuted) DeckColors.TextMuted else DeckColors.SpotifyEmerald
                )
            }

            PromptInputBar(
                value = draftText,
                onValueChange = onDraftChange,
                placeholder = "Ask AI DJ for a 4-track set...",
                onSend = onSendPrompt,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

// ============================================================================
// PAGE 1: CURATED SESSION (Thread, Radio Toggle, Presets, Familiar/Discovery)
// ============================================================================
@Composable
private fun CuratedSessionPage(
    runtime: DeckRuntimeState,
    preferences: DeckPreferences,
    isListeningMic: Boolean,
    draftText: String,
    onDraftChange: (String) -> Unit,
    onBackToMic: () -> Unit,
    onToggleRadio: () -> Unit,
    onSelectGeminiVoice: (String) -> Unit,
    onVibeClick: (String) -> Unit,
    onRatioChange: (Int) -> Unit,
    onMicClick: () -> Unit,
    onSendPrompt: () -> Unit
) {
    val view = LocalView.current
    val listState = rememberLazyListState()
    var voiceMenuOpen by remember { mutableStateOf(false) }
    var sliderPos by remember(preferences.discoveryRatio) { mutableFloatStateOf(preferences.discoveryRatio.toFloat()) }

    LaunchedEffect(runtime.chatMessages.size) {
        if (runtime.chatMessages.isNotEmpty()) {
            listState.animateScrollToItem(runtime.chatMessages.lastIndex)
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Header Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .height(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(DeckColors.RecessedWell)
                        .border(1.dp, DeckColors.HairlineBorder, RoundedCornerShape(8.dp))
                        .clickable {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            onBackToMic()
                        }
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", modifier = Modifier.size(14.dp), tint = DeckColors.TextPrimary)
                        Text("MIC", style = MaterialTheme.typography.labelSmall, color = DeckColors.TextPrimary)
                    }
                }
                Text("CURATED SESSION", style = MaterialTheme.typography.labelMedium, color = DeckColors.SpotifyEmerald)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .height(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (preferences.radioSegueEnabled) DeckColors.SpotifyEmerald.copy(alpha = 0.18f) else DeckColors.RecessedWell)
                        .border(
                            1.dp,
                            if (preferences.radioSegueEnabled) DeckColors.SpotifyEmerald else DeckColors.HairlineBorder,
                            RoundedCornerShape(8.dp)
                        )
                        .clickable {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            onToggleRadio()
                        }
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        if (preferences.radioSegueEnabled) "RADIO ON" else "RADIO OFF",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (preferences.radioSegueEnabled) DeckColors.SpotifyEmerald else DeckColors.TextSecondary
                    )
                }

                Box {
                    Box(
                        modifier = Modifier
                            .height(34.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(DeckColors.RecessedWell)
                            .border(1.dp, DeckColors.HairlineBorder, RoundedCornerShape(8.dp))
                            .clickable { voiceMenuOpen = true }
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(preferences.geminiVoice, style = MaterialTheme.typography.labelSmall, color = DeckColors.TextPrimary)
                    }
                    DropdownMenu(
                        expanded = voiceMenuOpen,
                        onDismissRequest = { voiceMenuOpen = false },
                        containerColor = DeckColors.MatteSlatePanel
                    ) {
                        SecureKeyVault.GEMINI_VOICES.forEach { v ->
                            DropdownMenuItem(
                                text = { Text(v, style = MaterialTheme.typography.labelMedium) },
                                onClick = {
                                    onSelectGeminiVoice(v)
                                    voiceMenuOpen = false
                                }
                            )
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = DeckColors.HairlineBorder)

        // Scrollable AI / me conversation
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(runtime.chatMessages, key = { it.id }) { msg ->
                ChatBubble(msg)
            }
        }

        // 4 Quick-Vibe Presets
        val presets = listOf(
            "My Rotation" to "Curate a 4-track set anchored on my current top rotation",
            "Afterhours" to "Mix a nocturnal synth-driven late night electronic and R&B set",
            "Deep Focus" to "Spin an instrumental ambient and minimal percussive focus set",
            "Crate Dig" to "Surface deep-cut rhythmic tracks and rare grooves matching my taste"
        )
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                presets.take(2).forEach { (label, query) ->
                    VibePresetPill(label, modifier = Modifier.weight(1f)) { onVibeClick(query) }
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                presets.drop(2).forEach { (label, query) ->
                    VibePresetPill(label, modifier = Modifier.weight(1f)) { onVibeClick(query) }
                }
            }
        }

        // Familiar vs Discovery Crossfader
        Column {
            val disc = sliderPos.toInt()
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("FAMILIAR ${100 - disc}%", style = MaterialTheme.typography.labelSmall, color = DeckColors.AmberAccent)
                Text("DISCOVERY $disc%", style = MaterialTheme.typography.labelSmall, color = DeckColors.SpotifyEmerald)
            }
            Slider(
                value = sliderPos,
                onValueChange = { next ->
                    if (abs(next - sliderPos) >= 10f) {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                    sliderPos = next
                },
                onValueChangeFinished = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onRatioChange(sliderPos.toInt())
                },
                valueRange = 0f..100f,
                colors = SliderDefaults.colors(
                    thumbColor = DeckColors.TextPrimary,
                    activeTrackColor = DeckColors.SpotifyEmerald,
                    inactiveTrackColor = DeckColors.RecessedWell
                )
            )
        }

        // Mic + Prompt Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onMicClick()
                },
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (isListeningMic) Color(0xFF7F1D1D) else DeckColors.RecessedWell)
                    .border(
                        1.dp,
                        if (isListeningMic) DeckColors.DangerRed else DeckColors.HairlineBorder,
                        RoundedCornerShape(12.dp)
                    )
            ) {
                Icon(Icons.Rounded.Mic, contentDescription = "Voice Input", tint = DeckColors.SpotifyEmerald)
            }

            PromptInputBar(
                value = draftText,
                onValueChange = onDraftChange,
                placeholder = "Refine set or switch mood...",
                onSend = onSendPrompt,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun ChatBubble(msg: ChatMessage) {
    val isMe = msg.role == "me"
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isMe) Arrangement.End else Arrangement.Start
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.86f)
                .clip(RoundedCornerShape(14.dp))
                .background(if (isMe) Color.White.copy(alpha = 0.08f) else DeckColors.RecessedWell)
                .border(1.dp, DeckColors.HairlineBorder, RoundedCornerShape(14.dp))
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                msg.role,
                style = MaterialTheme.typography.labelSmall,
                color = if (isMe) DeckColors.CyanAccent else DeckColors.SpotifyEmerald
            )
            Text(msg.text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun VibePresetPill(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val view = LocalView.current
    Box(
        modifier = modifier
            .height(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(DeckColors.RecessedWell)
            .border(1.dp, DeckColors.HairlineBorder, RoundedCornerShape(10.dp))
            .clickable {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onClick()
            }
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = DeckColors.TextPrimary, fontWeight = FontWeight.Medium)
    }
}

// ============================================================================
// PAGE 2: TURNTABLE DECK (Compose Canvas Vinyl + LED Ring + Seek Scrubber)
// ============================================================================
@Composable
private fun TurntableDeckPage(
    runtime: DeckRuntimeState,
    preferences: DeckPreferences,
    onCycleLed: () -> Unit,
    onToggleScratchFx: () -> Unit,
    onScratchChange: (Boolean, Float, Long) -> Unit,
    onSeek: (Long) -> Unit
) {
    val view = LocalView.current
    var scrubbing by remember { mutableStateOf(false) }
    var scrubProgress by remember { mutableFloatStateOf(0f) }
    val duration = runtime.durationMs.coerceAtLeast(1L)
    val displayPos = if (scrubbing) (scrubProgress * duration).toLong() else runtime.progressMs

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Hardware Strip
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .height(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(DeckColors.RecessedWell)
                        .border(1.dp, DeckColors.HairlineBorder, RoundedCornerShape(8.dp))
                        .clickable {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            onCycleLed()
                        }
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(preferences.ledMode.label, style = MaterialTheme.typography.labelSmall, color = DeckColors.CyanAccent)
                }

                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(DeckColors.RecessedWell)
                        .border(1.dp, DeckColors.HairlineBorder, RoundedCornerShape(8.dp))
                        .clickable {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            onToggleScratchFx()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (preferences.scratchFxEnabled) Icons.Rounded.MusicNote else Icons.Rounded.GraphicEq,
                        contentDescription = "Scratch Audio FX",
                        tint = if (preferences.scratchFxEnabled) DeckColors.SpotifyEmerald else DeckColors.TextMuted,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(DeckColors.RecessedWell)
                    .border(1.dp, DeckColors.HairlineBorder, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp)
            ) {
                Text(
                    runtime.deckStatus.badgeText,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (runtime.isPlaying || runtime.isSpeaking) DeckColors.SpotifyEmerald else DeckColors.TextSecondary
                )
            }
        }

        // Custom Compose Canvas Turntable
        TurntableCanvas(
            track = runtime.currentTrack,
            isPlaying = runtime.isPlaying,
            isSpeaking = runtime.isSpeaking,
            isScratching = runtime.isScratching,
            ledMode = preferences.ledMode,
            onScratchChange = onScratchChange
        )

        // Seek Scrubber Bar + Timestamps
        Column(modifier = Modifier.fillMaxWidth()) {
            val sliderVal = if (scrubbing) scrubProgress else (runtime.progressMs.toFloat() / duration).coerceIn(0f, 1f)
            Slider(
                value = sliderVal,
                onValueChange = { next ->
                    if (!scrubbing) scrubbing = true
                    if (abs(next - scrubProgress) >= 0.04f) {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                    scrubProgress = next
                },
                onValueChangeFinished = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onSeek((scrubProgress * duration).toLong())
                    scrubbing = false
                },
                colors = SliderDefaults.colors(
                    thumbColor = DeckColors.TextPrimary,
                    activeTrackColor = DeckColors.SpotifyEmerald,
                    inactiveTrackColor = DeckColors.RecessedWell
                )
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(formatTime(displayPos), style = MaterialTheme.typography.labelSmall)
                Text("DRAG VINYL TO SCRATCH", style = MaterialTheme.typography.labelSmall, color = DeckColors.TextMuted)
                Text(formatTime(runtime.durationMs), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

// ============================================================================
// PAGE 3: SETLIST & STAGE 3 ROOM TELEMETRY
// ============================================================================
@Composable
private fun SetlistTelemetryPage(
    runtime: DeckRuntimeState,
    totalEvents: Int,
    earlySkipCount: Int,
    avgTtsLatencyMs: Long,
    recentEvents: List<DjEventEntity>,
    onPlayTrack: (Int) -> Unit,
    onOpenFullQueue: () -> Unit,
    onClearTelemetry: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("SETLIST & ROOM TELEMETRY", style = MaterialTheme.typography.labelMedium, color = DeckColors.SpotifyEmerald)
            Text(
                "FULL QUEUE",
                style = MaterialTheme.typography.labelSmall,
                color = DeckColors.TextPrimary,
                modifier = Modifier.clickable(onClick = onOpenFullQueue)
            )
        }

        // Telemetry Summary Strip (Stage 3 Prep: dj_events)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TelemetryStatBox(label = "EVENTS", value = "$totalEvents", modifier = Modifier.weight(1f))
            TelemetryStatBox(label = "EARLY SKIPS", value = "$earlySkipCount", modifier = Modifier.weight(1f))
            TelemetryStatBox(label = "TTS LATENCY", value = "${avgTtsLatencyMs}ms", modifier = Modifier.weight(1f))
        }

        HorizontalDivider(color = DeckColors.HairlineBorder)

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (runtime.queue.isNotEmpty()) {
                item {
                    Text("ACTIVE QUEUE (${runtime.queue.size})", style = MaterialTheme.typography.labelSmall)
                }
                itemsIndexed(runtime.queue.take(6)) { idx, item ->
                    val current = runtime.currentTrack?.uri == item.uri
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (current) DeckColors.SpotifyEmerald.copy(alpha = 0.14f) else DeckColors.RecessedWell)
                            .border(
                                1.dp,
                                if (current) DeckColors.SpotifyEmerald else DeckColors.HairlineBorder,
                                RoundedCornerShape(10.dp)
                            )
                            .clickable { onPlayTrack(idx) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "${idx + 1}. ${item.name}",
                                style = MaterialTheme.typography.bodySmall,
                                color = DeckColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(item.artist, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (current) {
                            Text("NOW", style = MaterialTheme.typography.labelSmall, color = DeckColors.SpotifyEmerald)
                        }
                    }
                }
            }

            item {
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("RECENT DJ_EVENTS (SQLITE)", style = MaterialTheme.typography.labelSmall)
                    if (recentEvents.isNotEmpty()) {
                        Text(
                            "CLEAR",
                            style = MaterialTheme.typography.labelSmall,
                            color = DeckColors.DangerRed,
                            modifier = Modifier.clickable(onClick = onClearTelemetry)
                        )
                    }
                }
            }

            if (recentEvents.isEmpty()) {
                item {
                    Text(
                        "Listening telemetry logs automatically when tracks change (<30s flags early skip).",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
            } else {
                items(recentEvents.take(8), key = { it.id }) { ev ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(DeckColors.RecessedWell)
                            .border(1.dp, DeckColors.HairlineBorder, RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(ev.artist, style = MaterialTheme.typography.bodySmall, color = DeckColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${ev.listenedMs / 1000}s • tts=${ev.ttsProvider} (${ev.ttsLatencyMs}ms)",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        if (ev.skippedEarly) {
                            Text("SKIP <30S", style = MaterialTheme.typography.labelSmall, color = DeckColors.AmberAccent)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TelemetryStatBox(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(DeckColors.RecessedWell)
            .border(1.dp, DeckColors.HairlineBorder, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = DeckColors.TextMuted)
        Text(value, style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Monospace)
    }
}

// ============================================================================
// PERSISTENT 3-COMPARTMENT BOTTOM MINI-PLAYER
// ============================================================================
@Composable
private fun PersistentMiniPlayer(
    runtime: DeckRuntimeState,
    onOpenTurntable: () -> Unit,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onOpenQueue: () -> Unit,
    onToggleShuffle: () -> Unit
) {
    val view = LocalView.current
    val track = runtime.currentTrack
    val progressRatio = if (runtime.durationMs > 0L) {
        (runtime.progressMs.toFloat() / runtime.durationMs).coerceIn(0f, 1f)
    } else 0f

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(DeckColors.MiniBarSurface)
    ) {
        // 2dp Hairline Live Track Progress
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(Color.White.copy(alpha = 0.08f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(progressRatio)
                    .background(DeckColors.SpotifyEmerald)
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(72.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Compartment 1: Album Art Thumbnail
            Box(
                modifier = Modifier
                    .width(64.dp)
                    .fillMaxHeight()
                    .clickable(onClick = onOpenTurntable),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(DeckColors.ObsidianBg)
                        .border(1.dp, DeckColors.HairlineBorder, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    val bmp = track?.artworkBitmap
                    when {
                        bmp != null -> Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = track.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        !track?.coverUrl.isNullOrBlank() -> AsyncImage(
                            model = track?.coverUrl,
                            contentDescription = track?.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        else -> Icon(Icons.Rounded.Album, contentDescription = null, tint = DeckColors.SpotifyEmerald)
                    }
                }
            }

            VerticalHairline()

            // Compartment 2: Transport + Track Title
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(horizontal = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    IconButton(
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            onPrevious()
                        },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous", tint = DeckColors.TextPrimary)
                    }

                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(DeckColors.TextPrimary)
                            .clickable {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                onPlayPause()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (runtime.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = "Play or Pause",
                            tint = DeckColors.ObsidianBg,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    IconButton(
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            onNext()
                        },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(Icons.Rounded.SkipNext, contentDescription = "Next", tint = DeckColors.TextPrimary)
                    }
                }

                Text(
                    text = track?.name ?: "READY TO SPIN",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                    color = DeckColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = track?.artist ?: "Speak to AI DJ",
                    style = MaterialTheme.typography.labelSmall,
                    color = DeckColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            VerticalHairline()

            // Compartment 3: Queue + Shuffle
            Row(
                modifier = Modifier
                    .width(86.dp)
                    .fillMaxHeight()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                Box {
                    IconButton(onClick = onOpenQueue, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = "Open Queue", tint = DeckColors.TextPrimary, modifier = Modifier.size(20.dp))
                    }
                    if (runtime.queue.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 4.dp, end = 4.dp)
                                .size(15.dp)
                                .clip(CircleShape)
                                .background(DeckColors.SpotifyEmerald),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${runtime.queue.size}",
                                fontSize = 8.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = DeckColors.ObsidianBg
                            )
                        }
                    }
                }

                IconButton(
                    onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        onToggleShuffle()
                    },
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shuffle,
                        contentDescription = "Toggle Shuffle",
                        tint = if (runtime.shuffleEnabled) DeckColors.SpotifyEmerald else DeckColors.TextMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun VerticalHairline() {
    Box(
        modifier = Modifier
            .width(1.dp)
            .fillMaxHeight()
            .background(DeckColors.HairlineBorder)
    )
}

@Composable
private fun PromptInputBar(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    onSend: () -> Unit,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    val keyboard = LocalSoftwareKeyboardController.current
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        placeholder = { Text(placeholder, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
        keyboardActions = KeyboardActions(onSend = {
            if (value.isNotBlank()) {
                keyboard?.hide()
                onSend()
            }
        }),
        trailingIcon = {
            Box(
                modifier = Modifier
                    .padding(end = 4.dp)
                    .size(34.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(DeckColors.SpotifyEmerald)
                    .clickable {
                        if (value.isNotBlank()) {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            keyboard?.hide()
                            onSend()
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Send,
                    contentDescription = "Send Prompt",
                    tint = DeckColors.ObsidianBg,
                    modifier = Modifier.size(16.dp)
                )
            }
        },
        modifier = modifier.height(50.dp),
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = DeckColors.RecessedWell,
            unfocusedContainerColor = DeckColors.RecessedWell,
            focusedBorderColor = DeckColors.SpotifyEmerald,
            unfocusedBorderColor = DeckColors.HairlineBorder,
            focusedTextColor = DeckColors.TextPrimary,
            unfocusedTextColor = DeckColors.TextPrimary
        )
    )
}

private fun formatTime(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val totalSec = ms / 1000L
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return "$min:${if (sec < 10L) "0" else ""}$sec"
}
