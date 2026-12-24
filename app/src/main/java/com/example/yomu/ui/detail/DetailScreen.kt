package com.example.yomu.ui.detail

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.DownloadForOffline
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.example.yomu.data.database.ChapterEntity
import com.example.yomu.data.database.MangaEntity
import com.example.yomu.data.database.YomuDatabase
import com.example.yomu.data.download.ChapterDownloadManager
import com.example.yomu.data.source.WeebcentralSource
import com.example.yomu.domain.Chapter
import com.example.yomu.domain.Manga
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private data class BulkDownloadProgress(
    val completedChapters: Int,
    val totalChapters: Int,
    val chapterName: String,
    val chapterProgress: Float
)

fun formatRelativeDate(dateString: String): String {
    if (dateString.isBlank()) return ""
    try {
        val instant = Instant.parse(dateString)
        val now = Instant.now()
        val duration = Duration.between(instant, now)
        
        val hours = duration.toHours()
        val days = duration.toDays()
        
        return when {
            hours < 24 -> {
                val h = maxOf(1, hours)
                if (h <= 1) "1 hour ago" else "$h hours ago"
            }
            days < 7 -> if (days <= 1) "1 day ago" else "$days days ago"
            days < 28 -> {
                val w = days / 7
                if (w <= 1) "1 week ago" else "$w weeks ago"
            }
            else -> {
                val formatter = DateTimeFormatter.ofPattern("yyyy MM dd")
                    .withZone(ZoneId.systemDefault())
                formatter.format(instant)
            }
        }
    } catch (e: Exception) {
        return dateString
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(
    mangaUrl: String,
    downloadedOnly: Boolean,
    isOnline: Boolean,
    onBackClick: () -> Unit,
    onChapterClick: (String) -> Unit,
    onMangaClick: (Manga) -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val database = remember { YomuDatabase.getDatabase(context) }
    val prefs = remember { com.example.yomu.data.PreferencesManager(context) }
    val titleLanguage by prefs.titleLanguageFlow.collectAsState()
    val sourceManager = remember { com.example.yomu.data.source.SourceManager(context) }
    val source = remember(mangaUrl) { sourceManager.getSourceForUrl(mangaUrl) }
    val downloadManager = remember { ChapterDownloadManager(context) }
    val chapters by remember(mangaUrl) { database.chapterDao().getChapters(mangaUrl) }
        .collectAsState(initial = emptyList())
    val downloadVersion by downloadManager.changes.collectAsState()

    var manga by remember { mutableStateOf<Manga?>(null) }
    var isSaved by remember { mutableStateOf(false) }
    
    var showFullCover by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var downloadedChapterUrls by remember { mutableStateOf<Set<String>>(emptySet()) }
    var downloadProgress by remember { mutableStateOf<Map<String, Float>>(emptyMap()) }
    var chapterPendingDelete by remember { mutableStateOf<ChapterEntity?>(null) }
    var downloadError by remember { mutableStateOf<String?>(null) }
    var showDownloadAllConfirmation by remember { mutableStateOf(false) }
    var showRemoveAllConfirmation by remember { mutableStateOf(false) }
    var bulkDownloadProgress by remember { mutableStateOf<BulkDownloadProgress?>(null) }
    var isRemovingAllDownloads by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val haptics = LocalHapticFeedback.current

    fun toggleChapterRead(chapter: ChapterEntity) {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        val nextReadState = !chapter.isRead
        coroutineScope.launch {
            withContext(Dispatchers.IO) {
                database.chapterDao().setChapterRead(chapter.url, nextReadState)
            }
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(
                if (nextReadState) "Marked ${chapter.name} as read"
                else "Marked ${chapter.name} as unread"
            )
        }
    }

    LaunchedEffect(mangaUrl, isOnline) {
        com.example.yomu.data.sync.NotificationStateStore(context).markMangaViewed(mangaUrl)
        val urls = if (mangaUrl.startsWith("composite:")) mangaUrl.removePrefix("composite:").split("|") else listOf(mangaUrl)
        val localManga = withContext(Dispatchers.IO) {
            urls.firstNotNullOfOrNull { database.mangaDao().getMangaByUrl(it) }
        }
        if (localManga != null) {
            isSaved = localManga.isFavorite
            manga = Manga(
                url = mangaUrl,
                title = localManga.title,
                coverUrl = localManga.coverUrl,
                author = localManga.author,
                description = localManga.description,
                status = localManga.status,
                isFavorite = localManga.isFavorite,
                tags = localManga.tags,
                releaseDate = localManga.releaseDate,
                hasAnime = localManga.hasAnime,
                isAdult = localManga.isAdult
            )
        } else if (isOnline) {
            val tempManga = Manga(url = mangaUrl, title = "Loading...", coverUrl = "")
            manga = source.getMangaDetails(tempManga)
        }

        manga?.let { m -> if (isOnline) {
            val fetchedChapters = source.getChapterList(m)
            withContext(Dispatchers.IO) {
                val chapterEntities = fetchedChapters.map { 
                    ChapterEntity(
                        url = it.url,
                        mangaUrl = mangaUrl,
                        name = it.name,
                        chapterNumber = it.chapterNumber,
                        dateUpload = it.dateUpload
                    ) 
                }
                database.chapterDao().insertChapters(chapterEntities)
                database.chapterDao().updateMangaUrls(mangaUrl, fetchedChapters.map { it.url })
            }
        } }
    }

    LaunchedEffect(chapters, downloadVersion) {
        downloadedChapterUrls = downloadManager.getDownloadedChapterUrls(
            mangaUrl = mangaUrl,
            chapterUrls = chapters.map { it.url }
        )
    }

    chapterPendingDelete?.let { chapter ->
        AlertDialog(
            onDismissRequest = { chapterPendingDelete = null },
            title = { Text("Remove download?") },
            text = { Text("${chapter.name} will no longer be available offline.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        chapterPendingDelete = null
                        coroutineScope.launch {
                            downloadManager.deleteChapter(chapter.mangaUrl, chapter.url)
                            downloadedChapterUrls = downloadedChapterUrls - chapter.url
                        }
                    }
                ) { Text("Remove") }
            },
            dismissButton = {
                TextButton(onClick = { chapterPendingDelete = null }) { Text("Cancel") }
            }
        )
    }

    downloadError?.let { message ->
        AlertDialog(
            onDismissRequest = { downloadError = null },
            title = { Text("Download failed") },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = { downloadError = null }) { Text("OK") }
            }
        )
    }

    if (showFullCover && manga != null) {
        Dialog(onDismissRequest = { showFullCover = false }) {
            Box(modifier = Modifier.fillMaxSize().clickable { showFullCover = false }) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(manga!!.coverUrl)
                        .crossfade(true)
                        .build(),
                    contentDescription = "Full Cover",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = "MANGA DETAILS",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.Gray
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { showMenu = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = "Options")
                    }
                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(if (bulkDownloadProgress == null) "Download all chapters" else "Downloading chapters…")
                            },
                            leadingIcon = {
                                Icon(Icons.Default.DownloadForOffline, contentDescription = null)
                            },
                            enabled = isOnline && bulkDownloadProgress == null &&
                                chapters.any { it.url !in downloadedChapterUrls },
                            onClick = {
                                showMenu = false
                                showDownloadAllConfirmation = true
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Remove downloaded chapters") },
                            leadingIcon = {
                                Icon(Icons.Default.DeleteSweep, contentDescription = null)
                            },
                            enabled = downloadedChapterUrls.isNotEmpty() &&
                                !isRemovingAllDownloads && bulkDownloadProgress == null,
                            onClick = {
                                showMenu = false
                                showRemoveAllConfirmation = true
                            }
                        )
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("Mark as read") },
                            onClick = {
                                showMenu = false
                                coroutineScope.launch(Dispatchers.IO) {
                                    database.chapterDao().markChaptersRead(mangaUrl)
                                }
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Mark as unread") },
                            onClick = {
                                showMenu = false
                                coroutineScope.launch(Dispatchers.IO) {
                                    database.chapterDao().clearReadingProgress(mangaUrl)
                                }
                            }
                        )
                    }
                }
            )
        }
    ) { paddingValues ->
        if (manga == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            val currentManga = manga!!

            val displayTitle = if (titleLanguage == "English" && currentManga.englishTitle.isNotBlank()) {
                currentManga.englishTitle
            } else if (titleLanguage == "Romaji" && currentManga.romajiTitle.isNotBlank()) {
                currentManga.romajiTitle
            } else {
                currentManga.title
            }
            val altTitle = if (titleLanguage == "English" && currentManga.romajiTitle.isNotBlank() && displayTitle != currentManga.romajiTitle) {
                currentManga.romajiTitle
            } else if (titleLanguage == "Romaji" && currentManga.englishTitle.isNotBlank() && displayTitle != currentManga.englishTitle) {
                currentManga.englishTitle
            } else {
                currentManga.altTitles.firstOrNull { it != displayTitle }
            }

            suspend fun ensureMangaSaved() {
                if (isSaved) return
                withContext(Dispatchers.IO) {
                    database.mangaDao().insertManga(
                        MangaEntity(
                            url = currentManga.url,
                            title = currentManga.title,
                            coverUrl = currentManga.coverUrl,
                            author = currentManga.author,
                            description = currentManga.description,
                            status = currentManga.status,
                            isFavorite = true,
                            tags = currentManga.tags,
                            releaseDate = currentManga.releaseDate,
                            hasAnime = currentManga.hasAnime,
                            isAdult = currentManga.isAdult,
                            englishTitle = currentManga.englishTitle,
                            romajiTitle = currentManga.romajiTitle
                        )
                    )
                }
                isSaved = true
            }

            suspend fun downloadChapterFiles(
                chapter: ChapterEntity,
                onProgress: (Float) -> Unit
            ) {
                val domainChapter = Chapter(
                    url = chapter.url,
                    name = chapter.name,
                    dateUpload = chapter.dateUpload,
                    chapterNumber = chapter.chapterNumber,
                    mangaUrl = chapter.mangaUrl
                )
                val pagesToDownload = source.getPageList(domainChapter)
                downloadManager.downloadChapter(domainChapter, pagesToDownload) { progress ->
                    onProgress(progress.fraction)
                }.getOrThrow()
                downloadedChapterUrls = downloadedChapterUrls + chapter.url
            }

            fun downloadChapter(chapter: ChapterEntity) {
                if (!isOnline) {
                    downloadError = "Connect to the internet to download this chapter."
                    return
                }
                if (downloadProgress.containsKey(chapter.url)) return
                downloadProgress = downloadProgress + (chapter.url to 0f)

                coroutineScope.launch {
                    try {
                        ensureMangaSaved()
                        downloadChapterFiles(chapter) { progress ->
                            downloadProgress = downloadProgress + (chapter.url to progress)
                        }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Throwable) {
                        downloadError = error.message ?: "The chapter could not be saved."
                    } finally {
                        downloadProgress = downloadProgress - chapter.url
                    }
                }
            }

            fun downloadAllChapters() {
                val pendingChapters = chapters.filter { it.url !in downloadedChapterUrls }
                if (pendingChapters.isEmpty() || bulkDownloadProgress != null) return

                coroutineScope.launch {
                    try {
                        ensureMangaSaved()
                        pendingChapters.forEachIndexed { index, chapter ->
                            bulkDownloadProgress = BulkDownloadProgress(
                                completedChapters = index,
                                totalChapters = pendingChapters.size,
                                chapterName = chapter.name,
                                chapterProgress = 0f
                            )
                            downloadProgress = downloadProgress + (chapter.url to 0f)
                            downloadChapterFiles(chapter) { progress ->
                                downloadProgress = downloadProgress + (chapter.url to progress)
                                bulkDownloadProgress = bulkDownloadProgress?.copy(chapterProgress = progress)
                            }
                            downloadProgress = downloadProgress - chapter.url
                        }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Throwable) {
                        downloadError = error.message ?: "The remaining chapters could not be downloaded."
                    } finally {
                        downloadProgress = emptyMap()
                        bulkDownloadProgress = null
                    }
                }
            }

            if (showDownloadAllConfirmation) {
                val remainingCount = chapters.count { it.url !in downloadedChapterUrls }
                AlertDialog(
                    onDismissRequest = { showDownloadAllConfirmation = false },
                    title = { Text("Download all chapters?") },
                    text = { Text("$remainingCount chapters will be saved for offline reading.") },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                showDownloadAllConfirmation = false
                                downloadAllChapters()
                            }
                        ) { Text("Download") }
                    },
                    dismissButton = {
                        TextButton(onClick = { showDownloadAllConfirmation = false }) { Text("Cancel") }
                    }
                )
            }

            if (showRemoveAllConfirmation) {
                AlertDialog(
                    onDismissRequest = { showRemoveAllConfirmation = false },
                    title = { Text("Remove downloaded chapters?") },
                    text = { Text("All offline chapters for this title will be removed.") },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                showRemoveAllConfirmation = false
                                coroutineScope.launch {
                                    isRemovingAllDownloads = true
                                    try {
                                        downloadManager.deleteMangaDownloads(mangaUrl)
                                        downloadedChapterUrls = emptySet()
                                    } finally {
                                        isRemovingAllDownloads = false
                                    }
                                }
                            }
                        ) { Text("Remove") }
                    },
                    dismissButton = {
                        TextButton(onClick = { showRemoveAllConfirmation = false }) { Text("Cancel") }
                    }
                )
            }

            val visibleChapters = if (downloadedOnly) {
                chapters.filter { it.url in downloadedChapterUrls }
            } else {
                chapters
            }

            LazyColumn(
                modifier = Modifier.padding(paddingValues).fillMaxSize(),
                contentPadding = PaddingValues(bottom = 80.dp)
            ) {
                item {
                    Row(modifier = Modifier.padding(16.dp)) {
                        AsyncImage(
                            model = ImageRequest.Builder(LocalContext.current)
                                .data(currentManga.coverUrl)
                                .crossfade(true)
                                .build(),
                            contentDescription = "Cover",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .width(140.dp)
                                .aspectRatio(0.7f)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { showFullCover = true }
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        SelectionContainer {
                            Column {
                                if (currentManga.status.isNotBlank()) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Text(
                                            text = currentManga.status.uppercase(),
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                    Spacer(Modifier.height(8.dp))
                                }
                                Text(
                                    text = displayTitle,
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold
                                )

                                if (altTitle != null) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = altTitle,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = if (currentManga.author.isNotBlank()) currentManga.author else "Unknown Author",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color.Gray
                                )
                                Spacer(modifier = Modifier.height(6.dp))

                                // Rating & Metadata Row. WeebCentral currently has no rating field,
                                // so never fabricate one; show the real scraped metadata instead.
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    currentManga.rating?.let { rating ->
                                        Icon(
                                            imageVector = Icons.Default.Star,
                                            contentDescription = "Rating",
                                            tint = Color(0xFFF59E0B),
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = rating.toString(),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color.Gray
                                        )
                                        Text(" · ", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                                    }
                                    val primaryTag = currentManga.tags.split(",").firstOrNull()?.trim().orEmpty()
                                    val metadata = listOf(currentManga.type, primaryTag, currentManga.releaseDate)
                                        .filter { it.isNotBlank() }
                                        .distinct()
                                    Text(
                                        text = metadata.joinToString(" · ").ifBlank { currentManga.status },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.Gray
                                    )
                                }
                            }
                        }
                    }

                    // Primary Action Button: "Continue · Chapter X"
                    if (visibleChapters.isNotEmpty()) {
                        val nextChapterToRead = remember(visibleChapters, currentManga) {
                            val isRealAccount = currentManga.title.contains("Real Account", ignoreCase = true)
                            if (isRealAccount) {
                                val (accountChs, prequelChs) = visibleChapters.partition { it.name.contains("Account", ignoreCase = true) }
                                val allAsc = accountChs.sortedBy { it.chapterNumber } + prequelChs.sortedBy { it.chapterNumber }

                                val inProgress = allAsc.filter { it.lastReadPage > 0 && !it.isRead }.maxByOrNull { it.lastReadPage }
                                if (inProgress != null) return@remember inProgress

                                val lastCompleted = allAsc.filter { it.isRead }.lastOrNull()
                                if (lastCompleted != null) {
                                    val idx = allAsc.indexOf(lastCompleted)
                                    if (idx != -1 && idx + 1 < allAsc.size) {
                                        return@remember allAsc[idx + 1]
                                    }
                                    return@remember lastCompleted
                                }
                                accountChs.sortedBy { it.chapterNumber }.firstOrNull() ?: visibleChapters.firstOrNull()
                            } else {
                                val chaptersAsc = visibleChapters.sortedBy { it.chapterNumber }
                                val inProgress = chaptersAsc.filter { it.lastReadPage > 0 && !it.isRead }.maxByOrNull { it.chapterNumber }
                                if (inProgress != null) return@remember inProgress

                                val lastCompleted = chaptersAsc.filter { it.isRead }.maxByOrNull { it.chapterNumber }
                                if (lastCompleted != null) {
                                    val nextAfterCompleted = chaptersAsc.firstOrNull { it.chapterNumber > lastCompleted.chapterNumber && !it.isRead }
                                    if (nextAfterCompleted != null) return@remember nextAfterCompleted
                                    return@remember lastCompleted
                                }
                                chaptersAsc.firstOrNull()
                            }
                        }

                        if (nextChapterToRead != null) {
                            val buttonText = if (nextChapterToRead.lastReadPage > 0 && !nextChapterToRead.isRead) {
                                "Continue · ${nextChapterToRead.name}"
                            } else {
                                "Start · ${nextChapterToRead.name}"
                            }

                            Button(
                                onClick = { onChapterClick(nextChapterToRead.url) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 8.dp)
                                    .height(48.dp),
                                shape = RoundedCornerShape(24.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E293B))
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = "Read", tint = Color.White)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(buttonText, color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = Color.LightGray.copy(alpha = 0.3f))
                    Spacer(modifier = Modifier.height(12.dp))

                    // About Section (with Bookmark toggle icon)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "About",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        IconButton(onClick = {
                            coroutineScope.launch {
                                val entity = MangaEntity(
                                    url = currentManga.url,
                                    title = currentManga.title,
                                    coverUrl = currentManga.coverUrl,
                                    author = currentManga.author,
                                    description = currentManga.description,
                                    status = currentManga.status,
                                    isFavorite = !isSaved,
                                    tags = currentManga.tags,
                                    releaseDate = currentManga.releaseDate,
                                    hasAnime = currentManga.hasAnime,
                                    isAdult = currentManga.isAdult
                                )
                                withContext(Dispatchers.IO) {
                                    if (isSaved) {
                                        val urls = if (currentManga.url.startsWith("composite:")) currentManga.url.removePrefix("composite:").split("|") else listOf(currentManga.url)
                                        urls.forEach { 
                                            database.mangaDao().getMangaByUrl(it)?.let { dbManga ->
                                                database.mangaDao().deleteManga(dbManga)
                                            }
                                        }
                                    } else {
                                        database.mangaDao().insertManga(entity)
                                    }
                                }
                                isSaved = !isSaved
                            }
                        }) {
                            Icon(
                                imageVector = if (isSaved) Icons.Default.Bookmark else Icons.Outlined.BookmarkBorder,
                                contentDescription = "Bookmark",
                                tint = if (isSaved) MaterialTheme.colorScheme.primary else Color.Gray
                            )
                        }
                    }

                    val sourceName = remember(currentManga.url) {
                        val firstUrl = if (currentManga.url.startsWith("composite:")) {
                            currentManga.url.removePrefix("composite:").split("|").first()
                        } else currentManga.url
                        if (firstUrl.contains("mangadex.org") || firstUrl.startsWith("mangadex:")) "MangaDex" else "WeebCentral"
                    }

                    SelectionContainer {
                        Column {
                            Text(
                                text = "Source: $sourceName",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                            )

                            Text(
                                text = currentManga.description,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.DarkGray,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = Color.LightGray.copy(alpha = 0.3f))
                    Spacer(modifier = Modifier.height(12.dp))

                    bulkDownloadProgress?.let { progress ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer
                            )
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text(
                                    text = "Downloading ${progress.completedChapters + 1} of ${progress.totalChapters}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = progress.chapterName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                Spacer(Modifier.height(8.dp))
                                LinearProgressIndicator(
                                    progress = {
                                        (progress.completedChapters + progress.chapterProgress) /
                                            progress.totalChapters.toFloat()
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Chapters",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // Chapters list
                val isRealAccount = currentManga.title.contains("Real Account", ignoreCase = true)
                if (visibleChapters.isEmpty()) {
                    item {
                        Text(
                            text = if (downloadedOnly) "No downloaded chapters" else "No chapters available",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 24.dp)
                        )
                    }
                } else if (isRealAccount) {
                    val (accountChs, prequelChs) = visibleChapters.partition { it.name.contains("Account", ignoreCase = true) }
                    val sortedAccounts = accountChs.sortedByDescending { it.chapterNumber }
                    val sortedPrequels = prequelChs.sortedByDescending { it.chapterNumber }

                    items(sortedAccounts) { chapter ->
                        ChapterRowItem(
                            chapter = chapter,
                            onChapterClick = onChapterClick,
                            onChapterLongClick = { toggleChapterRead(chapter) },
                            isDownloaded = chapter.url in downloadedChapterUrls,
                            downloadProgress = downloadProgress[chapter.url],
                            onDownloadClick = {
                                if (chapter.url in downloadedChapterUrls) chapterPendingDelete = chapter
                                else downloadChapter(chapter)
                            }
                        )
                    }

                    if (sortedPrequels.isNotEmpty()) {
                        item {
                            Spacer(modifier = Modifier.height(16.dp))
                            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), thickness = 2.dp)
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "Prequel Chapters (1 - 10)",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                        }

                        items(sortedPrequels) { chapter ->
                            ChapterRowItem(
                                chapter = chapter,
                                onChapterClick = onChapterClick,
                                onChapterLongClick = { toggleChapterRead(chapter) },
                                isDownloaded = chapter.url in downloadedChapterUrls,
                                downloadProgress = downloadProgress[chapter.url],
                                onDownloadClick = {
                                    if (chapter.url in downloadedChapterUrls) chapterPendingDelete = chapter
                                    else downloadChapter(chapter)
                                }
                            )
                        }
                    }
                } else {
                    items(visibleChapters) { chapter ->
                        ChapterRowItem(
                            chapter = chapter,
                            onChapterClick = onChapterClick,
                            onChapterLongClick = { toggleChapterRead(chapter) },
                            isDownloaded = chapter.url in downloadedChapterUrls,
                            downloadProgress = downloadProgress[chapter.url],
                            onDownloadClick = {
                                if (chapter.url in downloadedChapterUrls) chapterPendingDelete = chapter
                                else downloadChapter(chapter)
                            }
                        )
                    }
                }

                if (currentManga.relatedSeries.isNotEmpty()) {
                    item {
                        Column(modifier = Modifier.padding(top = 24.dp, bottom = 16.dp)) {
                            Text(
                                text = "Related Series",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(currentManga.relatedSeries) { rel ->
                                    Card(
                                        onClick = {
                                            val relatedManga = Manga(
                                                url = rel.url,
                                                title = rel.title,
                                                coverUrl = "" // Cover will be fetched by DetailScreen
                                            )
                                            onMangaClick(relatedManga)
                                        },
                                        modifier = Modifier.width(160.dp)
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp)) {
                                            Text(
                                                text = rel.title,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = rel.relationType,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChapterRowItem(
    chapter: ChapterEntity,
    onChapterClick: (String) -> Unit,
    onChapterLongClick: () -> Unit,
    isDownloaded: Boolean,
    downloadProgress: Float?,
    onDownloadClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = { onChapterClick(chapter.url) },
                onLongClick = onChapterLongClick
            )
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = chapter.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = if (chapter.isRead) Color.Gray else MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = formatRelativeDate(chapter.dateUpload),
                style = MaterialTheme.typography.bodySmall,
                color = Color.Gray
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (chapter.isRead) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = "Read",
                    tint = Color.Gray,
                    modifier = Modifier.size(18.dp)
                )
            }
            if (downloadProgress != null) {
                CircularProgressIndicator(
                    progress = { downloadProgress },
                    modifier = Modifier.padding(12.dp).size(24.dp),
                    strokeWidth = 2.dp
                )
            } else {
                IconButton(onClick = onDownloadClick) {
                    Icon(
                        imageVector = if (isDownloaded) Icons.Default.DownloadDone else Icons.Default.FileDownload,
                        contentDescription = if (isDownloaded) "Remove offline download" else "Download for offline reading",
                        tint = if (isDownloaded) MaterialTheme.colorScheme.primary else Color.Gray
                    )
                }
            }
        }
    }
    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = Color.LightGray.copy(alpha = 0.2f))
}
