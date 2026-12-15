package com.nexus.assistant

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.io.File

/**
 * Gemini API neural speech output. Uses the user's existing Gemini key.
 * Returns a standard mono 24 kHz / 16-bit PCM WAV file.
 */
object NexusNeuralTts {
    fun synthesize(context: Context, text: String, voice: String, style: String = "Warm, natural conversational Bengali as spoken in Bangladesh. Clear pronunciation, relaxed pace, expressive but not theatrical.") : ByteArray {
        val cacheKey = MessageDigest.getInstance("SHA-256")
            .digest("$voice|$style|$text".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        val cached = File(context.cacheDir, "nexus_tts_$cacheKey.wav")
        if (cached.isFile && cached.length() > 44) return cached.readBytes()

        val key = KeyVault.read(context, "Gemini")
        if (key.isBlank()) throw IllegalStateException("Neural Voice-এর জন্য Settings-এ Gemini API Key যোগ করো।")
        val models = listOf("gemini-2.5-flash-preview-tts")
        var lastError = "Gemini Neural Voice পাওয়া যায়নি।"
        for (model in models) {
            var connection: HttpURLConnection? = null
            try {
                val endpoint = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
                connection = (endpoint.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 5000
                    readTimeout = 12000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("x-goog-api-key", key)
                }
                val part = JSONObject()
                    .put("text", "Read the following Bengali transcript in this voice style: $style\n\nTranscript:\n$text")
                val body = JSONObject()
                    .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(part))))
                    .put("generationConfig", JSONObject()
                        .put("responseModalities", JSONArray().put("AUDIO"))
                         .put("speechConfig", JSONObject().put("languageCode", "bn-BD").put("voiceConfig",
                            JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", voice)))))
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = connection.responseCode
                val raw = (if (code in 200..299) connection.inputStream else connection.errorStream)
                    .bufferedReader(Charsets.UTF_8).use { it.readText() }
                if (code !in 200..299) {
                    val message = try { JSONObject(raw).optJSONObject("error")?.optString("message") ?: raw.take(240) } catch (_: Exception) { raw.take(240) }
                    throw IllegalStateException("Gemini TTS HTTP $code: $message")
                }
                val parts = JSONObject(raw).optJSONArray("candidates")?.optJSONObject(0)
                    ?.optJSONObject("content")?.optJSONArray("parts") ?: JSONArray()
                var pcm: ByteArray? = null
                for (i in 0 until parts.length()) {
                    val inline = parts.optJSONObject(i)?.optJSONObject("inlineData") ?: continue
                    val data = inline.optString("data")
                    if (data.isNotBlank()) { pcm = Base64.decode(data, Base64.DEFAULT); break }
                }
                val bytes = pcm ?: throw IllegalStateException("Gemini TTS অডিও ফেরত দেয়নি।")
                // Gemini 2.5 preview TTS returns raw 24 kHz mono signed 16-bit PCM.
                val audio = wav(bytes, 24000)
                try { cached.writeBytes(audio) } catch (_: Exception) {}
                return audio
            } catch (e: Exception) {
                lastError = e.message ?: lastError
            } finally {
                connection?.disconnect()
            }
        }
        throw IllegalStateException(lastError)
    }

    private fun wav(pcm: ByteArray, sampleRate: Int): ByteArray {
        val out = ByteArrayOutputStream(44 + pcm.size)
        fun ascii(s: String) { out.write(s.toByteArray(Charsets.US_ASCII)) }
        fun le(value: Int) { out.write(value and 0xff); out.write((value shr 8) and 0xff); out.write((value shr 16) and 0xff); out.write((value shr 24) and 0xff) }
        ascii("RIFF"); le(36 + pcm.size); ascii("WAVE"); ascii("fmt "); le(16)
        out.write(1); out.write(0); out.write(1); out.write(0)
        le(sampleRate); le(sampleRate * 2); out.write(2); out.write(0); out.write(16); out.write(0)
        ascii("data"); le(pcm.size); out.write(pcm)
        return out.toByteArray()
    }
}
