# GEMINI DECK — Native Android (Stage 2)

A matte hardware-styled AI DJ companion app for Spotify built in **Kotlin + Jetpack Compose**, pairing **Spotify App Remote IPC** and the **2026 Spotify Web API** with **Gemini** curation, **Two-Tier Free TTS** (Groq Orpheus + Gemini TTS + Android `TextToSpeech` fallback), hardware-backed **Android Keystore + DataStore** secret storage, and **Room SQLite** telemetry.

## Download APK

Download the latest compiled Android APK directly from [**GitHub Releases**](https://github.com/pulseinfluence/GeminiDeck/releases/latest):

- [`GeminiDeck-debug.apk`](https://github.com/pulseinfluence/GeminiDeck/releases/latest/download/GeminiDeck-debug.apk)
- [`apk-cert.txt`](https://github.com/pulseinfluence/GeminiDeck/releases/latest/download/apk-cert.txt) *(contains the exact SHA-1 fingerprint for Spotify Developer Dashboard)*

---

## Architecture

| Layer | Implementation | Purpose |
| --- | --- | --- |
| **UI & Haptics** | Jetpack Compose + Material 3 (`DeckScreen`, `TurntableCanvas`, `DeckSheets`) | 4-page `HorizontalPager` (Direct AI Mic, Curated Session, Canvas Vinyl Turntable with 48-diode LED ring, Setlist & Telemetry) + persistent 3-part mini-player with `CLOCK_TICK` haptic detents. |
| **Spotify Control** | `spotify-app-remote-release-0.8.0.aar` + `spotify-auth-release-2.1.0.aar` + `SpotifyWebApiClient` | Live `PlayerState` IPC subscription inside `DjMediaService` (`mediaPlayback` foreground service), PKCE OAuth (`geminideck://callback`), `/search?limit=3`, `/playlists/{id}/items`, `/me/player/queue` auto-extension at `queueIndex >= size - 2`. |
| **AI Curation** | `GeminiClient` (`gemini-3.5-flash-lite` → `3.6-flash` → `3.8-flash`) | Single-call strict JSON 4-track set curation + concise RJ scripts (< 185 chars). |
| **Audio & TTS** | `DjAudioEngine` (`AudioTrack` `MODE_STREAM` + `AudioFocusRequest`) | Ducks Spotify via `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`, plays connect/disconnect chimes, routes direct prompts to **Groq Orpheus** (`canopylabs/orpheus-v1-english`), 4–5 song radio segues to **Gemini TTS** (`gemini-3.8-flash-lite-tts` → `gemini-3.8-flash-tts`), and offline **Android `TextToSpeech`** fallback. |
| **Encrypted Vault** | `SecureKeyVault` (`AndroidKeyStore` AES-GCM + Preferences `DataStore`) | Stores Spotify Client ID, Gemini API key, Groq API key, and OAuth tokens securely without deprecated `security-crypto`. |
| **Stage 3 Prep** | `GeminiDeckDatabase` + `DjEventEntity` + `DjEventDao` (Room + KSP) | Logs `dj_events` locally (listen duration, early skips `< 30s`, TTS provider & latency). |

---

## Project Structure

```text
app/
├── libs/
│   ├── spotify-app-remote-release-0.8.0.aar
│   └── spotify-auth-release-2.1.0.aar
└── src/main/
    ├── AndroidManifest.xml
    └── java/com/yash/geminideck/
        ├── GeminiDeckApp.kt
        ├── MainActivity.kt
        ├── audio/DjAudioEngine.kt
        ├── data/
        │   ├── db/          # Room entity, DAO, database
        │   ├── model/       # Domain models & DemoCatalog
        │   ├── remote/      # GeminiClient & SpotifyWebApiClient
        │   └── vault/       # AndroidKeyStore + DataStore vault
        ├── service/         # DjMediaService (mediaPlayback) & DeckController
        ├── ui/              # DeckScreen, MainViewModel, Canvas turntable, sheets, theme
        └── util/            # TraceLogger
```

---

## Setup & Spotify Developer Dashboard

1. Open [developer.spotify.com/dashboard](https://developer.spotify.com/dashboard) and select your app.
2. Add **Redirect URI**: `geminideck://callback`
3. Add **Android Package**:
   - **Package name:** `com.yash.geminideck`
   - **SHA-1:** Match the signing certificate of the APK you install (printed in CI `apk-cert.txt` or via `./gradlew signingReport` in Android Studio).
4. Install the APK on a physical Android phone with the official **Spotify** app logged into **Spotify Premium**.
5. Launch **GeminiDeck**, tap the **Settings** gear icon, and save your **Spotify Client ID**, **Gemini API Key**, and (optional) **Groq API Key** into the Encrypted Vault—or enable **Demo Simulation Mode** from the top status pill to test offline.

---

## Building

### Option A — Android Studio
Open the root folder in **Android Studio**, let Gradle sync, and click **Run** or **Build > Build APK(s)**.

### Option B — GitHub Actions
Every push to `main` runs [.github/workflows/android.yml](.github/workflows/android.yml), compiles `app-debug.apk` with JDK 17 + Gradle 8.11.1 + Android SDK 35, extracts the APK v2/v3 signing certificate (`apk-cert.txt`), and uploads `geminideck-debug-apk` as a workflow artifact.
