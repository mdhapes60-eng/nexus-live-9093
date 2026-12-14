package com.nexus.assistant

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

object KeyVault {
    private const val PREFS = "nexus_secure_keys"
    private const val ALIAS = "nexus_api_key_v1"
    private fun secretKey(): java.security.Key {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        store.getKey(ALIAS, null)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        return generator.generateKey()
    }
    fun save(context: Context, provider: String, value: String) {
        if (value.isBlank()) { context.getSharedPreferences(PREFS, 0).edit().remove(provider).apply(); return }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val packed = cipher.iv + encrypted
        context.getSharedPreferences(PREFS, 0).edit().putString(provider, Base64.encodeToString(packed, Base64.NO_WRAP)).apply()
    }
    fun read(context: Context, provider: String): String {
        val packed = context.getSharedPreferences(PREFS, 0).getString(provider, null) ?: return ""
        return try {
            val bytes = Base64.decode(packed, Base64.NO_WRAP)
            val iv = bytes.copyOfRange(0, 12)
            val payload = bytes.copyOfRange(12, bytes.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(payload), Charsets.UTF_8)
        } catch (_: Exception) { "" }
    }
}

object AiClient {
    private const val GEMINI_BASE = "https://generativelanguage.googleapis.com/v1beta"

    fun ask(provider: String, key: String, prompt: String): String {
        require(key.isNotBlank()) { "Settings থেকে $provider API Key যোগ করো।" }
        return if (provider == "Groq") askGroq(key, prompt) else askGemini(key, prompt)
    }

    private fun askGemini(key: String, prompt: String): String {
        val models = discoverGeminiModels(key)
        val candidates = (models.sortedBy { modelPriority(it) } + listOf(
            "gemini-3.5-flash-lite", "gemini-2.5-flash", "gemini-2.0-flash"
        )).distinct()
        var lastError = "কোনো উপলভ্য Gemini generateContent মডেল পাওয়া যায়নি।"
        for (model in candidates) {
            try {
                return postGemini(key, model, prompt)
            } catch (e: Exception) {
                lastError = e.message ?: "Gemini মডেল অনুপলভ্য: $model"
            }
        }
        throw IllegalStateException("Gemini-এর কোনো উপলভ্য মডেল কাজ করেনি। শেষ ত্রুটি: $lastError")
    }

    private fun modelPriority(name: String): Int {
        val n = name.lowercase()
        return when {
            "3.5-flash-lite" in n -> 0
            "flash-lite" in n -> 1
            "3.5-flash" in n -> 2
            "2.5-flash" in n -> 3
            "flash" in n -> 4
            "pro" in n -> 5
            else -> 10
        }
    }

    private fun discoverGeminiModels(key: String): List<String> {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL("$GEMINI_BASE/models?key=$key").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"; connectTimeout = 12000; readTimeout = 15000
            }
            if (connection.responseCode !in 200..299) return emptyList()
            val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            val list = json.optJSONArray("models") ?: JSONArray()
            buildList {
                for (i in 0 until list.length()) {
                    val item = list.optJSONObject(i) ?: continue
                    val methods = item.optJSONArray("supportedGenerationMethods") ?: JSONArray()
                    val supportsGenerate = (0 until methods.length()).any { methods.optString(it) == "generateContent" }
                    val name = item.optString("name").removePrefix("models/")
                    if (supportsGenerate && name.isNotBlank()) add(name)
                }
            }
        } catch (_: Exception) {
            emptyList()
        } finally {
            connection?.disconnect()
        }
    }

    private fun postGemini(key: String, model: String, prompt: String): String {
        val endpoint = "$GEMINI_BASE/models/$model:generateContent?key=$key"
        val body = JSONObject().put("contents", JSONArray().put(
            JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))
        ))
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; connectTimeout = 20000; readTimeout = 45000
            doOutput = true; setRequestProperty("Content-Type", "application/json")
        }
        try {
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val stream = if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream
            val response = stream.bufferedReader().use { it.readText() }
            if (connection.responseCode !in 200..299) {
                val detail = try { JSONObject(response).optJSONObject("error")?.optString("message") } catch (_: Exception) { null }
                throw IllegalStateException(detail?.takeIf { it.isNotBlank() } ?: "Gemini সংযোগে সমস্যা (${connection.responseCode})")
            }
            val parts = JSONObject(response).getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts")
            return buildString { for (i in 0 until parts.length()) append(parts.getJSONObject(i).optString("text")) }
                .ifBlank { "Gemini কোনো টেক্সট উত্তর দেয়নি।" }
        } finally { connection.disconnect() }
    }

    private fun askGroq(key: String, prompt: String): String {
        val endpoint = "https://api.groq.com/openai/v1/chat/completions"
        val body = JSONObject()
            .put("model", "llama-3.3-70b-versatile")
            .put("messages", JSONArray()
                .put(JSONObject().put("role", "system").put("content", "তুমি Nexus, একজন সহায়ক বাংলা AI assistant। সংক্ষিপ্ত, পরিষ্কার ও সত্যনিষ্ঠ উত্তর দাও।"))
                .put(JSONObject().put("role", "user").put("content", prompt)))
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; connectTimeout = 20000; readTimeout = 45000
            doOutput = true; setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Authorization", "Bearer $key")
        }
        try {
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val stream = if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream
            val response = stream.bufferedReader().use { it.readText() }
            if (connection.responseCode !in 200..299) {
                val detail = try { JSONObject(response).optJSONObject("error")?.optString("message") } catch (_: Exception) { null }
                throw IllegalStateException(detail?.takeIf { it.isNotBlank() } ?: "Groq সংযোগে সমস্যা (${connection.responseCode})")
            }
            return JSONObject(response).getJSONArray("choices").getJSONObject(0)
                .getJSONObject("message").getString("content")
        } finally { connection.disconnect() }
    }
}
