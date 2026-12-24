package com.example.yomu.data.download

import android.content.Context
import android.net.Uri
import com.example.yomu.domain.Chapter
import com.example.yomu.domain.Page
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class ChapterDownloadProgress(
    val completedPages: Int,
    val totalPages: Int
) {
    val fraction: Float
        get() = if (totalPages == 0) 0f else completedPages.toFloat() / totalPages.toFloat()
}

class ChapterDownloadManager(context: Context) {
    private val rootDirectory = File(context.filesDir, "manga_downloads")
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
    val changes: StateFlow<Long> = downloadChanges.asStateFlow()

    suspend fun downloadChapter(
        chapter: Chapter,
        pages: List<Page>,
        onProgress: (ChapterDownloadProgress) -> Unit = {}
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            require(pages.isNotEmpty()) { "No pages were found for this chapter." }

            val chapterDirectory = chapterDirectory(chapter.mangaUrl, chapter.url)
            if (chapterDirectory.exists()) chapterDirectory.deleteRecursively()
            check(chapterDirectory.mkdirs()) { "Could not create the chapter download folder." }

            try {
                pages.sortedBy { it.index }.forEachIndexed { index, page ->
                    val imageUrl = page.imageUrl ?: error("Page ${index + 1} has no image URL.")
                    val temporaryFile = File(chapterDirectory, "page_${index.toString().padStart(4, '0')}.part")
                    val finalFile = File(chapterDirectory, "page_${index.toString().padStart(4, '0')}.img")

                    val candidateUrls = buildList {
                        add(imageUrl)
                        val parsed = imageUrl.toHttpUrlOrNull()
                        val isMangaDexUrl = parsed != null && parsed.host != "uploads.mangadex.org" && (
                            parsed.host.contains("mangadex.network") ||
                                parsed.encodedPath.startsWith("/data/") ||
                                parsed.encodedPath.startsWith("/data-saver/")
                            )
                        if (isMangaDexUrl && parsed != null) {
                            add(
                                parsed.newBuilder()
                                    .scheme("https")
                                    .host("uploads.mangadex.org")
                                    .port(443)
                                    .build()
                                    .toString()
                            )
                        }
                        page.fallbackImageUrl?.takeIf { it.isNotBlank() }?.let { add(it) }
                    }.distinct()

                    var lastFailure: Throwable? = null
                    var saved = false
                    for (candidateUrl in candidateUrls) {
                        val isMangaDex = candidateUrl.contains("mangadex") ||
                            chapter.url.contains("mangadex")
                        val referer = if (isMangaDex) {
                            "https://mangadex.org/"
                        } else {
                            "https://weebcentral.com/"
                        }
                        val userAgent = if (isMangaDex) {
                            "Yohaku/1.2 (Android)"
                        } else {
                            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                        }
                        val request = Request.Builder()
                            .url(candidateUrl)
                            .header("User-Agent", userAgent)
                            .header("Referer", referer)
                            .build()
                        try {
                            client.newCall(request).execute().use { response ->
                                if (!response.isSuccessful) {
                                    lastFailure = IllegalStateException("Page ${index + 1} failed with HTTP ${response.code}.")
                                    return@use
                                }
                                val body = response.body
                                if (body == null) {
                                    lastFailure = IllegalStateException("Page ${index + 1} returned an empty response.")
                                    return@use
                                }
                                body.byteStream().use { input ->
                                    temporaryFile.outputStream().buffered().use { output -> input.copyTo(output) }
                                }
                                check(temporaryFile.renameTo(finalFile)) { "Could not finish saving page ${index + 1}." }
                                saved = true
                            }
                        } catch (e: IOException) {
                            lastFailure = e
                        }
                        if (saved) break
                    }
                    if (!saved) {
                        throw lastFailure ?: IllegalStateException("Page ${index + 1} could not be downloaded.")
                    }

                    withContext(Dispatchers.Main.immediate) {
                        onProgress(ChapterDownloadProgress(index + 1, pages.size))
                    }
                }

                File(chapterDirectory, COMPLETE_MARKER).writeText(pages.size.toString())
                notifyChanged()
                pages.size
            } catch (error: Throwable) {
                chapterDirectory.deleteRecursively()
                throw error
            }
        }
    }

    suspend fun getDownloadedPages(mangaUrl: String, chapterUrl: String): List<Page> = withContext(Dispatchers.IO) {
        val directory = chapterDirectory(mangaUrl, chapterUrl)
        if (!File(directory, COMPLETE_MARKER).isFile) return@withContext emptyList()

        directory.listFiles { file -> file.isFile && file.name.endsWith(".img") }
            ?.sortedBy { it.name }
            ?.mapIndexed { index, file ->
                Page(
                    index = index,
                    url = chapterUrl,
                    imageUrl = Uri.fromFile(file).toString()
                )
            }
            .orEmpty()
    }

    suspend fun isDownloaded(mangaUrl: String, chapterUrl: String): Boolean = withContext(Dispatchers.IO) {
        val directory = chapterDirectory(mangaUrl, chapterUrl)
        File(directory, COMPLETE_MARKER).isFile &&
            directory.listFiles { file -> file.isFile && file.name.endsWith(".img") }?.isNotEmpty() == true
    }

    suspend fun hasDownloadedChapters(mangaUrl: String): Boolean = withContext(Dispatchers.IO) {
        val mangaDirectory = File(rootDirectory, sha256(mangaUrl))
        mangaDirectory.listFiles()?.any { chapterDirectory ->
            chapterDirectory.isDirectory && File(chapterDirectory, COMPLETE_MARKER).isFile
        } == true
    }

    suspend fun getDownloadedChapterUrls(mangaUrl: String, chapterUrls: Collection<String>): Set<String> =
        withContext(Dispatchers.IO) {
            chapterUrls.filterTo(mutableSetOf()) { chapterUrl ->
                val directory = chapterDirectory(mangaUrl, chapterUrl)
                File(directory, COMPLETE_MARKER).isFile &&
                    directory.listFiles { file -> file.isFile && file.name.endsWith(".img") }
                        ?.isNotEmpty() == true
            }
        }

    suspend fun deleteChapter(mangaUrl: String, chapterUrl: String): Boolean = withContext(Dispatchers.IO) {
        val directory = chapterDirectory(mangaUrl, chapterUrl)
        val deleted = !directory.exists() || directory.deleteRecursively()
        if (deleted) notifyChanged()
        deleted
    }

    suspend fun deleteMangaDownloads(mangaUrl: String): Boolean = withContext(Dispatchers.IO) {
        val directory = File(rootDirectory, sha256(mangaUrl))
        val deleted = !directory.exists() || directory.deleteRecursively()
        if (deleted) notifyChanged()
        deleted
    }

    private fun chapterDirectory(mangaUrl: String, chapterUrl: String): File {
        return File(File(rootDirectory, sha256(mangaUrl)), sha256(chapterUrl))
    }

    private fun sha256(value: String): String {
        return MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray())
            .joinToString("") { byte -> "%02x".format(byte) }
    }

    private companion object {
        const val COMPLETE_MARKER = ".complete"
        val downloadChanges = MutableStateFlow(0L)

        fun notifyChanged() {
            downloadChanges.update { it + 1L }
        }
    }
}
