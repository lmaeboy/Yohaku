package com.example.yomu.data.sync

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.yomu.MainActivity
import com.example.yomu.R
import com.example.yomu.data.PreferencesManager
import com.example.yomu.data.database.ChapterEntity
import com.example.yomu.data.database.YomuDatabase
import com.example.yomu.data.source.SourceManager
import com.example.yomu.domain.Manga
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

import kotlinx.coroutines.flow.first

class ChapterUpdateWorker(
    appContext: Context,
    workerParameters: WorkerParameters
) : CoroutineWorker(appContext, workerParameters) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val database = YomuDatabase.getDatabase(applicationContext)
            val prefs = PreferencesManager(applicationContext)
            val stateStore = NotificationStateStore(applicationContext)
            val sourceManager = SourceManager(applicationContext)
            val savedManga = database.mangaDao().getAllManga().first().filter { it.isFavorite }

            savedManga.forEach { entity ->
                val source = sourceManager.getSourceForUrl(entity.url)
                val urlsToCheck = if (entity.url.startsWith("composite:")) {
                    listOf(entity.url) + entity.url.removePrefix("composite:").split("|").filter { it.isNotBlank() }
                } else {
                    listOf(entity.url)
                }
                val existingChapters = urlsToCheck.flatMap { url ->
                    database.chapterDao().getChaptersList(url)
                }.distinctBy { it.url }
                val existingUrls = existingChapters.mapTo(hashSetOf()) { it.url }
                val manga = Manga(
                    url = entity.url,
                    title = entity.title,
                    coverUrl = entity.coverUrl,
                    author = entity.author,
                    description = entity.description,
                    status = entity.status,
                    isFavorite = entity.isFavorite,
                    tags = entity.tags,
                    releaseDate = entity.releaseDate,
                    hasAnime = entity.hasAnime,
                    isAdult = entity.isAdult,
                    englishTitle = entity.englishTitle,
                    romajiTitle = entity.romajiTitle
                )
                val fetchedChapters = source.getChapterList(manga)
                if (fetchedChapters.isEmpty()) return@forEach

                val newChapters = if (existingChapters.isEmpty()) {
                    emptyList()
                } else {
                    fetchedChapters.filter { it.url !in existingUrls }
                }
                database.chapterDao().insertChapters(
                    fetchedChapters.map { chapter ->
                        ChapterEntity(
                            url = chapter.url,
                            mangaUrl = entity.url,
                            name = chapter.name,
                            chapterNumber = chapter.chapterNumber,
                            dateUpload = chapter.dateUpload
                        )
                    }
                )
                database.chapterDao().updateMangaUrls(entity.url, fetchedChapters.map { it.url })

                val dbChapters = database.chapterDao().getChaptersList(entity.url)
                val unreadUrls = dbChapters.filter { !it.isRead }.mapTo(hashSetOf()) { it.url }
                if (newChapters.isNotEmpty()) {
                    stateStore.addPendingChapterUrls(entity.url, newChapters.map { it.url })
                }
                val pendingUnreadUrls = stateStore.retainOnlyChapterUrls(entity.url, unreadUrls)
                val pendingUnreadChapters = fetchedChapters.filter { it.url in pendingUnreadUrls }

                if (!prefs.areNotificationsEnabled) return@forEach

                val displayTitle = when {
                    prefs.titleLanguage == "English" && entity.englishTitle.isNotBlank() -> entity.englishTitle
                    prefs.titleLanguage == "Romaji" && entity.romajiTitle.isNotBlank() -> entity.romajiTitle
                    else -> entity.title
                }

                if (newChapters.isNotEmpty()) {
                    val chaptersToNotify = pendingUnreadChapters.ifEmpty { newChapters }
                    showNotification(
                        mangaTitle = displayTitle,
                        mangaUrl = entity.url,
                        chapterNames = chaptersToNotify.map { it.name },
                        isReminder = false
                    )
                    stateStore.recordNotificationSent(entity.url)
                } else if (
                    prefs.areUnreadRemindersEnabled &&
                    pendingUnreadChapters.isNotEmpty() &&
                    stateStore.isReminderDue(entity.url, prefs.reminderFrequencyHours)
                ) {
                    showNotification(
                        mangaTitle = displayTitle,
                        mangaUrl = entity.url,
                        chapterNames = pendingUnreadChapters.map { it.name },
                        isReminder = true
                    )
                    stateStore.recordNotificationSent(entity.url)
                }
            }
            Result.success()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            error.printStackTrace()
            Result.retry()
        }
    }

    private fun showNotification(
        mangaTitle: String,
        mangaUrl: String,
        chapterNames: List<String>,
        isReminder: Boolean = false
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        createNotificationChannel()
        val openAppIntent = PendingIntent.getActivity(
            applicationContext,
            mangaUrl.hashCode(),
            Intent(applicationContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val chapterText = if (chapterNames.size == 1) {
            chapterNames.first()
        } else {
            "${chapterNames.first()} and ${chapterNames.size - 1} more"
        }
        val contentTitle = if (isReminder) {
            "Unread new chapter · $mangaTitle"
        } else {
            "New chapter · $mangaTitle"
        }
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.app_icon)
            .setContentTitle(contentTitle)
            .setContentText(chapterText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(chapterText))
            .setContentIntent(openAppIntent)
            .setAutoCancel(true)
            .setOnlyAlertOnce(false)
            .build()

        NotificationManagerCompat.from(applicationContext)
            .notify(mangaUrl.hashCode(), notification)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "New chapters",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Updates for manga in your library"
            }
        )
    }

    private companion object {
        const val CHANNEL_ID = "new_chapters"
    }
}

object ChapterUpdateScheduler {
    private const val UNIQUE_WORK_NAME = "library_chapter_updates"

    fun schedule(context: Context, replace: Boolean = false) {
        val prefs = PreferencesManager(context)
        val intervalHours = if (prefs.areNotificationsEnabled && prefs.areUnreadRemindersEnabled) {
            minOf(4L, prefs.reminderFrequencyHours.toLong()).coerceAtLeast(1L)
        } else {
            4L
        }
        val flexMinutes = (intervalHours * 15L).coerceIn(15L, 60L)

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(true)
            .build()
        val requestBuilder = PeriodicWorkRequestBuilder<ChapterUpdateWorker>(
            intervalHours,
            TimeUnit.HOURS,
            flexMinutes,
            TimeUnit.MINUTES
        )
            .setConstraints(constraints)

        if (replace) {
            requestBuilder.setInitialDelay(15, TimeUnit.MINUTES)
        }

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            if (replace) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP,
            requestBuilder.build()
        )
    }
}
