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
    fun ask(provider: String, key: String, prompt: String): String {
        require(key.isNotBlank()) { "Settings থেকে $provider API Key যোগ করো।" }
        val (endpoint, body) = if (provider == "Groq") {
            "https://api.groq.com/openai/v1/chat/completions" to JSONObject()
                .put("model", "llama-3.3-70b-versatile")
                .put("messages", JSONArray().put(JSONObject().put("role", "system").put("content", "তুমি Nexus, একজন সহায়ক বাংলা AI assistant। সংক্ষিপ্ত, পরিষ্কার ও সত্যনিষ্ঠ উত্তর দাও।"))
                    .put(JSONObject().put("role", "user").put("content", prompt)))
        } else {
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent?key=$key" to
                JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
        }
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; connectTimeout = 20000; readTimeout = 45000
            doOutput = true; setRequestProperty("Content-Type", "application/json")
            if (provider == "Groq") setRequestProperty("Authorization", "Bearer $key")
        }
        try {
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val stream = if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream
            val response = stream.bufferedReader().use { it.readText() }
            if (connection.responseCode !in 200..299) {
                val detail = try { JSONObject(response).optJSONObject("error")?.optString("message") } catch (_: Exception) { null }
                throw IllegalStateException(detail?.takeIf { it.isNotBlank() } ?: "AI সংযোগে সমস্যা (${connection.responseCode})")
            }
            val json = JSONObject(response)
            return if (provider == "Groq") json.getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
            else json.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
        } finally { connection.disconnect() }
    }
}