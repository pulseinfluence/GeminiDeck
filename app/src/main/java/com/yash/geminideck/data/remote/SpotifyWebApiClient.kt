package com.yash.geminideck.data.remote

import android.app.Activity
import android.net.Uri
import android.util.Base64
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.spotify.sdk.android.auth.AuthorizationClient
import com.spotify.sdk.android.auth.AuthorizationRequest
import com.spotify.sdk.android.auth.AuthorizationResponse
import com.yash.geminideck.data.model.SpotifyDevice
import com.yash.geminideck.data.model.TraceTone
import com.yash.geminideck.data.model.TrackItem
import com.yash.geminideck.data.vault.SecureKeyVault
import com.yash.geminideck.util.TraceLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom

class SpotifyWebApiClient(
    private val http: OkHttpClient,
    private val gson: Gson,
    private val vault: SecureKeyVault,
    private val trace: TraceLogger
) {
    companion object {
        const val REDIRECT_URI = "geminideck://callback"
        private const val API_BASE = "https://api.spotify.com/v1"
        private const val TOKEN_URL = "https://accounts.spotify.com/api/token"
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

        private val SCOPES = arrayOf(
            "user-top-read",
            "user-read-recently-played",
            "user-read-playback-state",
            "user-modify-playback-state",
            "playlist-modify-private",
            "playlist-modify-public",
            "app-remote-control"
        )
    }

    private var cachedTasteSummary: String? = null
    private var cachedTasteAtMs: Long = 0L

    suspend fun startPkceLogin(activity: Activity, clientId: String) {
        val verifier = randomUrlSafeString(64)
        val state = randomUrlSafeString(24)
        val challenge = sha256Base64Url(verifier)
        vault.savePkceSession(verifier, state)

        val request = AuthorizationRequest.Builder(
            clientId.trim(),
            AuthorizationResponse.Type.CODE,
            REDIRECT_URI
        )
            .setScopes(SCOPES)
            .setState(state)
            .setCustomParam("code_challenge_method", "S256")
            .setCustomParam("code_challenge", challenge)
            .build()

        trace.log("SPOTIFY_OAUTH", "Launching PKCE browser login via Spotify Auth SDK...", TraceTone.INFO)
        AuthorizationClient.openLoginInBrowser(activity, request)
    }

    suspend fun handleAuthRedirect(uri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        val error = uri.getQueryParameter("error")
        if (!error.isNullOrBlank()) {
            trace.log("SPOTIFY_OAUTH", "Auth denied: $error", TraceTone.ERROR)
            return@withContext Result.failure(IllegalStateException("Spotify OAuth denied: $error"))
        }

        val code = uri.getQueryParameter("code")
        val returnedState = uri.getQueryParameter("state") ?: ""
        if (code.isNullOrBlank()) {
            return@withContext Result.failure(IllegalStateException("Missing OAuth authorization code."))
        }

        val (verifier, expectedState) = vault.readAndClearPkceSession()
        if (verifier.isBlank()) {
            return@withContext Result.failure(IllegalStateException("PKCE verifier expired. Retry login."))
        }
        if (expectedState.isNotBlank() && expectedState != returnedState) {
            return@withContext Result.failure(IllegalStateException("OAuth state mismatch."))
        }

        val creds = vault.getCredentials()
        if (creds.spotifyClientId.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Spotify Client ID missing in Vault."))
        }

        val body = FormBody.Builder()
            .add("client_id", creds.spotifyClientId)
            .add("grant_type", "authorization_code")
            .add("code", code)
            .add("redirect_uri", REDIRECT_URI)
            .add("code_verifier", verifier)
            .build()

        val req = Request.Builder().url(TOKEN_URL).post(body).build()
        http.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            val json = runCatching { gson.fromJson(raw, JsonObject::class.java) }.getOrNull()
            if (!resp.isSuccessful) {
                val msg = json?.get("error_description")?.asString ?: "Token exchange HTTP ${resp.statusCodeCompat()}"
                trace.log("SPOTIFY_OAUTH", msg, TraceTone.ERROR)
                return@withContext Result.failure(IllegalStateException(msg))
            }
            val accessToken = json?.get("access_token")?.asString.orEmpty()
            val refreshToken = json?.get("refresh_token")?.asString
            val expiresIn = json?.get("expires_in")?.asLong ?: 3600L
            vault.saveSpotifyTokens(
                accessToken = accessToken,
                refreshToken = refreshToken,
                expiryMs = System.currentTimeMillis() + expiresIn * 1000L
            )
            trace.log("SPOTIFY_OAUTH", "Spotify PKCE tokens encrypted & saved.", TraceTone.SUCCESS)
            Result.success(Unit)
        }
    }

    private suspend fun getValidAccessToken(): String {
        val creds = vault.getCredentials()
        if (creds.spotifyAccessToken.isBlank()) {
            throw IllegalStateException("Spotify not connected.")
        }
        if (creds.spotifyTokenExpiryMs > 0L && System.currentTimeMillis() < creds.spotifyTokenExpiryMs - 30_000L) {
            return creds.spotifyAccessToken
        }
        if (creds.spotifyRefreshToken.isBlank() || creds.spotifyClientId.isBlank()) {
            return creds.spotifyAccessToken
        }
        val body = FormBody.Builder()
            .add("client_id", creds.spotifyClientId)
            .add("grant_type", "refresh_token")
            .add("refresh_token", creds.spotifyRefreshToken)
            .build()
        val req = Request.Builder().url(TOKEN_URL).post(body).build()
        http.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            val json = runCatching { gson.fromJson(raw, JsonObject::class.java) }.getOrNull()
            if (!resp.isSuccessful) {
                vault.clearSpotifyTokens()
                throw IllegalStateException("Spotify session expired. Reconnect OAuth.")
            }
            val newToken = json?.get("access_token")?.asString.orEmpty()
            val newRefresh = json?.get("refresh_token")?.asString
            val expiresIn = json?.get("expires_in")?.asLong ?: 3600L
            vault.saveSpotifyTokens(
                accessToken = newToken,
                refreshToken = newRefresh,
                expiryMs = System.currentTimeMillis() + expiresIn * 1000L
            )
            trace.log("SPOTIFY_OAUTH", "Renewed Spotify access token.", TraceTone.INFO)
            return newToken
        }
    }

    private suspend fun apiRequest(
        method: String,
        path: String,
        jsonBody: JsonObject? = null
    ): JsonObject? = withContext(Dispatchers.IO) {
        val token = getValidAccessToken()
        val reqBuilder = Request.Builder()
            .url("$API_BASE$path")
            .header("Authorization", "Bearer $token")

        val body = jsonBody?.let { gson.toJson(it).toRequestBody(JSON_MEDIA) }
        when (method.uppercase()) {
            "GET" -> reqBuilder.get()
            "POST" -> reqBuilder.post(body ?: "".toRequestBody(null))
            "PUT" -> reqBuilder.put(body ?: "".toRequestBody(null))
            "DELETE" -> if (body != null) reqBuilder.delete(body) else reqBuilder.delete()
            else -> reqBuilder.method(method, body)
        }

        http.newCall(reqBuilder.build()).execute().use { resp ->
            if (resp.code == 204) return@withContext null
            val raw = resp.body?.string().orEmpty()
            val parsed = runCatching { gson.fromJson(raw, JsonObject::class.java) }.getOrNull()
            if (!resp.isSuccessful) {
                val errMsg = parsed?.getAsJsonObject("error")?.get("message")?.asString
                    ?: "Spotify API ${resp.code} on $path"
                throw IllegalStateException(errMsg)
            }
            parsed
        }
    }

    suspend fun searchTrack(query: String): TrackItem? {
        val cleaned = query
            .replace(Regex("""["'()]"""), "")
            .replace(Regex("""[-–—]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (cleaned.isBlank()) return null

        val encoded = URLEncoder.encode(cleaned, "UTF-8")
        // Feb 2026 Spotify Web API: keep limit=3 (max allowed is now 10)
        val json = apiRequest("GET", "/search?q=$encoded&type=track&limit=3")
        val items = json?.getAsJsonObject("tracks")?.getAsJsonArray("items")
        val first = items?.firstOrNull()?.asJsonObject ?: return null
        return parseTrackObject(first)
    }

    suspend fun getTopTracksFallback(limit: Int = 6): List<TrackItem> {
        val json = apiRequest("GET", "/me/top/tracks?limit=$limit&time_range=short_term")
        val items = json?.getAsJsonArray("items") ?: return emptyList()
        return items.mapNotNull { el -> runCatching { parseTrackObject(el.asJsonObject) }.getOrNull() }
    }

    suspend fun getTasteSummaryCached(): String {
        val now = System.currentTimeMillis()
        val cached = cachedTasteSummary
        if (!cached.isNullOrBlank() && now - cachedTasteAtMs < 20 * 60 * 1000L) {
            return cached
        }
        return runCatching {
            val artistsJson = apiRequest("GET", "/me/top/artists?limit=6&time_range=short_term")
            val tracksJson = apiRequest("GET", "/me/top/tracks?limit=6&time_range=short_term")
            val artists = artistsJson?.getAsJsonArray("items")
                ?.mapNotNull { it.asJsonObject.get("name")?.asString }
                ?.joinToString(", ")
                .orEmpty()
            val tracks = tracksJson?.getAsJsonArray("items")
                ?.mapNotNull { el ->
                    val obj = el.asJsonObject
                    val title = obj.get("name")?.asString ?: return@mapNotNull null
                    val artist = obj.getAsJsonArray("artists")?.firstOrNull()?.asJsonObject?.get("name")?.asString ?: ""
                    "$title ($artist)"
                }
                ?.joinToString(", ")
                .orEmpty()
            "Top artists: ${artists.ifBlank { "N/A" }} | Top tracks: ${tracks.ifBlank { "N/A" }}"
                .also {
                    cachedTasteSummary = it
                    cachedTasteAtMs = now
                }
        }.getOrDefault("")
    }

    suspend fun getDevices(): List<SpotifyDevice> {
        val json = apiRequest("GET", "/me/player/devices") ?: return emptyList()
        val arr = json.getAsJsonArray("devices") ?: return emptyList()
        return arr.mapNotNull { el ->
            val obj = el.asJsonObject
            val id = obj.get("id")?.asString ?: return@mapNotNull null
            SpotifyDevice(
                id = id,
                name = obj.get("name")?.asString ?: "Spotify Device",
                type = obj.get("type")?.asString ?: "Speaker",
                isActive = obj.get("is_active")?.asBoolean ?: false,
                volumePercent = obj.get("volume_percent")?.takeIf { !it.isJsonNull }?.asInt,
                supportsVolume = obj.get("supports_volume")?.asBoolean ?: false
            )
        }
    }

    suspend fun forceLinearPlaybackOrder(deviceId: String? = null) {
        val devSuffix = deviceId?.takeIf { it.isNotBlank() }?.let { "&device_id=${URLEncoder.encode(it, "UTF-8")}" }.orEmpty()
        runCatching { apiRequest("PUT", "/me/player/shuffle?state=false$devSuffix") }
        runCatching { apiRequest("PUT", "/me/player/repeat?state=off$devSuffix") }
        trace.log("SPOTIFY_WEB", "Forced shuffle=false & repeat=off for linear DJ set.", TraceTone.INFO)
    }

    /**
     * Feb 2026 Spotify Web API: uses /playlists/{id}/items (NOT /tracks).
     */
    suspend fun replaceOrCreateLiveSetPlaylist(
        title: String,
        uris: List<String>
    ): String {
        val creds = vault.getCredentials()
        val existingId = creds.livePlaylistId
        val urisArr = com.google.gson.JsonArray().apply { uris.forEach { add(it) } }
        val itemsPayload = JsonObject().apply { add("uris", urisArr) }

        if (existingId.isNotBlank()) {
            val replaced = runCatching {
                apiRequest("PUT", "/playlists/$existingId/items", itemsPayload)
                "spotify:playlist:$existingId"
            }.getOrNull()
            if (replaced != null) {
                trace.log("SPOTIFY_WEB", "Replaced items via PUT /playlists/$existingId/items", TraceTone.SUCCESS)
                return replaced
            }
            vault.saveLivePlaylistId(null)
        }

        val createBody = JsonObject().apply {
            addProperty("name", title.ifBlank { "GEMINI DECK // LIVE SET" })
            addProperty("description", "Curated by GEMINI DECK AI DJ")
            addProperty("public", false)
        }
        val created = apiRequest("POST", "/me/playlists", createBody)
            ?: throw IllegalStateException("Failed to create live playlist.")
        val newId = created.get("id")?.asString
            ?: throw IllegalStateException("Playlist response missing id.")
        vault.saveLivePlaylistId(newId)
        apiRequest("PUT", "/playlists/$newId/items", itemsPayload)
        trace.log("SPOTIFY_WEB", "Created playlist $newId & loaded via PUT /playlists/{id}/items", TraceTone.SUCCESS)
        return created.get("uri")?.asString ?: "spotify:playlist:$newId"
    }

    suspend fun appendToLivePlaylist(uris: List<String>) {
        val existingId = vault.getCredentials().livePlaylistId
        if (existingId.isBlank() || uris.isEmpty()) return
        val urisArr = com.google.gson.JsonArray().apply { uris.forEach { add(it) } }
        val payload = JsonObject().apply { add("uris", urisArr) }
        apiRequest("POST", "/playlists/$existingId/items", payload)
        trace.log("SPOTIFY_WEB", "Appended +${uris.size} tracks via POST /playlists/$existingId/items", TraceTone.INFO)
    }

    suspend fun pushTrackToQueue(uri: String, deviceId: String? = null) {
        val encodedUri = URLEncoder.encode(uri, "UTF-8")
        val devParam = deviceId?.takeIf { it.isNotBlank() }?.let { "&device_id=${URLEncoder.encode(it, "UTF-8")}" }.orEmpty()
        apiRequest("POST", "/me/player/queue?uri=$encodedUri$devParam")
    }

    suspend fun playContext(contextUri: String, deviceId: String? = null) {
        val devParam = deviceId?.takeIf { it.isNotBlank() }?.let { "?device_id=${URLEncoder.encode(it, "UTF-8")}" }.orEmpty()
        val body = JsonObject().apply {
            addProperty("context_uri", contextUri)
            add("offset", JsonObject().apply { addProperty("position", 0) })
        }
        apiRequest("PUT", "/me/player/play$devParam", body)
    }

    suspend fun playUris(uris: List<String>, deviceId: String? = null) {
        val devParam = deviceId?.takeIf { it.isNotBlank() }?.let { "?device_id=${URLEncoder.encode(it, "UTF-8")}" }.orEmpty()
        val arr = com.google.gson.JsonArray().apply { uris.forEach { add(it) } }
        val body = JsonObject().apply { add("uris", arr) }
        apiRequest("PUT", "/me/player/play$devParam", body)
    }

    suspend fun pause(deviceId: String? = null) {
        val devParam = deviceId?.takeIf { it.isNotBlank() }?.let { "?device_id=${URLEncoder.encode(it, "UTF-8")}" }.orEmpty()
        apiRequest("PUT", "/me/player/pause$devParam")
    }

    suspend fun resume(deviceId: String? = null) {
        val devParam = deviceId?.takeIf { it.isNotBlank() }?.let { "?device_id=${URLEncoder.encode(it, "UTF-8")}" }.orEmpty()
        apiRequest("PUT", "/me/player/play$devParam")
    }

    suspend fun next(deviceId: String? = null) {
        val devParam = deviceId?.takeIf { it.isNotBlank() }?.let { "?device_id=${URLEncoder.encode(it, "UTF-8")}" }.orEmpty()
        apiRequest("POST", "/me/player/next$devParam")
    }

    suspend fun previous(deviceId: String? = null) {
        val devParam = deviceId?.takeIf { it.isNotBlank() }?.let { "?device_id=${URLEncoder.encode(it, "UTF-8")}" }.orEmpty()
        apiRequest("POST", "/me/player/previous$devParam")
    }

    suspend fun seek(positionMs: Long, deviceId: String? = null) {
        val devParam = deviceId?.takeIf { it.isNotBlank() }?.let { "&device_id=${URLEncoder.encode(it, "UTF-8")}" }.orEmpty()
        apiRequest("PUT", "/me/player/seek?position_ms=${positionMs.coerceAtLeast(0L)}$devParam")
    }

    suspend fun setShuffle(enabled: Boolean, deviceId: String? = null) {
        val devParam = deviceId?.takeIf { it.isNotBlank() }?.let { "&device_id=${URLEncoder.encode(it, "UTF-8")}" }.orEmpty()
        apiRequest("PUT", "/me/player/shuffle?state=$enabled$devParam")
    }

    private fun parseTrackObject(obj: JsonObject): TrackItem {
        val uri = obj.get("uri")?.asString.orEmpty()
        val name = obj.get("name")?.asString ?: "Unknown Track"
        val artist = obj.getAsJsonArray("artists")
            ?.mapNotNull { it.asJsonObject.get("name")?.asString }
            ?.joinToString(", ")
            .orEmpty()
        val cover = obj.getAsJsonObject("album")
            ?.getAsJsonArray("images")
            ?.firstOrNull()?.asJsonObject
            ?.get("url")?.asString.orEmpty()
        val durationMs = obj.get("duration_ms")?.asLong ?: 200_000L
        return TrackItem(
            uri = uri,
            name = name,
            artist = artist,
            coverUrl = cover,
            durationMs = durationMs
        )
    }

    private fun randomUrlSafeString(length: Int): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"
        val rng = SecureRandom()
        return buildString(length) {
            repeat(length) { append(alphabet[rng.nextInt(alphabet.length)]) }
        }
    }

    private fun sha256Base64Url(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(StandardCharsets.US_ASCII))
        return Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun okhttp3.Response.statusCodeCompat(): Int = this.code
}
