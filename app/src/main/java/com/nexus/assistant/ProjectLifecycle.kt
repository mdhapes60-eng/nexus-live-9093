package com.nexus.assistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Durable lifecycle support for NEXUS-generated projects.
 * Test builds and release builds are deliberately separate states.
 */
object NexusProjectLifecycle {
    private const val PREFS = "nexus_project_lifecycle"

    data class Feedback(
        val projectId: String,
        val version: Int,
        val message: String,
        val createdAt: Long
    )

    fun validateGeneratedFiles(files: List<NexusGeneratedFile>): String? {
        if (files.isEmpty()) return "প্রজেক্টে অন্তত একটি ফাইল থাকতে হবে।"
        if (files.size > 250) return "একটি প্রজেক্টে সর্বোচ্চ ২৫০টি ফাইল রাখা যাবে।"
        val seen = HashSet<String>()
        for (file in files) {
            val path = file.path.replace('\\', '/')
            if (path.isBlank() || path.startsWith("/") || path.split("/").any { it.isBlank() || it == "." || it == ".." }) {
                return "নিরাপদ নয় এমন ফাইল path পাওয়া গেছে: ${file.path}"
            }
            if (path.length > 220 || path.any { it.code < 32 }) return "ফাইল path খুব দীর্ঘ বা অবৈধ: ${file.path}"
            if (!seen.add(path.lowercase())) return "একই path একাধিকবার আছে: ${file.path}"
            if (file.content.length > 1_500_000) return "ফাইলটি ১.৫ MB-এর বেশি: ${file.path}"
        }
        return null
    }

    fun saveSnapshot(context: Context, spec: NexusProjectSpec) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val root = readRoot(prefs.getString("history", "{}"))
        val history = root.optJSONArray(spec.id) ?: JSONArray()
        val snapshot = spec.toJson().put("savedAt", System.currentTimeMillis())
        val last = history.optJSONObject(history.length() - 1)
        if (last == null || last.optInt("version") != spec.version ||
            last.optString("stage") != spec.stage.name ||
            last.optBoolean("finalBuild") != spec.finalBuild ||
            last.optString("description") != spec.description ||
            last.optString("repository") != (spec.repository ?: "null") ||
            last.optString("branch") != spec.branch) {
            history.put(snapshot)
        }
        root.put(spec.id, history)
        prefs.edit().putString("history", root.toString()).apply()
        NexusProjectLedger.save(context, spec)
    }

    fun versions(context: Context, projectId: String): List<JSONObject> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val history = readRoot(prefs.getString("history", "{}")).optJSONArray(projectId) ?: return emptyList()
        return (0 until history.length()).mapNotNull { history.optJSONObject(it) }
    }

    fun addFeedback(context: Context, spec: NexusProjectSpec, message: String): NexusProjectSpec {
        require(message.isNotBlank()) { "পরীক্ষার feedback ফাঁকা রাখা যাবে না।" }
        require(message.length <= 8000) { "Feedback ৮,০০০ অক্ষরের মধ্যে রাখো।" }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val all = readRoot(prefs.getString("feedback", "{}"))
        val list = all.optJSONArray(spec.id) ?: JSONArray()
        list.put(JSONObject()
            .put("version", spec.version)
            .put("message", message.trim())
            .put("createdAt", System.currentTimeMillis()))
        all.put(spec.id, list)
        prefs.edit().putString("feedback", all.toString()).apply()

        return spec.copy(
            stage = NexusBuildStage.DRAFT,
            version = spec.version + 1,
            finalBuild = false
        ).also { saveSnapshot(context, it) }
    }

    fun feedback(context: Context, projectId: String): List<Feedback> {
        val all = readRoot(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("feedback", "{}"))
        val list = all.optJSONArray(projectId) ?: return emptyList()
        return (0 until list.length()).mapNotNull { index ->
            val item = list.optJSONObject(index) ?: return@mapNotNull null
            Feedback(projectId, item.optInt("version"), item.optString("message"), item.optLong("createdAt"))
        }
    }

    fun requestFinalBuild(context: Context, spec: NexusProjectSpec): NexusProjectSpec {
        require(spec.stage == NexusBuildStage.TEST_READY) {
            "Final Build-এর আগে একটি Test Build সফলভাবে প্রস্তুত হতে হবে।"
        }
        return spec.copy(stage = NexusBuildStage.FINAL_REQUESTED, finalBuild = true)
            .also { saveSnapshot(context, it) }
    }

    fun markReleased(context: Context, spec: NexusProjectSpec): NexusProjectSpec {
        require(spec.stage == NexusBuildStage.FINAL_REQUESTED && spec.finalBuild) {
            "ব্যবহারকারীর Final Build অনুমোদন ছাড়া Release করা যাবে না।"
        }
        return spec.copy(stage = NexusBuildStage.RELEASED).also { saveSnapshot(context, it) }
    }

    fun updateStage(context: Context, spec: NexusProjectSpec, next: NexusBuildStage): NexusProjectSpec {
        val allowed = when (spec.stage) {
            NexusBuildStage.DRAFT -> setOf(NexusBuildStage.GENERATING, NexusBuildStage.FAILED)
            NexusBuildStage.GENERATING -> setOf(NexusBuildStage.UPLOADING, NexusBuildStage.FAILED)
            NexusBuildStage.UPLOADING -> setOf(NexusBuildStage.QUEUED, NexusBuildStage.FAILED)
            NexusBuildStage.QUEUED -> setOf(NexusBuildStage.BUILDING, NexusBuildStage.FAILED)
            NexusBuildStage.BUILDING -> setOf(NexusBuildStage.TEST_READY, NexusBuildStage.FAILED)
            NexusBuildStage.TEST_READY -> setOf(NexusBuildStage.FEEDBACK, NexusBuildStage.FINAL_REQUESTED)
            NexusBuildStage.FEEDBACK -> setOf(NexusBuildStage.DRAFT)
            NexusBuildStage.FINAL_REQUESTED -> setOf(NexusBuildStage.RELEASED, NexusBuildStage.FAILED)
            NexusBuildStage.RELEASED, NexusBuildStage.FAILED -> emptySet()
        }
        require(next in allowed) { "এই ধাপে ${spec.stage.name} থেকে ${next.name} যাওয়া যাবে না।" }
        val updated = spec.copy(stage = next, finalBuild = next == NexusBuildStage.FINAL_REQUESTED || next == NexusBuildStage.RELEASED)
        saveSnapshot(context, updated)
        return updated
    }

    private fun readRoot(raw: String?): JSONObject = try {
        JSONObject(raw ?: "{}")
    } catch (_: Exception) {
        JSONObject()
    }
}
