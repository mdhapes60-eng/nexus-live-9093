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
import okhttp3.HttpUrl.Companion.toHttpUrl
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
    @Volatile private var setupCompleted = false
    @Volatile private var audioStartupError: String? = null
    private val setupTimeout = Runnable {
        if (running.get() && !setupCompleted) {
            postStatus("Gemini Live সেটআপের সময় শেষ")
            postError("সার্ভার থেকে setupComplete পাওয়া যায়নি। API Key, মডেল অ্যাক্সেস বা নেটওয়ার্ক পরীক্ষা করো।")
            stop()
        }
    }

    fun connect() {
        if (!running.compareAndSet(false, true)) return
        try {
        setupCompleted = false
        audioStartupError = null
        val key = KeyVault.read(appContext, "Gemini")
        if (key.isBlank()) {
            running.set(false)
            postStatus("Settings-এ Gemini API Key যোগ করো")
            postError("Gemini API Key পাওয়া যায়নি।")
            return
        }
        postStatus("Gemini Live-এর সঙ্গে সংযোগ হচ্ছে…")
        // Build query parameters with HttpUrl (which requires http/https), then
        // pass the resulting WebSocket URL string to OkHttp's WebSocket request.
        val liveUrl = "https://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
            .toHttpUrl()
            .newBuilder()
            .addQueryParameter("key", key)
            .build()
            .toString()
            .replaceFirst("https://", "wss://")
        val request = Request.Builder()
            .url(liveUrl)
            .build()
        socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val setup = JSONObject()
                    .put("model", "models/gemini-4-live")
                    .put("generationConfig", JSONObject()
                        .put("responseModalities", org.json.JSONArray().put("AUDIO"))
                        .put("speechConfig", JSONObject().put("voiceConfig", JSONObject()
                            .put("prebuiltVoiceConfig", JSONObject().put("voiceName", voiceName)))))
                    .put("systemInstruction", JSONObject().put("parts", org.json.JSONArray().put(JSONObject()
                        .put("text", "তুমি NEXUS, একজন স্বাভাবিক, বন্ধুত্বপূর্ণ বাংলা AI সহকারী। ব্যবহারকারী যে ভাষায় কথা বলে সেই ভাষায় সংক্ষিপ্ত ও স্বাভাবিকভাবে উত্তর দাও।"))))
                    .put("inputAudioTranscription", JSONObject())
                    .put("outputAudioTranscription", JSONObject())
                val sent = webSocket.send(JSONObject().put("setup", setup).toString())
                if (!sent) {
                    postStatus("সেটআপ বার্তা পাঠানো যায়নি")
                    postError("Gemini Live WebSocket setup message গ্রহণ করেনি।")
                    stop()
                    return
                }
                postStatus("সার্ভার থেকে Live অনুমোদনের অপেক্ষায়…")
                main.removeCallbacks(setupTimeout)
                main.postDelayed(setupTimeout, 20000)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                try {
                    val root = JSONObject(text)
                    val apiError = root.optJSONObject("error")
                    if (apiError != null) {
                        val code = apiError.optInt("code", 0)
                        val message = apiError.optString("message", "Gemini Live API ত্রুটি")
                        val status = apiError.optString("status", "")
                        main.removeCallbacks(setupTimeout)
                        postStatus("Gemini Live সংযোগ ব্যর্থ")
                        postError(listOf("HTTP/API $code".takeIf { code > 0 }, status.takeIf { it.isNotBlank() }, message).filterNotNull().joinToString(" • "))
                        stop()
                        return
                    }
                    if (root.has("setupComplete")) {
                        setupCompleted = true
                        main.removeCallbacks(setupTimeout)
                        startAudioPipelines()
                        postStatus("লাইভ সংযুক্ত • কথা বলতে পারো")
                        return
                    }
                    val server = root.optJSONObject("serverContent")
                    if (server == null) {
                        val keys = root.keys().asSequence().toList().joinToString(", ")
                        if (!setupCompleted) {
                            postStatus("সার্ভারের উত্তর পাওয়া গেছে; সেটআপ যাচাই হচ্ছে…")
                            if (keys.isBlank()) postError("Gemini Live থেকে ফাঁকা বার্তা এসেছে।")
                        }
                        return
                    }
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
                main.removeCallbacks(setupTimeout)
                stopAudioPipelines()
                running.set(false)
                val http = response?.let { "HTTP ${it.code}: ${it.message}" }
                val message = listOf(http, t.message ?: "WebSocket সংযোগ ব্যর্থ").filterNotNull().joinToString(" • ")
                postStatus("সংযোগ বিচ্ছিন্ন")
                postError(message)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                main.removeCallbacks(setupTimeout)
                stopAudioPipelines()
                running.set(false)
                val detail = "WebSocket বন্ধ • Code $code" + if (reason.isNotBlank()) " • $reason" else ""
                if (!setupCompleted) {
                    postStatus("সার্ভার সেটআপের আগেই সংযোগ বন্ধ করেছে")
                    postError("Gemini Live setupComplete পাঠানোর আগে সংযোগ বন্ধ করেছে। $detail")
                } else {
                    val audioIssue = audioStartupError
                    if (audioIssue != null) {
                        postStatus("মাইক্রোফোন/অডিও চালু হয়নি")
                        postError(audioIssue)
                    } else {
                        postStatus("Live সেশন বন্ধ • Code $code")
                        if (code != 1000 || reason.isNotBlank()) postError("Live সংযোগ বন্ধ হয়েছে। $detail")
                    }
                }
            }
        })
        } catch (e: Exception) {
            main.removeCallbacks(setupTimeout)
            running.set(false)
            stopAudioPipelines()
            postStatus("Gemini Live চালু করা যায়নি")
            postError("Live শুরু করার সময় ত্রুটি: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun startAudioPipelines() {
        if (!running.get() || recorder != null) return
        try {
            val minIn = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val minOut = AudioTrack.getMinBufferSize(24000, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (minIn <= 0 || minOut <= 0) throw IllegalStateException("এই ডিভাইসে প্রয়োজনীয় PCM অডিও ফরম্যাট সমর্থিত নয়")
            val inputFormat = AudioFormat.Builder().setSampleRate(16000)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()
            var input: AudioRecord? = null
            var inputFailure: Exception? = null
            // Some Android devices reject VOICE_COMMUNICATION capture; retry with MIC.
            for (source in listOf(MediaRecorder.AudioSource.VOICE_COMMUNICATION, MediaRecorder.AudioSource.MIC)) {
                try {
                    val candidate = AudioRecord.Builder()
                        .setAudioSource(source)
                        .setAudioFormat(inputFormat)
                        .setBufferSizeInBytes(maxOf(minIn * 2, 6400))
                        .build()
                    if (candidate.state == AudioRecord.STATE_INITIALIZED) {
                        input = candidate
                        break
                    }
                    candidate.release()
                    inputFailure = IllegalStateException("AudioRecord source $source initialize হয়নি")
                } catch (e: Exception) {
                    inputFailure = e
                }
            }
            val audioInput = input ?: throw IllegalStateException(
                "VOICE_COMMUNICATION ও MIC—দুইভাবেই মাইক্রোফোন চালু হয়নি: ${inputFailure?.message ?: "অজানা অডিও ত্রুটি"}"
            )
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

            if (output.state != AudioTrack.STATE_INITIALIZED) {
                audioInput.release()
                output.release()
                throw IllegalStateException("স্পিকার AudioTrack প্রস্তুত হয়নি")
            }
            recorder = audioInput
            player = output
            if (AcousticEchoCanceler.isAvailable()) {
                echoCanceler = AcousticEchoCanceler.create(audioInput.audioSessionId)?.apply { enabled = true }
            }
            output.play()
            audioInput.startRecording()
            if (audioInput.recordingState != android.media.AudioRecord.RECORDSTATE_RECORDING) {
                throw IllegalStateException("মাইক্রোফোন রেকর্ডিং শুরু হয়নি")
            }
            captureThread = Thread({
                val buffer = ByteArray(3200) // 100 ms at 16 kHz, mono PCM16
                while (running.get()) {
                    val count = try { audioInput.read(buffer, 0, buffer.size) } catch (_: Exception) { -1 }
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
            val detail = "অডিও চালু করা যায়নি: ${e.message ?: "ডিভাইস ত্রুটি"}"
            audioStartupError = detail
            postStatus("মাইক্রোফোন/অডিও চালু হয়নি")
            postError(detail)
            stop()
        }
    }

    fun stop() {
        main.removeCallbacks(setupTimeout)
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
