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


    /** Latest push/manual run for the branch; unlike latestWorkflowRun this includes push events. */
    fun latestWorkflowRunAny(token: String, repository: String, branch: String): JSONObject? {
        val encodedBranch = java.net.URLEncoder.encode(branch, "UTF-8")
        val endpoint = "https://api.github.com/repos/$repository/actions/runs?branch=$encodedBranch&per_page=1"
        val connection = apiConnection(token, endpoint, "GET")
        try {
            val status = connection.responseCode
            val raw = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) throw IllegalStateException("Workflow status পাওয়া যায়নি: HTTP $status")
            return JSONObject(raw).optJSONArray("workflow_runs")?.optJSONObject(0)
        } finally { connection.disconnect() }
    }

    /** Uploads an image without corrupting its binary bytes. */
    fun writeBinaryProjectFile(token: String, repository: String, path: String, bytes: ByteArray, message: String, branch: String = "main"): String {
        require(bytes.isNotEmpty() && bytes.size <= 5 * 1024 * 1024) { "আইকন ৫ MB-এর মধ্যে হতে হবে।" }
        require(path.isNotBlank() && !path.startsWith("/") && !path.split("/").any { it == ".." }) { "ফাইলের path নিরাপদ নয়।" }
        val encodedPath = path.split("/").joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        val endpoint = "https://api.github.com/repos/$repository/contents/$encodedPath"
        var existingSha: String? = null
        val lookup = apiConnection(token, endpoint, "GET")
        try {
            val status = lookup.responseCode
            val raw = (if (status in 200..299) lookup.inputStream else lookup.errorStream)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status in 200..299) existingSha = JSONObject(raw).optString("sha").takeIf { it.isNotBlank() }
            else if (status != 404) throw IllegalStateException("আইকনের পুরোনো ফাইল পড়া যায়নি: HTTP $status")
        } finally { lookup.disconnect() }
        val payload = JSONObject().put("message", message)
            .put("content", android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP))
            .put("branch", branch)
        existingSha?.let { payload.put("sha", it) }
        val write = apiConnection(token, endpoint, "PUT", payload)
        try {
            val status = write.responseCode
            val raw = (if (status in 200..299) write.inputStream else write.errorStream)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) throw IllegalStateException("আইকন আপলোড হয়নি: HTTP $status")
            return JSONObject(raw).optJSONObject("commit")?.optString("sha").orEmpty()
        } finally { write.disconnect() }
    }

    /** Downloads the named Actions artifact and safely extracts the first APK into app-private storage. */
    fun downloadRunApk(token: String, repository: String, runId: Long, destination: java.io.File): java.io.File {
        val api = apiConnection(token, "https://api.github.com/repos/$repository/actions/runs/$runId/artifacts?per_page=100", "GET")
        val artifactUrl: String
        try {
            val status = api.responseCode
            val raw = (if (status in 200..299) api.inputStream else api.errorStream)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) throw IllegalStateException("Build artifact তালিকা পাওয়া যায়নি: HTTP $status")
            val artifacts = JSONObject(raw).optJSONArray("artifacts") ?: org.json.JSONArray()
            var selected: JSONObject? = null
            for (i in 0 until artifacts.length()) {
                val item = artifacts.optJSONObject(i) ?: continue
                if (!item.optBoolean("expired", false) && (item.optString("name") == "nexus-test-apk" || item.optString("name") == "nexus-debug-apk")) {
                    selected = item
                    break
                }
            }
            if (selected == null) throw IllegalStateException("Build সফল হলেও nexus-test-apk artifact পাওয়া যায়নি।")
            artifactUrl = selected.optString("archive_download_url")
            if (artifactUrl.isBlank()) throw IllegalStateException("Artifact download URL পাওয়া যায়নি।")
        } finally { api.disconnect() }

        val request = (URL(artifactUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"; connectTimeout = 15000; readTimeout = 60000; instanceFollowRedirects = false
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        }
        val archiveBytes: ByteArray
        try {
            val status = request.responseCode
            if (status in 300..399) {
                val location = request.getHeaderField("Location") ?: throw IllegalStateException("Artifact redirect পাওয়া যায়নি।")
                request.disconnect()
                val redirected = (URL(location).openConnection() as HttpURLConnection).apply { connectTimeout = 15000; readTimeout = 60000 }
                try {
                    if (redirected.responseCode !in 200..299) throw IllegalStateException("Artifact download ব্যর্থ: HTTP ${redirected.responseCode}")
                    archiveBytes = redirected.inputStream.use { it.readBytes() }
                } finally { redirected.disconnect() }
            } else {
                if (status !in 200..299) throw IllegalStateException("Artifact download ব্যর্থ: HTTP $status")
                archiveBytes = request.inputStream.use { it.readBytes() }
            }
        } finally { request.disconnect() }

        if (archiveBytes.isEmpty() || archiveBytes.size > 150 * 1024 * 1024) throw IllegalStateException("Artifact ফাইল খালি বা ১৫০ MB-এর বেশি।")
        val root = java.io.File(destination, "nexus-artifacts").apply { mkdirs() }
        val projectDir = java.io.File(root, "run-$runId").apply { mkdirs() }
        val apk = java.io.File(projectDir, "app-debug.apk")
        java.util.zip.ZipInputStream(archiveBytes.inputStream()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val name = entry.name.replace('\\\\', '/')
                if (!entry.isDirectory && name.endsWith(".apk", true) && !name.split('/').any { it == ".." }) {
                    val out = java.io.File(projectDir, "app-debug.apk")
                    out.outputStream().use { output -> zip.copyTo(output) }
                    break
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        if (!apk.exists() || apk.length() < 1024) throw IllegalStateException("Artifact ZIP-এ APK পাওয়া যায়নি।")
        return apk
    }

}
