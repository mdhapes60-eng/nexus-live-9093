package com.nexus.assistant

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object GitHubTokenClient {
    private fun apiConnection(token: String, url: String, method: String, body: JSONObject? = null): HttpURLConnection {
        return (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 8000
            readTimeout = 15000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
        }
    }

    /** Creates a dedicated repository for a generated project. Requires account-level repository creation permission. */
    fun createRepository(token: String, name: String, description: String = "Generated with NEXUS"): JSONObject {
        require(name.matches(Regex("[A-Za-z0-9_.-]{1,100}"))) { "Repository নামটি ইংরেজি অক্ষর, সংখ্যা, ডট, ড্যাশ বা আন্ডারস্কোরে দাও।" }
        val body = JSONObject().put("name", name).put("description", description)
            .put("private", true).put("auto_init", true)
        val connection = apiConnection(token, "https://api.github.com/user/repos", "POST", body)
        try {
            val status = connection.responseCode
            val raw = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                val message = try { JSONObject(raw).optString("message", "HTTP $status") } catch (_: Exception) { "HTTP $status" }
                throw IllegalStateException("Repository তৈরি হয়নি: $message")
            }
            return JSONObject(raw)
        } finally { connection.disconnect() }
    }

    /** Creates or updates one project file through GitHub's Contents API. */
    fun writeProjectFile(token: String, repository: String, path: String, content: String, message: String, branch: String = "main"): String {
        require(repository.matches(Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+"))) { "Repository owner/name ফরম্যাটে নেই।" }
        require(path.isNotBlank() && !path.startsWith("/") && !path.split("/").any { it == ".." }) { "ফাইলের path নিরাপদ নয়।" }
        val encodedPath = path.split("/").joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        val endpoint = "https://api.github.com/repos/$repository/contents/$encodedPath"
        var existingSha: String? = null
        val lookup = apiConnection(token, endpoint, "GET")
        try {
            val status = lookup.responseCode
            val raw = (if (status in 200..299) lookup.inputStream else lookup.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status in 200..299) existingSha = JSONObject(raw).optString("sha").takeIf { it.isNotBlank() }
            else if (status != 404) {
                val message = try { JSONObject(raw).optString("message", "HTTP $status") } catch (_: Exception) { "HTTP $status" }
                throw IllegalStateException("ফাইলের বর্তমান অবস্থা পড়া যায়নি: $message")
            }
        } finally { lookup.disconnect() }

        val payload = JSONObject().put("message", message)
            .put("content", android.util.Base64.encodeToString(content.toByteArray(Charsets.UTF_8), android.util.Base64.NO_WRAP))
            .put("branch", branch)
        existingSha?.let { payload.put("sha", it) }
        val write = apiConnection(token, endpoint, "PUT", payload)
        try {
            val status = write.responseCode
            val raw = (if (status in 200..299) write.inputStream else write.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                val messageText = try { JSONObject(raw).optString("message", "HTTP $status") } catch (_: Exception) { "HTTP $status" }
                throw IllegalStateException("ফাইল আপলোড হয়নি: $messageText")
            }
            return JSONObject(raw).optJSONObject("commit")?.optString("sha").orEmpty()
        } finally { write.disconnect() }
    }

    /** Returns the newest manual build run for a branch, if GitHub has created one yet. */
    fun latestWorkflowRun(token: String, repository: String, branch: String): JSONObject? {
        require(repository.matches(Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+"))) { "Repository owner/name ফরম্যাটে নেই।" }
        val encodedBranch = java.net.URLEncoder.encode(branch, "UTF-8")
        val endpoint = "https://api.github.com/repos/$repository/actions/runs?branch=$encodedBranch&event=workflow_dispatch&per_page=1"
        val connection = apiConnection(token, endpoint, "GET")
        try {
            val status = connection.responseCode
            val raw = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                val message = try { JSONObject(raw).optString("message", "HTTP $status") } catch (_: Exception) { "HTTP $status" }
                throw IllegalStateException("Build status পাওয়া যায়নি: $message")
            }
            return JSONObject(raw).optJSONArray("workflow_runs")?.optJSONObject(0)
        } finally { connection.disconnect() }
    }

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
