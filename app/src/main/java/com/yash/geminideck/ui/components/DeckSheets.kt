package com.yash.geminideck.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.yash.geminideck.data.model.DeckPreferences
import com.yash.geminideck.data.model.TraceEntry
import com.yash.geminideck.data.model.TraceTone
import com.yash.geminideck.data.model.VaultCredentials
import com.yash.geminideck.data.remote.SpotifyWebApiClient
import com.yash.geminideck.data.vault.SecureKeyVault
import com.yash.geminideck.service.DeckRuntimeState
import com.yash.geminideck.ui.theme.DeckColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectDevicesSheet(
    runtime: DeckRuntimeState,
    credentials: VaultCredentials,
    preferences: DeckPreferences,
    onDismiss: () -> Unit,
    onToggleDemo: (Boolean) -> Unit,
    onStartSpotifyLogin: () -> Unit,
    onDisconnectSpotify: () -> Unit,
    onReconnectIpc: () -> Unit,
    onRefreshDevices: () -> Unit,
    onSelectDevice: (String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    val view = LocalView.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = DeckColors.MatteSlatePanel,
        contentColor = DeckColors.TextPrimary,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SheetHeader(title = "SPOTIFY CONNECT & IPC", onDismiss = onDismiss)

            // Demo mode card
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(DeckColors.RecessedWell)
                    .border(1.dp, DeckColors.HairlineBorder, RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Demo Simulation Mode", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Preview AI curation, vinyl scratch & LED sync offline",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Switch(
                    checked = preferences.demoMode,
                    onCheckedChange = {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        onToggleDemo(it)
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = DeckColors.ObsidianBg,
                        checkedTrackColor = DeckColors.AmberAccent
                    )
                )
            }

            // OAuth & IPC Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        onStartSpotifyLogin()
                    },
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DeckColors.SpotifyEmerald,
                        contentColor = DeckColors.ObsidianBg
                    )
                ) {
                    Text(
                        text = if (credentials.hasSpotifyToken) "RECONNECT OAUTH" else "SPOTIFY OAUTH",
                        style = MaterialTheme.typography.labelMedium,
                        color = DeckColors.ObsidianBg
                    )
                }

                if (credentials.hasSpotifyToken) {
                    OutlinedButton(
                        onClick = onDisconnectSpotify,
                        modifier = Modifier.height(48.dp),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, DeckColors.DangerRed.copy(alpha = 0.5f))
                    ) {
                        Text("LOGOUT", style = MaterialTheme.typography.labelMedium, color = DeckColors.DangerRed)
                    }
                }
            }

            OutlinedButton(
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onReconnectIpc()
                },
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, DeckColors.HairlineStrong)
            ) {
                Text(
                    text = if (runtime.ipcConnected) "APP REMOTE IPC: CONNECTED (REBIND)" else "CONNECT SPOTIFY APP REMOTE IPC",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (runtime.ipcConnected) DeckColors.SpotifyEmerald else DeckColors.TextPrimary
                )
            }

            // Active Device list
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("ACTIVE SPOTIFY DEVICES", style = MaterialTheme.typography.labelSmall)
                IconButton(onClick = onRefreshDevices, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh Devices", tint = DeckColors.SpotifyEmerald)
                }
            }

            if (runtime.devices.isEmpty()) {
                Text(
                    "No active Connect device found. Open Spotify on this phone first.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    runtime.devices.forEach { dev ->
                        val selected = dev.id == runtime.selectedDeviceId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) DeckColors.SpotifyEmerald.copy(alpha = 0.14f) else DeckColors.RecessedWell)
                                .border(
                                    1.dp,
                                    if (selected) DeckColors.SpotifyEmerald else DeckColors.HairlineBorder,
                                    RoundedCornerShape(12.dp)
                                )
                                .clickable {
                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    onSelectDevice(dev.id)
                                }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                "${dev.name} (${dev.type})",
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (selected) {
                                Text("ACTIVE", style = MaterialTheme.typography.labelSmall, color = DeckColors.SpotifyEmerald)
                            }
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("spotify:")))
                    }
                },
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, DeckColors.HairlineBorder)
            ) {
                Text("WAKE SPOTIFY APP", style = MaterialTheme.typography.labelMedium)
            }

            Spacer(Modifier.height(6.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsVaultSheet(
    credentials: VaultCredentials,
    preferences: DeckPreferences,
    traceEntries: List<TraceEntry>,
    isPreviewingVoice: Boolean,
    statusMessage: String?,
    onDismiss: () -> Unit,
    onSaveCredentials: (clientId: String, geminiKey: String, groqKey: String, model: String) -> Unit,
    onSelectGeminiVoice: (String) -> Unit,
    onSelectGroqVoice: (String) -> Unit,
    onPreviewGroq: (draftKey: String, voice: String) -> Unit,
    onPreviewGemini: (draftKey: String, voice: String) -> Unit,
    onPreviewSystem: () -> Unit,
    onClearTrace: () -> Unit,
    onCopyToast: (String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    val view = LocalView.current

    var selectedTab by remember { mutableIntStateOf(0) }
    var clientIdDraft by remember(credentials.spotifyClientId) { mutableStateOf(credentials.spotifyClientId) }
    var geminiKeyDraft by remember(credentials.geminiApiKey) { mutableStateOf(credentials.geminiApiKey) }
    var groqKeyDraft by remember(credentials.groqApiKey) { mutableStateOf(credentials.groqApiKey) }
    var selectedModel by remember(preferences.primaryGeminiModel) { mutableStateOf(preferences.primaryGeminiModel) }
    var showKeys by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = DeckColors.MatteSlatePanel,
        contentColor = DeckColors.TextPrimary,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SheetHeader(title = "ENCRYPTED VAULT & TRACE", onDismiss = onDismiss)

            // 3-tab selector: VAULT | VOICE | TRACE
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(DeckColors.RecessedWell)
                    .border(1.dp, DeckColors.HairlineBorder, RoundedCornerShape(12.dp))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf("VAULT", "VOICE", "TRACE").forEachIndexed { idx, label ->
                    val active = selectedTab == idx
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (active) DeckColors.MatteSlatePanel else Color.Transparent)
                            .border(
                                1.dp,
                                if (active) DeckColors.HairlineStrong else Color.Transparent,
                                RoundedCornerShape(9.dp)
                            )
                            .clickable {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                selectedTab = idx
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (active) DeckColors.SpotifyEmerald else DeckColors.TextSecondary
                        )
                    }
                }
            }

            when (selectedTab) {
                0 -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 430.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ModelDropdownField(
                            label = "PRIMARY GEMINI MODEL (AUTO-FALLBACK)",
                            selected = selectedModel,
                            options = SecureKeyVault.GEMINI_MODEL_CHAIN,
                            onSelected = { selectedModel = it }
                        )

                        VaultTextField(
                            label = "SPOTIFY CLIENT ID",
                            value = clientIdDraft,
                            onValueChange = { clientIdDraft = it },
                            placeholder = "32-char Client ID",
                            masked = false,
                            onToggleMask = null
                        )

                        VaultTextField(
                            label = "GEMINI API KEY (AI STUDIO)",
                            value = geminiKeyDraft,
                            onValueChange = { geminiKeyDraft = it },
                            placeholder = "AIzaSy...",
                            masked = !showKeys,
                            onToggleMask = { showKeys = !showKeys }
                        )

                        VaultTextField(
                            label = "GROQ API KEY (FREE ORPHEUS TTS)",
                            value = groqKeyDraft,
                            onValueChange = { groqKeyDraft = it },
                            placeholder = "gsk_...",
                            masked = !showKeys,
                            onToggleMask = { showKeys = !showKeys }
                        )

                        // Redirect URI helper
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(DeckColors.RecessedWell)
                                .border(1.dp, DeckColors.HairlineBorder, RoundedCornerShape(12.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("SPOTIFY REDIRECT URI", style = MaterialTheme.typography.labelSmall)
                                Text(
                                    SpotifyWebApiClient.REDIRECT_URI,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = DeckColors.SpotifyEmerald,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                            IconButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("Spotify Redirect URI", SpotifyWebApiClient.REDIRECT_URI))
                                    onCopyToast("Redirect URI copied")
                                },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy Redirect URI", tint = DeckColors.TextPrimary)
                            }
                        }

                        Button(
                            onClick = {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                onSaveCredentials(clientIdDraft, geminiKeyDraft, groqKeyDraft, selectedModel)
                                onDismiss()
                            },
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = DeckColors.SpotifyEmerald,
                                contentColor = DeckColors.ObsidianBg
                            )
                        ) {
                            Text("SAVE TO KEYSTORE VAULT", style = MaterialTheme.typography.labelMedium, color = DeckColors.ObsidianBg)
                        }
                    }
                }

                1 -> {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            "Direct prompts route to Groq Orpheus (<=190 char chunks). 4-5 song radio segues use Gemini TTS with Android TextToSpeech as an offline safety net.",
                            style = MaterialTheme.typography.bodySmall
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(modifier = Modifier.weight(1f)) {
                                ModelDropdownField(
                                    label = "GROQ ORPHEUS VOICE (TIER 1)",
                                    selected = preferences.groqVoice,
                                    options = SecureKeyVault.GROQ_VOICES,
                                    onSelected = onSelectGroqVoice
                                )
                            }
                            Button(
                                enabled = !isPreviewingVoice,
                                onClick = { onPreviewGroq(groqKeyDraft, preferences.groqVoice) },
                                modifier = Modifier.height(48.dp),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = DeckColors.CyanAccent,
                                    contentColor = DeckColors.ObsidianBg
                                )
                            ) {
                                Text("TEST GROQ", style = MaterialTheme.typography.labelMedium, color = DeckColors.ObsidianBg)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(modifier = Modifier.weight(1f)) {
                                ModelDropdownField(
                                    label = "GEMINI TTS PERSONA (TIER 2 SEGUES)",
                                    selected = preferences.geminiVoice,
                                    options = SecureKeyVault.GEMINI_VOICES,
                                    onSelected = onSelectGeminiVoice
                                )
                            }
                            Button(
                                enabled = !isPreviewingVoice,
                                onClick = { onPreviewGemini(geminiKeyDraft, preferences.geminiVoice) },
                                modifier = Modifier.height(48.dp),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = DeckColors.SpotifyEmerald,
                                    contentColor = DeckColors.ObsidianBg
                                )
                            ) {
                                Text("TEST GEMINI", style = MaterialTheme.typography.labelMedium, color = DeckColors.ObsidianBg)
                            }
                        }

                        OutlinedButton(
                            enabled = !isPreviewingVoice,
                            onClick = onPreviewSystem,
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, DeckColors.HairlineStrong)
                        ) {
                            Text("TEST ANDROID BUILT-IN TTS FALLBACK", style = MaterialTheme.typography.labelMedium)
                        }

                        if (isPreviewingVoice || !statusMessage.isNullOrBlank()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(DeckColors.RecessedWell)
                                    .border(1.dp, DeckColors.HairlineBorder, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = if (isPreviewingVoice) "Synthesizing & playing voice preview..." else statusMessage.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = DeckColors.CyanAccent
                                )
                            }
                        }
                    }
                }

                else -> {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("LIVE EXECUTION TRACE", style = MaterialTheme.typography.labelSmall)
                            TextButton(onClick = onClearTrace) {
                                Text("CLEAR", style = MaterialTheme.typography.labelMedium, color = DeckColors.SpotifyEmerald)
                            }
                        }

                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(300.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(DeckColors.ObsidianBg)
                                .border(1.dp, DeckColors.HairlineBorder, RoundedCornerShape(12.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(traceEntries, key = { it.id }) { entry ->
                                val toneColor = when (entry.tone) {
                                    TraceTone.SUCCESS -> DeckColors.SpotifyEmerald
                                    TraceTone.WARN -> DeckColors.AmberAccent
                                    TraceTone.ERROR -> DeckColors.DangerRed
                                    TraceTone.INFO -> DeckColors.TextSecondary
                                }
                                Text(
                                    text = "[${entry.timestamp}] [${entry.tag}] ${entry.message}",
                                    color = toneColor,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueSheet(
    runtime: DeckRuntimeState,
    onDismiss: () -> Unit,
    onPlayTrack: (Int) -> Unit,
    onQueueTrack: (Int) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val view = LocalView.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = DeckColors.MatteSlatePanel,
        contentColor = DeckColors.TextPrimary,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SheetHeader(
                title = runtime.playlistTitle,
                subtitle = runtime.playlistSubtitle,
                onDismiss = onDismiss
            )

            if (runtime.queue.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 36.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "No setlist generated yet. Ask the AI DJ to spin a 4-track mix.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(runtime.queue) { idx, item ->
                        val isCurrent = runtime.currentTrack?.uri == item.uri
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (isCurrent) DeckColors.SpotifyEmerald.copy(alpha = 0.14f)
                                    else DeckColors.RecessedWell
                                )
                                .border(
                                    1.dp,
                                    if (isCurrent) DeckColors.SpotifyEmerald else DeckColors.HairlineBorder,
                                    RoundedCornerShape(14.dp)
                                )
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(DeckColors.ObsidianBg),
                                contentAlignment = Alignment.Center
                            ) {
                                if (item.coverUrl.isNotBlank()) {
                                    AsyncImage(
                                        model = item.coverUrl,
                                        contentDescription = item.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(42.dp)
                                    )
                                } else {
                                    Icon(Icons.Rounded.Album, contentDescription = null, tint = DeckColors.SpotifyEmerald)
                                }
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    item.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    item.artist,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            OutlinedButton(
                                onClick = {
                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    onQueueTrack(idx)
                                },
                                modifier = Modifier.height(36.dp),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, DeckColors.HairlineStrong),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp)
                            ) {
                                Text("+Q", style = MaterialTheme.typography.labelSmall)
                            }

                            Button(
                                onClick = {
                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    onPlayTrack(idx)
                                    onDismiss()
                                },
                                modifier = Modifier.height(36.dp),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = DeckColors.SpotifyEmerald,
                                    contentColor = DeckColors.ObsidianBg
                                ),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp)
                            ) {
                                Text("PLAY", style = MaterialTheme.typography.labelSmall, color = DeckColors.ObsidianBg)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
private fun SheetHeader(
    title: String,
    subtitle: String? = null,
    onDismiss: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = DeckColors.TextPrimary)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        IconButton(
            onClick = onDismiss,
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
        ) {
            Icon(Icons.Rounded.Close, contentDescription = "Close", tint = DeckColors.TextSecondary)
        }
    }
    HorizontalDivider(color = DeckColors.HairlineBorder)
}

@Composable
private fun VaultTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    masked: Boolean,
    onToggleMask: (() -> Unit)?
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall)
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            placeholder = { Text(placeholder, style = MaterialTheme.typography.bodySmall) },
            visualTransformation = if (masked) PasswordVisualTransformation() else VisualTransformation.None,
            trailingIcon = if (onToggleMask != null) {
                {
                    IconButton(onClick = onToggleMask) {
                        Icon(
                            imageVector = if (masked) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                            contentDescription = "Toggle Secret Visibility",
                            tint = DeckColors.TextSecondary
                        )
                    }
                }
            } else null,
            modifier = Modifier.fillMaxWidth(),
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
}

@Composable
private fun ModelDropdownField(
    label: String,
    selected: String,
    options: List<String>,
    onSelected: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall)
        Box {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(DeckColors.RecessedWell)
                    .border(1.dp, DeckColors.HairlineBorder, RoundedCornerShape(12.dp))
                    .clickable { expanded = true }
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    selected,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = DeckColors.SpotifyEmerald
                )
                Text("CHANGE", style = MaterialTheme.typography.labelSmall)
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                containerColor = DeckColors.MatteSlatePanel
            ) {
                options.forEach { opt ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                opt,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                color = if (opt == selected) DeckColors.SpotifyEmerald else DeckColors.TextPrimary
                            )
                        },
                        onClick = {
                            onSelected(opt)
                            expanded = false
                        }
                    )
                }
            }
        }
    }
}
