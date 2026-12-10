package com.yash.geminideck

import android.app.Application
import com.google.gson.Gson
import com.yash.geminideck.audio.DjAudioEngine
import com.yash.geminideck.data.db.GeminiDeckDatabase
import com.yash.geminideck.data.remote.GeminiClient
import com.yash.geminideck.data.remote.SpotifyWebApiClient
import com.yash.geminideck.data.vault.SecureKeyVault
import com.yash.geminideck.service.DeckController
import com.yash.geminideck.util.TraceLogger
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class GeminiDeckApp : Application() {

    val gson: Gson by lazy { Gson() }

    val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    val trace: TraceLogger by lazy { TraceLogger() }
    val vault: SecureKeyVault by lazy { SecureKeyVault(this) }
    val database: GeminiDeckDatabase by lazy { GeminiDeckDatabase.getInstance(this) }
    val spotifyWeb: SpotifyWebApiClient by lazy { SpotifyWebApiClient(okHttpClient, gson, vault, trace) }
    val gemini: GeminiClient by lazy { GeminiClient(okHttpClient, gson, trace) }
    val audioEngine: DjAudioEngine by lazy { DjAudioEngine(this, okHttpClient, gson, trace) }
    val controller: DeckController by lazy { DeckController(this) }

    override fun onTerminate() {
        controller.release()
        audioEngine.release()
        super.onTerminate()
    }
}
