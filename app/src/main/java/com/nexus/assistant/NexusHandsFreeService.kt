package com.nexus.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.media.AudioAttributes
import android.media.MediaPlayer
import java.io.File
import android.content.Context
import java.util.Locale
import java.util.concurrent.Executors

class NexusHandsFreeService : Service() {
    companion object {
        const val ACTION_STOP = "com.nexus.assistant.STOP_HANDS_FREE"
        private const val CHANNEL_ID = "nexus_hands_free"
        private const val NOTIFICATION_ID = 2601
        private const val PREFS = "nexus_hands_free"
        private const val KEY_ACTIVE = "active"
    }
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var neuralPlayer: MediaPlayer? = null
    @Volatile private var activeConversation = false
    @Volatile private var processing = false
    @Volatile private var speaking = false
    @Volatile private var lastReply = ""
    private var destroyed = false

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(NOTIFICATION_ID, buildNotification("“Hey NEXUS” বলার অপেক্ষায়"))
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_ACTIVE, true).apply()
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            stopSelfWithError("এই ফোনে Speech Recognition পাওয়া যায়নি")
            return
        }
        tts = TextToSpeech(this) { result ->
            if (result == TextToSpeech.SUCCESS) {
                tts?.language = Locale("bn", "BD")
                tts?.setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) { speaking = true }
                    override fun onDone(id: String?) {
                        if (neuralPlayer == null) {
                            speaking = false
                            updateNotification("“Hey NEXUS” বলো অথবা কথা চালিয়ে যাও")
                            main.post { startListening() }
                        }
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(id: String?) {
                        if (neuralPlayer == null) {
                            speaking = false
                            main.post { startListening() }
                        }
                    }
                })
                main.post { createRecognizer() }
            } else {
                // Neural TTS does not depend on an installed Android Bengali voice.
                updateNotification("Neural Voice প্রস্তুত • Hey NEXUS বলো")
                main.post { createRecognizer() }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        return START_STICKY
    }

    private fun createRecognizer() {
        if (destroyed) return
        try {
            recognizer?.destroy()
            recognizer = SpeechRecognizer.createSpeechRecognizer(this).also { speech ->
                speech.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: android.os.Bundle?) {}
                    override fun onBeginningOfSpeech() {
                        // Wait for a transcript before interrupting; speech-start can be speaker echo.
                    }
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onError(error: Int) {
                        if (!destroyed && !processing) main.postDelayed({ startListening() }, 650)
                    }
                    override fun onResults(results: android.os.Bundle?) {
                        val phrase = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                        handleRecognized(phrase)
                    }
                    override fun onPartialResults(partialResults: android.os.Bundle?) {
                        val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                        val heard = partial.trim()
                        val echo = lastReply.isNotBlank() &&
                            (lastReply.contains(heard, ignoreCase = true) || heard.contains(lastReply.take(24), ignoreCase = true))
                        if (speaking && heard.length >= 3 && !echo) {
                            stopSpeech()
                            updateNotification("তোমার কথা শুনছি…")
                        }
                    }
                    override fun onEvent(eventType: Int, params: android.os.Bundle?) {}
                })
            }
            startListening()
        } catch (_: Exception) {
            updateNotification("মাইক চালু হয়নি • অ্যাপ খুলে আবার চালু করো")
            main.postDelayed({ if (!destroyed) createRecognizer() }, 2500)
        }
    }

    private fun startListening() {
        if (destroyed || processing || recognizer == null) return
        try {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bn-BD")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "bn-BD")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
            }
            recognizer?.startListening(intent)
        } catch (_: Exception) {
            main.postDelayed({ if (!destroyed) startListening() }, 1000)
        }
    }

    private fun looksLikeWakeOrInterruption(text: String): Boolean {
        val s = text.lowercase(Locale.ROOT)
        return s.contains("hey nexus") || s.contains("হেই নেক্সাস") || s.contains("এই নেক্সাস") || s.contains("নেক্সাস")
    }

    private fun handleRecognized(raw: String) {
        if (destroyed || processing) return
        if (raw.isBlank()) { main.postDelayed({ startListening() }, 250); return }
        val normalized = raw.lowercase(Locale.ROOT)
        val wakePhrases = listOf("hey nexus", "হেই নেক্সাস", "এই নেক্সাস", "হে নেক্সাস")
        var text = raw
        val wake = wakePhrases.firstOrNull { normalized.contains(it) }
        if (!activeConversation) {
            if (wake == null) { startListening(); return }
            activeConversation = true
            text = raw.replace(Regex("(?i)hey\\s*nexus|হেই\\s*নেক্সাস|এই\\s*নেক্সাস|হে\\s*নেক্সাস"), "").trim()
            updateNotification("NEXUS জেগে উঠেছে • বলো")
        } else if (speaking) {
            stopSpeech()
        }
        if (text.isBlank()) {
            // Wake phrase alone should trigger an audible acknowledgement, then resume listening.
            if (wake != null) {
                updateNotification("NEXUS জেগে উঠেছে • তোমার কথা শুনছে")
                speakWakeAcknowledgement()
            } else {
                main.postDelayed({ startListening() }, 250)
            }
            return
        }
        if (lastReply.isNotBlank() && text.equals(lastReply, ignoreCase = true)) {
            main.postDelayed({ startListening() }, 300)
            return
        }
        processing = true
        updateNotification("তোমার কথা বুঝে উত্তর তৈরি করছি…")
        worker.execute {
            try {
                val provider = getSharedPreferences("nexus_settings", MODE_PRIVATE).getString("provider", "Auto") ?: "Auto"
                val answer = AiClient.ask(this, provider, text)
                lastReply = answer
                main.post {
                    if (destroyed) return@post
                    processing = false
                    updateNotification("NEXUS-এর স্বাভাবিক কণ্ঠ তৈরি হচ্ছে…")
                    worker.execute {
                        try {
                            val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
                            val voice = prefs.getString("neural_voice", "Leda") ?: "Leda"
                            val style = prefs.getString("neural_style", "কোমল, স্বাভাবিক বাংলাদেশি বাংলা উচ্চারণ; কথোপকথনের মতো উষ্ণ ও পরিষ্কার।") ?: ""
                            val audio = NexusNeuralTts.synthesize(this, answer, voice, style)
                            val file = File(cacheDir, "nexus_reply.wav")
                            file.writeBytes(audio)
                            main.post { if (!destroyed) playNeuralAudio(file) }
                        } catch (_: Exception) {
                            main.post {
                                if (destroyed) return@post
                                updateNotification("বিকল্প বাংলা কণ্ঠে উত্তর দিচ্ছে…")
                                speaking = false
                                tts?.speak(answer, TextToSpeech.QUEUE_FLUSH, null, "nexus_hands_free_reply")
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                main.post {
                    processing = false
                    updateNotification("উত্তর পাওয়া যায়নি • আবার বলো")
                    tts?.speak("দুঃখিত, ${e.message ?: "এখন উত্তর দিতে পারছি না"}", TextToSpeech.QUEUE_FLUSH, null, "nexus_hands_free_error")
                }
            }
        }
    }

    private fun speakWakeAcknowledgement() {
        val engine = tts
        if (engine == null) {
            main.postDelayed({ startListening() }, 500)
            return
        }
        val result = engine.speak(
            "হ্যাঁ, বলো—আমি শুনছি।",
            TextToSpeech.QUEUE_FLUSH,
            null,
            "nexus_wake_ack"
        )
        if (result == TextToSpeech.ERROR) {
            updateNotification("NEXUS জেগে উঠেছে • বলো")
            main.postDelayed({ startListening() }, 500)
        }
    }

    private fun playNeuralAudio(file: File) {
        try {
            neuralPlayer?.release()
            val player = MediaPlayer()
            neuralPlayer = player
            player.setDataSource(file.absolutePath)
            player.setOnCompletionListener {
                speaking = false
                neuralPlayer?.release()
                neuralPlayer = null
                updateNotification("“Hey NEXUS” বলো অথবা কথা চালিয়ে যাও")
                main.post { startListening() }
            }
            player.setOnErrorListener { _, _, _ ->
                neuralPlayer?.release()
                neuralPlayer = null
                speaking = false
                main.post { startListening() }
                true
            }
            player.setOnPreparedListener {
                speaking = true
                updateNotification("NEXUS কথা বলছে • বলতে শুরু করলেই থামবে")
                it.start()
                main.postDelayed({ if (!destroyed && speaking) startListening() }, 300)
            }
            player.prepareAsync()
        } catch (_: Exception) {
            neuralPlayer?.release()
            neuralPlayer = null
            speaking = false
            tts?.speak("দুঃখিত, অডিও চালানো যাচ্ছে না।", TextToSpeech.QUEUE_FLUSH, null, "nexus_playback_error")
        }
    }

    private fun stopSpeech() {
        try { neuralPlayer?.stop() } catch (_: Exception) {}
        try { neuralPlayer?.release() } catch (_: Exception) {}
        neuralPlayer = null
        try { tts?.stop() } catch (_: Exception) {}
        speaking = false
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "NEXUS Hands-free", NotificationManager.IMPORTANCE_LOW)
            channel.description = "NEXUS-এর hands-free microphone session"
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }
    private fun buildNotification(message: String): Notification {
        val stopIntent = Intent(this, NexusHandsFreeService::class.java).setAction(ACTION_STOP)
        val stopPending = PendingIntent.getService(this, 1, stopIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val openIntent = packageManager.getLaunchIntentForPackage(packageName)
        val openPending = openIntent?.let { PendingIntent.getActivity(this, 2, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE) }
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, CHANNEL_ID) else Notification.Builder(this)
        builder.setSmallIcon(android.R.drawable.ic_btn_speak_now).setContentTitle("NEXUS Hands-free চালু")
            .setContentText(message).setOngoing(true).addAction(android.R.drawable.ic_media_pause, "বন্ধ", stopPending)
        if (openPending != null) builder.setContentIntent(openPending)
        return builder.build()
    }
    private fun updateNotification(message: String) {
        if (destroyed) return
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIFICATION_ID, buildNotification(message))
    }
    private fun stopSelfWithError(message: String) {
        updateNotification(message)
        main.postDelayed({ stopSelf() }, 900)
    }
    override fun onDestroy() {
        destroyed = true
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_ACTIVE, false).apply()
        main.removeCallbacksAndMessages(null)
        try { recognizer?.cancel(); recognizer?.destroy() } catch (_: Exception) {}
        recognizer = null
        stopSpeech()
        try { tts?.shutdown() } catch (_: Exception) {}
        tts = null
        worker.shutdownNow()
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
}
