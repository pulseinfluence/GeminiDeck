package com.yash.geminideck.data.model

import android.graphics.Bitmap

enum class LedMode(val label: String) {
    ARTWORK("ARTWORK"),
    SPECTRUM("SPECTRUM"),
    CYAN_VIOLET("CYAN-VIOLET"),
    AMBER("AMBER"),
    OFF("OFF");

    fun next(): LedMode {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }

    companion object {
        fun fromLabel(raw: String?): LedMode =
            entries.firstOrNull { it.name == raw || it.label == raw } ?: ARTWORK
    }
}

enum class DeckStatus(val badgeText: String) {
    STANDBY("STANDBY"),
    SPINNING("SPINNING"),
    SCRATCHING("SCRATCHING"),
    DUCKING_DJ("DUCKING • DJ"),
    DJ_SPEAKING("DJ SPEAKING")
}

enum class TraceTone {
    INFO,
    SUCCESS,
    WARN,
    ERROR
}

data class TraceEntry(
    val id: Long,
    val timestamp: String,
    val tag: String,
    val message: String,
    val tone: TraceTone = TraceTone.INFO
)

data class ChatMessage(
    val id: Long,
    val role: String, // "AI" or "me"
    val text: String,
    val timestampMs: Long = System.currentTimeMillis()
)

data class TrackItem(
    val uri: String,
    val name: String,
    val artist: String,
    val coverUrl: String = "",
    val durationMs: Long = 200_000L,
    val artworkBitmap: Bitmap? = null,
    val palettePrimary: Long = 0xFF1DB954L,
    val paletteSecondary: Long = 0xFF115E59L,
    val paletteAccent: Long = 0xFF22D3EEL
)

data class SpotifyDevice(
    val id: String,
    val name: String,
    val type: String,
    val isActive: Boolean,
    val volumePercent: Int?,
    val supportsVolume: Boolean
)

data class GeminiCurationResult(
    val djIntro: String,
    val playlistName: String,
    val queries: List<String>
)

data class TtsPlaybackResult(
    val provider: String, // "groq" | "gemini" | "system"
    val latencyMs: Long,
    val succeeded: Boolean,
    val errorDetail: String? = null
)

data class VaultCredentials(
    val spotifyClientId: String = "",
    val geminiApiKey: String = "",
    val groqApiKey: String = "",
    val spotifyAccessToken: String = "",
    val spotifyRefreshToken: String = "",
    val spotifyTokenExpiryMs: Long = 0L,
    val livePlaylistId: String = ""
) {
    val hasSpotifyToken: Boolean get() = spotifyAccessToken.isNotBlank()
    val hasRequiredVaultKeys: Boolean get() = spotifyClientId.isNotBlank() && geminiApiKey.isNotBlank()
}

data class DeckPreferences(
    val primaryGeminiModel: String = "gemini-3.5-flash-lite",
    val geminiVoice: String = "Charon",
    val groqVoice: String = "troy",
    val radioSegueEnabled: Boolean = true,
    val voiceMuted: Boolean = false,
    val scratchFxEnabled: Boolean = true,
    val ledMode: LedMode = LedMode.ARTWORK,
    val demoMode: Boolean = false,
    val discoveryRatio: Int = 50
)

object DemoCatalog {
    val tracks: List<TrackItem> = listOf(
        TrackItem(
            uri = "spotify:track:demo01",
            name = "Midnight Telemetry",
            artist = "Kiasmos & Rival Consoles",
            durationMs = 214_000L,
            palettePrimary = 0xFF1DB954L,
            paletteSecondary = 0xFF0F766EL,
            paletteAccent = 0xFF38BDF8L
        ),
        TrackItem(
            uri = "spotify:track:demo02",
            name = "Velvet Afterhours",
            artist = "Kaytranada ft. Anderson .Paak",
            durationMs = 198_000L,
            palettePrimary = 0xFFA855F7L,
            paletteSecondary = 0xFF7E22CEL,
            paletteAccent = 0xFFF472B6L
        ),
        TrackItem(
            uri = "spotify:track:demo03",
            name = "Solaris Drift",
            artist = "Tycho & Boards of Canada",
            durationMs = 232_000L,
            palettePrimary = 0xFFF59E0BL,
            paletteSecondary = 0xFFB45309L,
            paletteAccent = 0xFFFBBF24L
        ),
        TrackItem(
            uri = "spotify:track:demo04",
            name = "Emerald Subbass",
            artist = "Fred again.. & Floating Points",
            durationMs = 205_000L,
            palettePrimary = 0xFF10B981L,
            paletteSecondary = 0xFF047857L,
            paletteAccent = 0xFF34D399L
        ),
        TrackItem(
            uri = "spotify:track:demo05",
            name = "Neon Boulevard",
            artist = "The Weeknd & Gesaffelstein",
            durationMs = 221_000L,
            palettePrimary = 0xFFF43F5EL,
            paletteSecondary = 0xFF9F1239L,
            paletteAccent = 0xFFFB7185L
        ),
        TrackItem(
            uri = "spotify:track:demo06",
            name = "Obsidian Pulse",
            artist = "Bicep & Overmono",
            durationMs = 246_000L,
            palettePrimary = 0xFF38BDF8L,
            paletteSecondary = 0xFF1D4ED8L,
            paletteAccent = 0xFF818CF8L
        )
    )
}
