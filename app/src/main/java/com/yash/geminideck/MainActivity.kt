package com.yash.geminideck

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import com.yash.geminideck.ui.DeckScreen
import com.yash.geminideck.ui.MainViewModel
import com.yash.geminideck.ui.theme.GeminiDeckTheme
import java.util.Locale

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()
    private var speechRecognizer: SpeechRecognizer? = null

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            viewModel.ensureForegroundService()
        }

    private val audioPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startVoiceCapture()
            else viewModel.showToast("Microphone permission required for voice prompts")
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)

        requestNotificationPermissionAndStartService()
        consumeOAuthIntent(intent)

        setContent {
            GeminiDeckTheme {
                DeckScreen(
                    viewModel = viewModel,
                    onMicPress = ::onMicPressed,
                    onStartSpotifyLogin = { viewModel.startSpotifyLogin(this) }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeOAuthIntent(intent)
    }

    private fun consumeOAuthIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme == "geminideck" && data.host == "callback") {
            intent.data = null // Prevent duplicate code exchange on rotation
            viewModel.handleOAuthCallback(data)
        }
    }

    override fun onDestroy() {
        speechRecognizer?.destroy()
        speechRecognizer = null
        super.onDestroy()
    }

    private fun requestNotificationPermissionAndStartService() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                viewModel.ensureForegroundService()
            } else {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else {
            viewModel.ensureForegroundService()
        }
    }

    private fun onMicPressed() {
        if (viewModel.isListeningMic.value) {
            speechRecognizer?.stopListening()
            viewModel.setMicListening(false)
            return
        }
        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (hasMic) startVoiceCapture()
        else audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun startVoiceCapture() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            viewModel.showToast("Speech recognition unavailable on this device")
            return
        }
        if (speechRecognizer == null) {
            speechRecognizer = runCatching {
                SpeechRecognizer.createSpeechRecognizer(this).apply {
                    setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) {
                            viewModel.setMicListening(true)
                        }

                        override fun onBeginningOfSpeech() {}
                        override fun onRmsChanged(rmsdB: Float) {}
                        override fun onBufferReceived(buffer: ByteArray?) {}
                        override fun onEndOfSpeech() {
                            viewModel.setMicListening(false)
                        }

                        override fun onError(error: Int) {
                            viewModel.setMicListening(false)
                            if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) {
                                runCatching { speechRecognizer?.destroy() }
                                speechRecognizer = null
                            }
                            if (error != SpeechRecognizer.ERROR_CLIENT) {
                                viewModel.showToast("Mic input ended (code $error)")
                            }
                        }

                        override fun onResults(results: Bundle?) {
                            viewModel.setMicListening(false)
                            val text = results
                                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                                ?.firstOrNull()
                                .orEmpty()
                            if (text.isNotBlank()) {
                                viewModel.submitPrompt(text)
                            }
                        }

                        override fun onPartialResults(partialResults: Bundle?) {}
                        override fun onEvent(eventType: Int, params: Bundle?) {}
                    })
                }
            }.getOrNull()
        }

        val recognizer = speechRecognizer
        if (recognizer == null) {
            viewModel.setMicListening(false)
            viewModel.showToast("Speech recognizer unavailable")
            return
        }

        val recognizerIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.US.toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        viewModel.setMicListening(true)
        runCatching { recognizer.startListening(recognizerIntent) }.onFailure {
            viewModel.setMicListening(false)
            viewModel.showToast("Could not start voice capture")
        }
    }
}
