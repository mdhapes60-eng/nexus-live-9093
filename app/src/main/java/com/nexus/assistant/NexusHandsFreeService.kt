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
import java.util.concurrent.atomic.AtomicInteger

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
    private val voiceWorker = Executors.newSingleThreadExecutor()
    private val audioQueue = java.util.concurrent.ConcurrentLinkedQueue<File>()
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var neuralPlayer: MediaPlayer? = null
    @Volatile private var activeConversation = false
    @Volatile private var processing = false
    @Volatile private var speaking = false
    @Volatile private var lastReply = ""
    @Volatile private var audioGenerationDone = true
    @Volatile private var audioPlaying = false
    private val pendingVoiceJobs = AtomicInteger(0)
    @Volatile private var listening = false
    @Volatile private var recognizerRetryCount = 0
    @Volatile private var recognizerGeneration = 0
    @Volatile private var recognizerRecoveryPending = false
    @Volatile private var voiceGeneration = 0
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
        val generation = ++recognizerGeneration
        recognizerRecoveryPending = false
        try {
            try { recognizer?.cancel() } catch (_: Exception) {}
            try { recognizer?.destroy() } catch (_: Exception) {}
            recognizer = SpeechRecognizer.createSpeechRecognizer(this).also { speech ->
                speech.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: android.os.Bundle?) {
                        if (generation == recognizerGeneration) {
                            recognizerRetryCount = 0
                            recognizerRecoveryPending = false
                        }
                    }
                    override fun onBeginningOfSpeech() {
                        // Wait for a transcript before interrupting; speech-start can be speaker echo.
                    }
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onError(error: Int) {
                        if (generation != recognizerGeneration) return
                        listening = false
                        if (!destroyed && !processing && !recognizerRecoveryPending) {
                            // Ignore callbacks from replaced recognizers and schedule only one recovery.
                            val delay = (500L shl recognizerRetryCount.coerceAtMost(3)).coerceAtMost(5000L)
                            recognizerRetryCount = (recognizerRetryCount + 1).coerceAtMost(4)
                            recognizerRecoveryPending = true
                            main.postDelayed({
                                if (!destroyed && !processing && generation == recognizerGeneration && recognizerRecoveryPending) {
                                    recognizerRecoveryPending = false
                                    createRecognizer()
                                }
                            }, delay)
                        }
                    }
                    override fun onResults(results: android.os.Bundle?) {
                        if (generation != recognizerGeneration) return
                        listening = false
                        val phrase = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                        handleRecognized(phrase)
                    }
                    override fun onPartialResults(partialResults: android.os.Bundle?) {
                        if (generation != recognizerGeneration) return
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
            listening = false
            if (!recognizerRecoveryPending) {
                recognizerRecoveryPending = true
                main.postDelayed({
                    if (!destroyed && generation == recognizerGeneration && recognizerRecoveryPending) {
                        recognizerRecoveryPending = false
                        createRecognizer()
                    }
                }, 2500)
            }
        }
    }

    private fun startListening() {
        if (destroyed || processing || listening || recognizer == null) return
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
            listening = true
        } catch (_: Exception) {
            listening = false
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
        audioGenerationDone = false
        audioQueue.clear()
        audioPlaying = false
        updateNotification("তোমার কথা বুঝে উত্তর তৈরি করছি…")
        worker.execute {
            try {
                val provider = getSharedPreferences("nexus_settings", MODE_PRIVATE).getString("provider", "Auto") ?: "Auto"
                val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
                val voice = prefs.getString("neural_voice", "Leda") ?: "Leda"
                val style = prefs.getString("neural_style", "কোমল, স্বাভাবিক বাংলাদেশি বাংলা উচ্চারণ; কথোপকথনের মতো উষ্ণ ও পরিষ্কার।") ?: ""
                val prompt = "তুমি NEXUS। বাংলায় সংক্ষিপ্ত, স্বাভাবিক কথোপকথনের উত্তর দাও। অপ্রয়োজনীয় ভূমিকা বাদ দাও। সাধারণ প্রশ্নে ১-৩টি ছোট বাক্যে উত্তর দাও। প্রশ্নের ভাষা বজায় রাখো।\n\nব্যবহারকারীর কথা: $text"
                val pending = StringBuilder()
                var firstToken = true
                val answer = AiClient.askStreaming(this, provider, prompt) { piece ->
                    if (firstToken) {
                        firstToken = false
                        main.post { if (!destroyed) updateNotification("NEXUS উত্তর দিচ্ছে…") }
                    }
                    pending.append(piece)
                    while (true) {
                        val all = pending.toString()
                        val boundary = Regex("[।!?\\n]").find(all) ?: break
                        val chunk = all.substring(0, boundary.range.first + 1).trim()
                        pending.delete(0, boundary.range.last + 1)
                        if (chunk.isNotBlank()) queueNeuralChunk(chunk, voice, style)
                    }
                }
                val tail = pending.toString().trim()
                if (tail.isNotBlank()) queueNeuralChunk(tail, voice, style)
                lastReply = answer
                main.post {
                    if (destroyed) return@post
                    processing = false
                    audioGenerationDone = true
                    updateNotification("স্বাভাবিক বাংলা কণ্ঠ প্রস্তুত হচ্ছে…")
                    playNextNeuralAudio()
                }
            } catch (e: Exception) {
                main.post {
                    processing = false
                    audioGenerationDone = true
                    updateNotification("উত্তর তৈরি হয়নি • ${e.message ?: "আবার বলো"}")
                    playNextNeuralAudio()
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

    private fun queueNeuralChunk(text: String, voice: String, style: String) {
        val generation = voiceGeneration
        pendingVoiceJobs.incrementAndGet()
        voiceWorker.execute {
            try {
                val audio = NexusNeuralTts.synthesize(this, text, voice, style)
                val file = File(cacheDir, "nexus_reply_${System.nanoTime()}.wav")
                file.writeBytes(audio)
                if (!destroyed && generation == voiceGeneration) {
                    audioQueue.add(file)
                    main.post { playNextNeuralAudio() }
                } else {
                    file.delete()
                }
            } catch (e: Exception) {
                main.post {
                    if (!destroyed && generation == voiceGeneration) {
                        updateNotification("স্বাভাবিক কণ্ঠ তৈরি করতে সমস্যা • আবার চেষ্টা করো")
                    }
                }
            } finally {
                pendingVoiceJobs.decrementAndGet()
                main.post { if (!destroyed) playNextNeuralAudio() }
            }
        }
    }

    private fun playNextNeuralAudio() {
        if (destroyed || audioPlaying) return
        val file = audioQueue.poll()
        if (file == null) {
            if (audioGenerationDone && pendingVoiceJobs.get() == 0 && !processing) {
                speaking = false
                updateNotification("“Hey NEXUS” বলো অথবা কথা চালিয়ে যাও")
                startListening()
            }
            return
        }
        try {
            val player = MediaPlayer()
            neuralPlayer = player
            audioPlaying = true
            player.setDataSource(file.absolutePath)
            player.setOnCompletionListener {
                try { it.release() } catch (_: Exception) {}
                if (neuralPlayer === it) neuralPlayer = null
                audioPlaying = false
                speaking = false
                file.delete()
                playNextNeuralAudio()
            }
            player.setOnErrorListener { mp, _, _ ->
                try { mp.release() } catch (_: Exception) {}
                if (neuralPlayer === mp) neuralPlayer = null
                audioPlaying = false
                speaking = false
                file.delete()
                playNextNeuralAudio()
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
            try { neuralPlayer?.release() } catch (_: Exception) {}
            neuralPlayer = null
            audioPlaying = false
            speaking = false
            file.delete()
            playNextNeuralAudio()
        }
    }

    private fun stopSpeech() {
        voiceGeneration++
        audioQueue.clear()
        audioGenerationDone = true
        audioPlaying = false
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
        recognizerGeneration++
        recognizerRecoveryPending = false
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_ACTIVE, false).apply()
        main.removeCallbacksAndMessages(null)
        try { recognizer?.cancel(); recognizer?.destroy() } catch (_: Exception) {}
        recognizer = null
        stopSpeech()
        try { tts?.shutdown() } catch (_: Exception) {}
        tts = null
        worker.shutdownNow()
        voiceWorker.shutdownNow()
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
}
