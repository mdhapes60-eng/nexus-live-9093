package com.nexus.assistant

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object GitHubTokenClient {
    fun verify(token: String): String {
        require(token.isNotBlank()) { "Token ফাঁকা।" }
        val connection = (URL("https://api.github.com/user").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 7000
            readTimeout = 9000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        }
        try {
            val status = connection.responseCode
            val raw = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                val message = try { JSONObject(raw).optString("message", "HTTP $status") } catch (_: Exception) { "HTTP $status" }
                throw IllegalStateException(message)
            }
            val login = JSONObject(raw).optString("login", "GitHub")
            return "Connected • @$login"
        } finally { connection.disconnect() }
    }
}
