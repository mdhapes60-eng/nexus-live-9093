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

data class AiAttachment(val name:String,val mimeType:String,val data:ByteArray)

object AiClient {
    @Volatile private var activeStreamConnection: HttpURLConnection? = null

    fun cancelCurrentStream() { activeStreamConnection?.disconnect() }
    val providers = listOf("Auto", "Gemini", "Groq", "OpenAI", "Claude", "Grok", "OpenRouter")
    private data class Endpoint(val base: String, val fixedModel: String? = null)

    fun ask(context: Context, preferred: String, prompt: String): String {
        val fastOrder = listOf("Groq", "Gemini", "OpenAI", "Grok", "OpenRouter", "Claude")
        val order = if (preferred == "Auto") fastOrder else listOf(preferred) + fastOrder.filter { it != preferred }
        val errors = mutableListOf<String>()
        for (provider in order) {
            val key = KeyVault.read(context, provider)
            if (key.isBlank()) continue
            try {
                return when (provider) {
                    "Gemini" -> askGemini(key, prompt)
                    "Claude" -> askClaude(key, prompt)
                    else -> askOpenAiCompatible(provider, key, prompt)
                }
            } catch (e: Exception) {
                errors.add("$provider: ${e.message ?: "সংযোগ ব্যর্থ"}")
            }
        }
        if (errors.isEmpty()) throw IllegalStateException("Settings-এ অন্তত একটি Provider-এর API Key যোগ করো।")
        throw IllegalStateException("কোনো AI Provider উত্তর দিতে পারেনি। " + errors.joinToString(" | ").take(900))
    }


    fun askStreaming(context: Context, preferred: String, prompt: String, attachments: List<AiAttachment> = emptyList(), onChunk: (String) -> Unit): String {
        val fastOrder = if (attachments.isNotEmpty()) listOf("Gemini") else listOf("Groq", "Gemini", "OpenAI", "Grok", "OpenRouter", "Claude")
        val order = if (preferred == "Auto" || attachments.isNotEmpty()) fastOrder else listOf(preferred) + fastOrder.filter { it != preferred }
        val errors = mutableListOf<String>()
        for (provider in order) {
            val key = KeyVault.read(context, provider)
            if (key.isBlank()) continue
            var attempt = 0
            while (true) {
                val received = StringBuilder()
                try {
                    streamProvider(provider, key, prompt, attachments) { piece ->
                        received.append(piece)
                        onChunk(piece)
                    }
                    if (received.isNotEmpty()) return received.toString()
                    throw IllegalStateException("খালি উত্তর এসেছে")
                } catch (e: Exception) {
                    if (received.isNotEmpty()) throw IllegalStateException("স্ট্রিম মাঝপথে বন্ধ হয়েছে: ${e.message ?: "সংযোগ সমস্যা"}")
                    val canRetry = attempt == 0 && NexusRecovery.isAutoRetryEnabled(context) &&
                        NexusRecovery.isTransientNetworkFailure(e)
                    if (canRetry) {
                        try { Thread.sleep(NexusRecovery.retryDelayMillis(attempt)) } catch (_: InterruptedException) {
                            Thread.currentThread().interrupt()
                            throw IllegalStateException("অনুরোধ বাতিল করা হয়েছে।")
                        }
                        attempt++
                        continue
                    }
                    errors.add("$provider: ${e.message ?: "সংযোগ ব্যর্থ"}")
                    break
                }
            }
        }
        if (errors.isEmpty()) throw IllegalStateException("Settings-এ অন্তত একটি Provider-এর API Key যোগ করো।")
        throw IllegalStateException("কোনো AI Provider উত্তর দিতে পারেনি। " + errors.joinToString(" | ").take(900))
    }

    // Only rotate models for API/model availability errors. Network failures should
    // move to the next provider immediately instead of waiting through every model.
    private fun shouldTryAlternateModel(error: Exception): Boolean {
        val message = (error.message ?: "").lowercase()
        return message.contains("404") ||
            message.contains("429") ||
            message.contains("rate limit") ||
            message.contains("quota") ||
            message.contains("resource_exhausted") ||
            (message.contains("model") && (
                message.contains("not found") ||
                message.contains("not supported") ||
                message.contains("unavailable") ||
                message.contains("does not exist") ||
                message.contains("invalid")
            ))
    }

    private fun streamProvider(provider: String, key: String, prompt: String, attachments: List<AiAttachment> = emptyList(), onChunk: (String) -> Unit) {
        when (provider) {
            "Gemini" -> {
                val models = listOf("gemini-2.5-flash", "gemini-2.0-flash", "gemini-3.5-flash-lite")
                var last = "কোনো Gemini মডেল পাওয়া যায়নি।"
                for (model in models) {
                  var emitted = false
                  try {
                    val parts = JSONArray().put(JSONObject().put("text", prompt))
                    attachments.forEach { file -> parts.put(JSONObject().put("inlineData", JSONObject().put("mimeType", file.mimeType).put("data", Base64.encodeToString(file.data, Base64.NO_WRAP)))) }
                    val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", parts)))
                    streamSse(URL("https://generativelanguage.googleapis.com/v1beta/models/$model:streamGenerateContent?alt=sse&key=$key"), body, emptyMap(), { piece -> emitted = true; onChunk(piece) }) { json ->
                        val parts = json.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts") ?: JSONArray()
                        buildString { for (i in 0 until parts.length()) append(parts.optJSONObject(i)?.optString("text").orEmpty()) }
                    }
                    return
                  } catch (e: Exception) { if (emitted || !shouldTryAlternateModel(e)) throw e; last = e.message ?: last }
                }
                throw IllegalStateException(last)
            }
            "Claude" -> {
                val models = listOf("claude-3-5-haiku-latest", "claude-3-7-sonnet-latest")
                var last = "Claude সংযোগ ব্যর্থ।"
                for (model in models) {
                  var emitted = false
                  try {
                    val body = JSONObject().put("model", model).put("max_tokens", 1200).put("stream", true)
                        .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
                    streamSse(URL("https://api.anthropic.com/v1/messages"), body,
                        mapOf("x-api-key" to key, "anthropic-version" to "2023-06-01"), { piece -> emitted = true; onChunk(piece) }) { json ->
                        if (json.optString("type") == "content_block_delta") json.optJSONObject("delta")?.optString("text").orEmpty() else ""
                    }
                    return
                  } catch (e: Exception) { if (emitted || !shouldTryAlternateModel(e)) throw e; last = e.message ?: last }
                }
                throw IllegalStateException(last)
            }
            else -> {
                val base = when (provider) {
                    "Groq" -> "https://api.groq.com/openai/v1"
                    "OpenAI" -> "https://api.openai.com/v1"
                    "Grok" -> "https://api.x.ai/v1"
                    "OpenRouter" -> "https://openrouter.ai/api/v1"
                    else -> throw IllegalArgumentException("অজানা Provider: $provider")
                }
                val models = when (provider) {
                    "Groq" -> listOf("llama-3.1-8b-instant", "llama-3.3-70b-versatile")
                    "OpenAI" -> listOf("gpt-4.1-mini", "gpt-4o-mini")
                    "Grok" -> listOf("grok-3-mini", "grok-2-latest")
                    else -> listOf("openrouter/auto")
                }
                var last = "কোনো মডেল পাওয়া যায়নি।"
                for (model in models) {
                  var emitted = false
                  try {
                    val body = JSONObject().put("model", model).put("stream", true).put("messages", JSONArray()
                        .put(JSONObject().put("role", "system").put("content", "তুমি Nexus, একজন সহায়ক বাংলা AI assistant। সংক্ষিপ্ত, পরিষ্কার ও সত্যনিষ্ঠ উত্তর দাও।"))
                        .put(JSONObject().put("role", "user").put("content", prompt)))
                    val headers = mutableMapOf("Authorization" to "Bearer $key")
                    if (provider == "OpenRouter") {
                        headers["HTTP-Referer"] = "https://github.com/mdhapes60-eng/nexus-live-9093"
                        headers["X-Title"] = "NEXUS"
                    }
                    streamSse(URL("$base/chat/completions"), body, headers, { piece -> emitted = true; onChunk(piece) }) { json ->
                        json.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("delta")?.optString("content").orEmpty()
                    }
                    return
                  } catch (e: Exception) { if (emitted || !shouldTryAlternateModel(e)) throw e; last = e.message ?: last }
                }
                throw IllegalStateException(last)
            }
        }
    }

    private fun <T> streamSse(url: URL, body: JSONObject, headers: Map<String, String>, onChunk: (String) -> Unit, extract: (JSONObject) -> T) {
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; connectTimeout = 5000; readTimeout = 30000; doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "text/event-stream")
            headers.forEach { (name, value) -> setRequestProperty(name, value) }
        }
        activeStreamConnection = conn
        try {
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode !in 200..299) {
                val raw = (conn.errorStream ?: conn.inputStream).bufferedReader().use { it.readText() }
                val message = try { JSONObject(raw).optJSONObject("error")?.optString("message") ?: raw.take(300) } catch (_: Exception) { raw.take(300) }
                throw IllegalStateException(message.ifBlank { "HTTP ${conn.responseCode}" })
            }
            conn.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.forEach { line ->
                    if (!line.startsWith("data:")) return@forEach
                    val data = line.removePrefix("data:").trim()
                    if (data.isBlank() || data == "[DONE]") return@forEach
                    val json = try { JSONObject(data) } catch (_: Exception) { return@forEach }
                    val piece = extract(json)
                    if (piece is String && piece.isNotEmpty()) onChunk(piece)
                }
            }
        } finally {
            if (activeStreamConnection === conn) activeStreamConnection = null
            conn.disconnect()
        }
    }

    private fun askGemini(key: String, prompt: String): String {
        val candidates = listOf("gemini-2.0-flash", "gemini-2.5-flash", "gemini-3.5-flash-lite")
        var last = "কোনো Gemini মডেল পাওয়া যায়নি।"
        for (model in candidates) try {
            val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$key")
            val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            return request(url, body, emptyMap()) { json ->
                val parts = json.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
                buildString { for (i in 0 until parts.length()) append(parts.getJSONObject(i).optString("text")) }
            }
        } catch (e: Exception) { last = e.message ?: last }
        throw IllegalStateException(last)
    }

    private fun discoverGeminiModels(key: String): List<String> {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL("https://generativelanguage.googleapis.com/v1beta/models?key=$key").openConnection() as HttpURLConnection)
            conn.connectTimeout = 3500; conn.readTimeout = 5000
            if (conn.responseCode !in 200..299) emptyList() else {
                val arr = JSONObject(conn.inputStream.bufferedReader().use { it.readText() }).optJSONArray("models") ?: JSONArray()
                buildList {
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        val methods = item.optJSONArray("supportedGenerationMethods") ?: JSONArray()
                        if ((0 until methods.length()).any { methods.optString(it) == "generateContent" })
                            item.optString("name").removePrefix("models/").takeIf { it.isNotBlank() }?.let(::add)
                    }
                }
            }
        } catch (_: Exception) { emptyList() } finally { conn?.disconnect() }
    }

    private fun askOpenAiCompatible(provider: String, key: String, prompt: String): String {
        val base = when (provider) {
            "Groq" -> "https://api.groq.com/openai/v1"
            "OpenAI" -> "https://api.openai.com/v1"
            "Grok" -> "https://api.x.ai/v1"
            "OpenRouter" -> "https://openrouter.ai/api/v1"
            else -> throw IllegalArgumentException("অজানা Provider: $provider")
        }
        val fallback = when (provider) {
            "Groq" -> listOf("llama-3.1-8b-instant", "llama-3.3-70b-versatile")
            "OpenAI" -> listOf("gpt-4.1-mini", "gpt-4o-mini")
            "Grok" -> listOf("grok-3-mini", "grok-2-latest")
            else -> listOf("openrouter/auto")
        }
        var last = "কোনো মডেল পাওয়া যায়নি।"
        for (model in fallback) try {
            val body = JSONObject().put("model", model).put("messages", JSONArray()
                .put(JSONObject().put("role", "system").put("content", "তুমি Nexus, একজন সহায়ক বাংলা AI assistant। সংক্ষিপ্ত, পরিষ্কার ও সত্যনিষ্ঠ উত্তর দাও।"))
                .put(JSONObject().put("role", "user").put("content", prompt)))
            val headers = mutableMapOf("Authorization" to "Bearer $key")
            if (provider == "OpenRouter") {
                headers["HTTP-Referer"] = "https://github.com/mdhapes60-eng/nexus-live-9093"
                headers["X-Title"] = "NEXUS"
            }
            return request(URL("$base/chat/completions"), body, headers) { json ->
                json.getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
            }
        } catch (e: Exception) { last = e.message ?: last }
        throw IllegalStateException(last)
    }

    private fun discoverOpenAiModels(base: String, key: String): List<String> {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL("$base/models").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"; connectTimeout = 3500; readTimeout = 5000
                setRequestProperty("Authorization", "Bearer $key")
            }
            if (conn.responseCode !in 200..299) return emptyList()
            val arr = JSONObject(conn.inputStream.bufferedReader().use { it.readText() }).optJSONArray("data") ?: JSONArray()
            buildList {
                for (i in 0 until arr.length()) {
                    val id = arr.optJSONObject(i)?.optString("id") ?: continue
                    if (id.isNotBlank() && !id.contains("embed") && !id.contains("moderation") && !id.contains("audio"))
                        add(id)
                }
            }
        } catch (_: Exception) { emptyList() } finally { conn?.disconnect() }
    }

    private fun askClaude(key: String, prompt: String): String {
        val candidates = listOf("claude-3-5-haiku-latest", "claude-3-7-sonnet-latest")
        var last = "কোনো Claude মডেল পাওয়া যায়নি।"
        for (model in candidates) try {
            val body = JSONObject().put("model", model).put("max_tokens", 1200)
                .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
            return request(URL("https://api.anthropic.com/v1/messages"), body,
                mapOf("x-api-key" to key, "anthropic-version" to "2023-06-01")) { json ->
                val content = json.getJSONArray("content")
                buildString { for (i in 0 until content.length()) append(content.getJSONObject(i).optString("text")) }
            }
        } catch (e: Exception) { last = e.message ?: last }
        throw IllegalStateException(last)
    }

    private fun discoverClaudeModels(key: String): List<String> {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL("https://api.anthropic.com/v1/models").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"; connectTimeout = 9000; readTimeout = 12000
                setRequestProperty("x-api-key", key); setRequestProperty("anthropic-version", "2023-06-01")
            }
            if (conn.responseCode !in 200..299) return emptyList()
            val arr = JSONObject(conn.inputStream.bufferedReader().use { it.readText() }).optJSONArray("data") ?: JSONArray()
            buildList { for (i in 0 until arr.length()) arr.optJSONObject(i)?.optString("id")?.takeIf { it.isNotBlank() }?.let(::add) }
        } catch (_: Exception) { emptyList() } finally { conn?.disconnect() }
    }

    private fun priority(id: String): Int {
        val n = id.lowercase()
        return when {
            "flash-lite" in n || "haiku" in n || "mini" in n -> 0
            "flash" in n -> 1
            "grok-3" in n || "gpt-4.1" in n -> 2
            "sonnet" in n || "70b" in n -> 3
            "pro" in n || "opus" in n -> 5
            else -> 4
        }
    }

    private fun <T> request(url: URL, body: JSONObject, headers: Map<String, String>, parse: (JSONObject) -> T): T {
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; connectTimeout = 3500; readTimeout = 12000; doOutput = true
            setRequestProperty("Content-Type", "application/json")
            headers.forEach { (name, value) -> setRequestProperty(name, value) }
        }
        try {
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
            val raw = stream.bufferedReader().use { it.readText() }
            if (conn.responseCode !in 200..299) {
                val message = try {
                    val error = JSONObject(raw).optJSONObject("error")
                    error?.optString("message")?.takeIf { !it.isNullOrBlank() }
                        ?: JSONObject(raw).optString("message").takeIf { it.isNotBlank() }
                } catch (_: Exception) { null }
                throw IllegalStateException(message ?: "HTTP ${conn.responseCode}")
            }
            return parse(JSONObject(raw))
        } finally { conn.disconnect() }
    }
}
