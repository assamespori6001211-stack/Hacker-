package com.maya.jarvis

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.maya.jarvis.data.ApiKeyStore
import com.maya.jarvis.data.ChatDatabase
import com.maya.jarvis.data.ChatMessage
import com.maya.jarvis.data.GeminiClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale

class WakeListeningService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var paused = false
    private var foregroundStarted = false
    private var awaitingWakeResponse = false
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val gemini = GeminiClient()

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        tts = TextToSpeech(this) { result ->
            ttsReady = result == TextToSpeech.SUCCESS
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit
                override fun onError(utteranceId: String?) {
                    handler.post { if (!paused) scheduleRecognition() }
                }
                override fun onDone(utteranceId: String?) {
                    handler.post { if (!paused) scheduleRecognition() }
                }
            })
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_PAUSE -> {
                paused = true
                stopRecognition()
                showNotification("Paused. Tap Listen again to resume.", paused = true)
                return START_NOT_STICKY
            }
            ACTION_RESUME -> {
                paused = false
                showNotification("Listening for MAYA or JARVIS.", paused = false)
                startRecognition()
                return START_STICKY
            }
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!foregroundStarted) {
            showNotification("Listening for MAYA or JARVIS.", paused = false)
            foregroundStarted = true
        }
        if (!paused) startRecognition()
        return START_STICKY
    }

    private fun startRecognition() {
        if (paused || recognizer != null) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            showNotification("Speech recognition is unavailable on this device.", paused = true)
            paused = true
            return
        }
        recognizer = SpeechRecognizer.createSpeechRecognizer(this).also { speech ->
            speech.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: android.os.Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit
                override fun onPartialResults(partialResults: android.os.Bundle?) = Unit
                override fun onEvent(eventType: Int, params: android.os.Bundle?) = Unit

                override fun onResults(results: android.os.Bundle?) {
                    val phrase = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    val normalized = phrase.lowercase(Locale.ROOT)
                    when {
                        normalized.contains("stop listening") -> stopSelf()
                        normalized.contains("be quiet") -> {
                            paused = true
                            stopRecognition()
                            showNotification("Paused. Tap Listen again to resume.", paused = true)
                        }
                        normalized.contains("listen again") -> {
                            paused = false
                            showNotification("Listening for MAYA or JARVIS.", paused = false)
                            scheduleRecognition()
                        }
                        isWakePhrase(normalized) -> {
                            val prompt = phrase.replace(Regex("(?i)\\b(maya|jarvis)\\b"), "").trim(' ', ',', '.', '!', '?')
                            if (prompt.isBlank()) {
                                awaitingWakeResponse = true
                                showNotification("Wake name heard. Listening for your request.", paused = false)
                                scheduleRecognition()
                            } else {
                                awaitingWakeResponse = false
                                answerInBackground(prompt)
                            }
                        }
                        awaitingWakeResponse -> {
                            awaitingWakeResponse = false
                            answerInBackground(phrase)
                        }
                        else -> scheduleRecognition()
                    }
                }

                override fun onError(error: Int) {
                    if (paused || error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) return
                    scheduleRecognition()
                }
            })
            val language = getSharedPreferences("assistant_settings", MODE_PRIVATE).getString("language", "Auto-detect")
            val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                if (!language.isNullOrBlank() && language != "Auto-detect") {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeFor(language))
                }
            }
            speech.startListening(request)
        }
    }

    private fun isWakePhrase(phrase: String): Boolean {
        val selected = getSharedPreferences("assistant_settings", MODE_PRIVATE)
            .getString("assistant", "MAYA")
            .orEmpty()
            .lowercase(Locale.ROOT)
        return phrase.contains("maya") || phrase.contains("jarvis") || phrase.contains(selected)
    }

    private fun scheduleRecognition() {
        stopRecognition()
        if (!paused) handler.postDelayed({ startRecognition() }, 350)
    }

    private fun answerInBackground(prompt: String) {
        showNotification("MAYA + JARVIS is thinking…", paused = false)
        serviceScope.launch {
            try {
                val preferences = getSharedPreferences("assistant_settings", MODE_PRIVATE)
                val conversationId = preferences.getString("activeConversationId", null)
                    ?: throw IllegalStateException("Open MAYA + JARVIS once to create a conversation before using wake listening.")
                val assistant = preferences.getString("assistant", "MAYA") ?: "MAYA"
                val model = preferences.getString("model", "gemini-2.0-flash") ?: "gemini-2.0-flash"
                val language = preferences.getString("language", "Auto-detect") ?: "Auto-detect"
                val database = ChatDatabase.get(this@WakeListeningService).chatDao()
                val userMessage = ChatMessage(conversationId = conversationId, role = "user", assistant = assistant, text = prompt)
                database.insert(userMessage)
                val history = database.messages(conversationId).dropLast(1)
                val keys = ApiKeyStore(this@WakeListeningService).keys()
                    .sortedBy { it.slot != preferences.getInt("selectedKeySlot", 0) }
                if (keys.isEmpty()) throw IllegalStateException("Add a Gemini API key in Settings before using voice conversations.")
                val systemPrompt = buildString {
                    append(if (assistant == "MAYA") {
                        "You are MAYA, a warm, friendly and conversational assistant. "
                    } else {
                        "You are JARVIS, a professional, confident and thoughtful assistant. "
                    })
                    if (language == "Auto-detect") {
                        append("Reply in the user's language or dialect, matching Hindi, English, Hinglish, Bhojpuri, Thethi, Maithili or Assamese when appropriate. ")
                    } else {
                        append("Reply in $language unless asked otherwise. ")
                    }
                    append("Keep normal answers to 1–3 sentences. Never claim to perform device actions that you cannot actually perform.")
                }
                var answer: String? = null
                var lastError: Exception? = null
                for (key in keys) {
                    try {
                        answer = gemini.generate(key.value, model, systemPrompt, history, prompt)
                        break
                    } catch (exception: Exception) {
                        lastError = exception
                        if (exception.message?.contains("quota or rate limit", ignoreCase = true) != true) throw exception
                    }
                }
                val response = answer ?: throw (lastError ?: IllegalStateException("No API key could complete this request."))
                database.insert(ChatMessage(conversationId = conversationId, role = "model", assistant = assistant, text = response))
                showNotification("$assistant replied. Listening for the next request.", paused = false)
                speak(response, language, preferences.getFloat("speechRate", 1f))
            } catch (exception: Exception) {
                val message = exception.message ?: "Voice assistant request failed."
                showNotification(message, paused = false)
                speak(message, "Auto-detect", 1f)
            }
        }
    }

    private fun speak(text: String, language: String, rate: Float) {
        val speaker = tts
        if (!ttsReady || speaker == null) {
            scheduleRecognition()
            return
        }
        val locale = if (language == "Auto-detect") Locale.getDefault() else Locale.forLanguageTag(localeFor(language))
        val languageResult = speaker.setLanguage(locale)
        if (languageResult == TextToSpeech.LANG_MISSING_DATA || languageResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            scheduleRecognition()
            return
        }
        speaker.setSpeechRate(rate.coerceIn(0.65f, 1.5f))
        speaker.speak(text, TextToSpeech.QUEUE_FLUSH, null, "maya-jarvis-background-reply")
    }

    private fun stopRecognition() {
        handler.removeCallbacksAndMessages(null)
        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null
    }

    private fun showNotification(text: String, paused: Boolean, transcript: String? = null) {
        val contentIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (transcript != null) putExtra(MainActivity.EXTRA_WAKE_TRANSCRIPT, transcript)
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            1,
            contentIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, WakeListeningService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("MAYA + JARVIS")
            .setContentText(text)
            .setContentIntent(contentPendingIntent)
            .setOngoing(!paused)
            .setOnlyAlertOnce(true)
            .addAction(0, "Stop listening", stopIntent)
        if (paused) {
            val resumeIntent = PendingIntent.getService(
                this,
                3,
                Intent(this, WakeListeningService::class.java).setAction(ACTION_RESUME),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "Listen again", resumeIntent)
        } else {
            val pauseIntent = PendingIntent.getService(
                this,
                4,
                Intent(this, WakeListeningService::class.java).setAction(ACTION_PAUSE),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "Be quiet", pauseIntent)
        }
        if (transcript != null) builder.addAction(0, "Open assistant", contentPendingIntent)
        val notification = builder.build()
        if (!foregroundStarted) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            foregroundStarted = true
        } else {
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "Assistant listening", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        stopRecognition()
        handler.removeCallbacksAndMessages(null)
        serviceScope.cancel()
        tts?.stop()
        tts?.shutdown()
        if (foregroundStarted) stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun localeFor(language: String): String = when (language) {
        "Hindi" -> "hi-IN"
        "English", "Hinglish" -> "en-US"
        "Bhojpuri", "Thethi" -> "hi-IN"
        "Maithili" -> "mai-IN"
        "Assamese" -> "as-IN"
        else -> "en-US"
    }

    companion object {
        const val ACTION_STOP = "com.maya.jarvis.action.STOP_LISTENING"
        const val ACTION_PAUSE = "com.maya.jarvis.action.PAUSE_LISTENING"
        const val ACTION_RESUME = "com.maya.jarvis.action.RESUME_LISTENING"
        private const val CHANNEL_ID = "maya_jarvis_listening"
        private const val NOTIFICATION_ID = 41
    }
}
