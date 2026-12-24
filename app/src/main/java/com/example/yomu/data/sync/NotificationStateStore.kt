package com.example.yomu.data.sync

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import java.security.MessageDigest

class NotificationStateStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("chapter_notification_state", Context.MODE_PRIVATE)

    fun getPendingChapterUrls(mangaUrl: String): Set<String> {
        val key = pendingKey(mangaUrl)
        return prefs.getStringSet(key, emptySet())?.toSet() ?: emptySet()
    }

    fun addPendingChapterUrls(mangaUrl: String, urls: Collection<String>) {
        if (urls.isEmpty()) return
        val key = pendingKey(mangaUrl)
        val updated = HashSet(getPendingChapterUrls(mangaUrl))
        updated.addAll(urls)
        prefs.edit().putStringSet(key, updated).apply()
    }

    fun retainOnlyChapterUrls(mangaUrl: String, validUnreadUrls: Set<String>): Set<String> {
        val key = pendingKey(mangaUrl)
        val current = getPendingChapterUrls(mangaUrl)
        if (current.isEmpty()) return emptySet()
        val retained = current.filterTo(HashSet()) { it in validUnreadUrls }
        if (retained.isEmpty()) {
            prefs.edit()
                .remove(key)
                .remove(lastSentKey(mangaUrl))
                .apply()
        } else if (retained.size != current.size) {
            prefs.edit().putStringSet(key, retained).apply()
        }
        return retained
    }

    fun recordNotificationSent(mangaUrl: String, timestampMs: Long = System.currentTimeMillis()) {
        prefs.edit().putLong(lastSentKey(mangaUrl), timestampMs).apply()
    }

    fun isReminderDue(
        mangaUrl: String,
        frequencyHours: Int,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val lastSent = prefs.getLong(lastSentKey(mangaUrl), 0L)
        if (lastSent <= 0L) return false
        val intervalMs = frequencyHours.coerceAtLeast(1) * 3_600_000L
        val toleranceMs = 15 * 60_000L
        val thresholdMs = (intervalMs - toleranceMs).coerceAtLeast(0L)
        return (nowMs - lastSent) >= thresholdMs
    }

    fun markMangaViewed(mangaUrl: String) {
        val allUrls = buildList {
            add(mangaUrl)
            if (mangaUrl.startsWith("composite:")) {
                addAll(mangaUrl.removePrefix("composite:").split("|").filter { it.isNotBlank() })
            }
        }
        val editor = prefs.edit()
        val manager = NotificationManagerCompat.from(appContext)
        allUrls.forEach { url ->
            editor.remove(pendingKey(url))
            editor.remove(lastSentKey(url))
            manager.cancel(url.hashCode())
        }
        editor.apply()
    }

    private fun pendingKey(mangaUrl: String): String = "pending_${sha256(mangaUrl)}"

    private fun lastSentKey(mangaUrl: String): String = "last_sent_${sha256(mangaUrl)}"

    private fun sha256(value: String): String {
        return MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray())
            .joinToString("") { byte -> "%02x".format(byte) }
    }
}
