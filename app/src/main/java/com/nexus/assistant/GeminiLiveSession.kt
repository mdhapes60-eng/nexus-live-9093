package com.nexus.assistant

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.os.Handler
import android.os.Looper
import android.util.Base64
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Gemini native-audio Live API session.
 * Audio is streamed as PCM16 mono 16 kHz; model audio is played as PCM16 mono 24 kHz.
 * The session is foreground-screen scoped and must be explicitly stopped by the user.
 */
class GeminiLiveSession(
    context: Context,
    private val voiceName: String,
    private val onStatus: (String) -> Unit,
    private val onTranscript: (String, Boolean) -> Unit,
    private val onError: (String) -> Unit
) {
    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val running = AtomicBoolean(false)
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    @Volatile private var socket: WebSocket? = null
    @Volatile private var recorder: AudioRecord? = null
    @Volatile private var player: AudioTrack? = null
    @Volatile private var echoCanceler: AcousticEchoCanceler? = null
    @Volatile private var captureThread: Thread? = null

    fun connect() {
        if (!running.compareAndSet(false, true)) return
        val key = KeyVault.read(appContext, "Gemini")
        if (key.isBlank()) {
            running.set(false)
            postStatus("Settings-এ Gemini API Key যোগ করো")
            postError("Gemini API Key পাওয়া যায়নি।")
            return
        }
        postStatus("Gemini Live-এর সঙ্গে সংযোগ হচ্ছে…")
        val request = Request.Builder()
            .url("wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent")
            .addHeader("x-goog-api-key", key)
            .build()
        socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val setup = JSONObject()
                    .put("model", "models/gemini-2.5-flash-native-audio-preview-12-2025")
                    .put("generationConfig", JSONObject()
                        .put("responseModalities", org.json.JSONArray().put("AUDIO"))
                        .put("speechConfig", JSONObject().put("voiceConfig", JSONObject()
                            .put("prebuiltVoiceConfig", JSONObject().put("voiceName", voiceName)))))
                    .put("systemInstruction", JSONObject().put("parts", org.json.JSONArray().put(JSONObject()
                        .put("text", "তুমি NEXUS, একজন স্বাভাবিক, বন্ধুত্বপূর্ণ বাংলা AI সহকারী। ব্যবহারকারী যে ভাষায় কথা বলে সেই ভাষায় সংক্ষিপ্ত ও স্বাভাবিকভাবে উত্তর দাও।"))))
                    .put("inputAudioTranscription", JSONObject())
                    .put("outputAudioTranscription", JSONObject())
                webSocket.send(JSONObject().put("setup", setup).toString())
                postStatus("সেশন সেটআপ হচ্ছে…")
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                try {
                    val root = JSONObject(text)
                    if (root.has("setupComplete")) {
                        startAudioPipelines()
                        postStatus("লাইভ সংযুক্ত • কথা বলতে পারো")
                        return
                    }
                    val server = root.optJSONObject("serverContent") ?: return
                    val inputText = server.optJSONObject("inputTranscription")?.optString("text").orEmpty()
                    if (inputText.isNotBlank()) postTranscript(inputText, true)
                    val outputText = server.optJSONObject("outputTranscription")?.optString("text").orEmpty()
                    if (outputText.isNotBlank()) postTranscript(outputText, false)

                    if (server.optBoolean("interrupted", false)) {
                        try { player?.pause(); player?.flush(); player?.play() } catch (_: Exception) {}
                        postStatus("তুমি কথা বলছ…")
                    }
                    val parts = server.optJSONObject("modelTurn")?.optJSONArray("parts")
                    if (parts != null) {
                        for (i in 0 until parts.length()) {
                            val inline = parts.optJSONObject(i)?.optJSONObject("inlineData") ?: continue
                            val encoded = inline.optString("data")
                            if (encoded.isNotBlank()) {
                                val pcm = Base64.decode(encoded, Base64.DEFAULT)
                                val track = player
                                if (track != null && running.get()) track.write(pcm, 0, pcm.size)
                            }
                        }
                    }
                    if (server.optBoolean("turnComplete", false)) postStatus("শুনছি • তুমি কথা বলতে পারো")
                    if (root.has("goAway")) postStatus("সার্ভার সেশন শেষ করতে যাচ্ছে; পুনরায় সংযোগ প্রয়োজন হতে পারে।")
                } catch (e: Exception) {
                    postError("Live ডেটা পড়তে সমস্যা: ${e.message ?: "অজানা ত্রুটি"}")
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                stopAudioPipelines()
                running.set(false)
                val message = t.message ?: "WebSocket সংযোগ ব্যর্থ"
                postStatus("সংযোগ বিচ্ছিন্ন")
                postError(message)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                stopAudioPipelines()
                running.set(false)
                postStatus("Live সেশন বন্ধ")
            }
        })
    }

    private fun startAudioPipelines() {
        if (!running.get() || recorder != null) return
        try {
            val minIn = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val minOut = AudioTrack.getMinBufferSize(24000, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (minIn <= 0 || minOut <= 0) throw IllegalStateException("এই ডিভাইসে প্রয়োজনীয় PCM অডিও ফরম্যাট সমর্থিত নয়")
            val input = AudioRecord.Builder()
                .setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
                .setAudioFormat(AudioFormat.Builder().setSampleRate(16000)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(maxOf(minIn * 2, 6400))
                .build()
            val output = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(24000)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(maxOf(minOut * 2, 9600))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            recorder = input
            player = output
            if (AcousticEchoCanceler.isAvailable()) {
                echoCanceler = AcousticEchoCanceler.create(input.audioSessionId)?.apply { enabled = true }
            }
            output.play()
            input.startRecording()
            captureThread = Thread({
                val buffer = ByteArray(3200) // 100 ms at 16 kHz, mono PCM16
                while (running.get()) {
                    val count = try { input.read(buffer, 0, buffer.size) } catch (_: Exception) { -1 }
                    if (count > 0 && running.get()) {
                        val audio = Base64.encodeToString(buffer.copyOf(count), Base64.NO_WRAP)
                        val payload = JSONObject().put("realtimeInput", JSONObject().put("audio",
                            JSONObject().put("mimeType", "audio/pcm;rate=16000").put("data", audio)))
                        if (socket?.send(payload.toString()) != true) {
                            postStatus("অডিও পাঠানো যাচ্ছে না…")
                            break
                        }
                    } else if (count < 0 && running.get()) {
                        postError("মাইক্রোফোন থেকে অডিও পাওয়া যাচ্ছে না")
                        break
                    }
                }
            }, "Nexus-Gemini-Live-Mic").also { it.start() }
        } catch (e: Exception) {
            postError("অডিও চালু করা যায়নি: ${e.message ?: "ডিভাইস ত্রুটি"}")
            stop()
        }
    }

    fun stop() {
        if (!running.getAndSet(false)) {
            stopAudioPipelines()
            return
        }
        try { socket?.close(1000, "User ended session") } catch (_: Exception) {}
        socket = null
        stopAudioPipelines()
        postStatus("Live সেশন বন্ধ")
    }

    private fun stopAudioPipelines() {
        try { recorder?.stop() } catch (_: Exception) {}
        try { recorder?.release() } catch (_: Exception) {}
        recorder = null
        try { player?.pause(); player?.flush(); player?.stop() } catch (_: Exception) {}
        try { player?.release() } catch (_: Exception) {}
        player = null
        try { echoCanceler?.release() } catch (_: Exception) {}
        echoCanceler = null
        captureThread = null
    }

    private fun postStatus(value: String) = main.post { onStatus(value) }
    private fun postTranscript(value: String, isInput: Boolean) = main.post { onTranscript(value, isInput) }
    private fun postError(value: String) = main.post { onError(value) }
}
