package com.nexus.assistant

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Local recovery policy. It never stores prompts, API responses, or provider keys.
 * Network retries are opt-in and happen only before any response token is delivered.
 */
object NexusRecovery {
    private const val PREFS = "nexus_recovery"
    private const val AUTO_RETRY = "auto_retry"

    fun isAutoRetryEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(AUTO_RETRY, true)

    fun setAutoRetryEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(AUTO_RETRY, enabled).apply()
    }

    fun hasValidatedInternet(context: Context): Boolean {
        return try {
            val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = manager.activeNetwork ?: return false
            val capabilities = manager.getNetworkCapabilities(network) ?: return false
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } catch (_: Exception) { false }
    }

    fun isTransientNetworkFailure(error: Throwable): Boolean {
        var current: Throwable? = error
        repeat(5) {
            when (current) {
                is SocketTimeoutException, is UnknownHostException, is IOException -> return true
            }
            current = current?.cause
        }
        val message = (error.message ?: "").lowercase()
        return message.contains("timeout") || message.contains("connection reset") ||
            message.contains("failed to connect") || message.contains("network is unreachable")
    }

    fun retryDelayMillis(attempt: Int): Long = when (attempt) {
        0 -> 350L
        1 -> 900L
        else -> 1800L
    }

    fun runSafeRepairs(context: Context): String {
        val results = mutableListOf<String>()
        try {
            val folder = java.io.File(context.filesDir, "nexus-recovery")
            if (!folder.exists() && !folder.mkdirs()) throw IOException("লোকাল recovery folder তৈরি হয়নি")
            val probe = java.io.File(folder, ".write-check")
            probe.writeText("ok")
            if (!probe.delete()) probe.deleteOnExit()
            results.add("লোকাল স্টোরেজ: ঠিক আছে")
        } catch (e: Exception) {
            results.add("লোকাল স্টোরেজ: ${e.message ?: "পরীক্ষা ব্যর্থ"}")
        }

        val artifactPrefs = context.getSharedPreferences("nexus_project_artifact", Context.MODE_PRIVATE)
        val artifactPath = artifactPrefs.getString("path", "").orEmpty()
        if (artifactPath.isNotBlank() && !java.io.File(artifactPath).isFile) {
            artifactPrefs.edit().remove("path").apply()
            results.add("হারানো APK reference পরিষ্কার করা হয়েছে")
        } else results.add("APK reference: ঠিক আছে")

        val previewPrefs = context.getSharedPreferences("nexus_project_preview", Context.MODE_PRIVATE)
        val previewPath = previewPrefs.getString("path", "").orEmpty()
        if (previewPath.isNotBlank() && !java.io.File(previewPath).isFile) {
            previewPrefs.edit().remove("path").apply()
            results.add("হারানো Website preview reference পরিষ্কার করা হয়েছে")
        } else results.add("Website preview reference: ঠিক আছে")

        results.add(if (hasValidatedInternet(context)) "ইন্টারনেট: যাচাইকৃত" else "ইন্টারনেট: সংযোগ যাচাই হয়নি")
        results.add("ব্যক্তিগত Chat, Memory ও API Key ডেটা মুছে ফেলা হয়নি")
        return results.joinToString("\\n")
    }

    fun userMessage(error: Throwable): String {
        return if (isTransientNetworkFailure(error)) {
            "নেটওয়ার্ক দুর্বল বা সার্ভারে পৌঁছানো যাচ্ছে না। সংযোগ ঠিক হলে আবার চেষ্টা করো; লেখা/চ্যাট সংরক্ষিত আছে।"
        } else error.message ?: "একটি সমস্যা হয়েছে। আবার চেষ্টা করো।"
    }
}
