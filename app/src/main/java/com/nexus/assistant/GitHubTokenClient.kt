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

    fun checkRepository(token: String, repository: String): String {
        require(repository.matches(Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+"))) { "owner/repository ফরম্যাটে লিখো।" }
        val connection = (URL("https://api.github.com/repos/$repository").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"; connectTimeout = 7000; readTimeout = 9000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        }
        try {
            val status = connection.responseCode
            val raw = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) throw IllegalStateException(try { JSONObject(raw).optString("message", "HTTP $status") } catch (_: Exception) { "HTTP $status" })
            val json = JSONObject(raw)
            return "Repository OK • ${json.optString("full_name")} • default branch: ${json.optString("default_branch")}"
        } finally { connection.disconnect() }
    }

    fun dispatchWorkflow(token: String, repository: String, workflow: String, ref: String): String {
        require(repository.matches(Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+"))) { "owner/repository ফরম্যাটে লিখো।" }
        require(workflow.isNotBlank() && ref.isNotBlank()) { "Workflow ও branch দিতে হবে।" }
        val endpoint = URL("https://api.github.com/repos/$repository/actions/workflows/${workflow}/dispatches")
        val connection = (endpoint.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; connectTimeout = 7000; readTimeout = 12000; doOutput = true
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            setRequestProperty("Content-Type", "application/json")
        }
        try {
            connection.outputStream.use { it.write(JSONObject().put("ref", ref).toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            if (status !in 200..299) {
                val raw = connection.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                val message = try { JSONObject(raw).optString("message", "HTTP $status") } catch (_: Exception) { "HTTP $status" }
                throw IllegalStateException(message)
            }
            return "Build workflow dispatch করা হয়েছে • $repository • $ref"
        } finally { connection.disconnect() }
    }

}
