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

    fun userMessage(error: Throwable): String {
        return if (isTransientNetworkFailure(error)) {
            "নেটওয়ার্ক দুর্বল বা সার্ভারে পৌঁছানো যাচ্ছে না। সংযোগ ঠিক হলে আবার চেষ্টা করো; লেখা/চ্যাট সংরক্ষিত আছে।"
        } else error.message ?: "একটি সমস্যা হয়েছে। আবার চেষ্টা করো।"
    }
}
