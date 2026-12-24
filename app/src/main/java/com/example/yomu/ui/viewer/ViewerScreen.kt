package com.example.yomu.ui.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.SingletonImageLoader
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.size.Size
import com.example.yomu.data.database.ChapterEntity
import com.example.yomu.data.database.YomuDatabase
import com.example.yomu.data.download.ChapterDownloadManager
import com.example.yomu.data.source.SourceManager
import com.example.yomu.domain.Chapter
import com.example.yomu.ui.reader.ReaderScreen
import com.example.yomu.ui.reader.ReaderViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ViewerScreen(
    mangaUrl: String,
    chapterUrl: String,
    downloadedOnly: Boolean,
    onBackClick: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val database = remember { YomuDatabase.getDatabase(context) }
    val sourceManager = remember { SourceManager(context) }
    val source = remember(mangaUrl) { sourceManager.getSourceForUrl(mangaUrl) }
    val downloadManager = remember { ChapterDownloadManager(context) }
    val downloadVersion by downloadManager.changes.collectAsState()
    val readerViewModel: ReaderViewModel = viewModel()

    var chapters by remember { mutableStateOf<List<ChapterEntity>>(emptyList()) }
    var currentChapterIndex by remember { mutableIntStateOf(-1) }
    var pages by remember { mutableStateOf<List<com.example.yomu.domain.Page>>(emptyList()) }
    var currentChapterPageIndex by remember { mutableIntStateOf(0) }
    
    var showTransition by remember { mutableStateOf(false) }
    var transitionMessage by remember { mutableStateOf("") }
    
    var isLoadingPages by remember { mutableStateOf(true) }
    var startAtLastPanel by remember { mutableStateOf(false) }

    LaunchedEffect(mangaUrl, downloadedOnly, downloadVersion) {
        com.example.yomu.data.sync.NotificationStateStore(context).markMangaViewed(mangaUrl)
        readerViewModel.initialize(mangaUrl)
        
        // Fetch chapters from DB. Note: we order by chapterNumber DESC in DB
        database.chapterDao().getChapters(mangaUrl).collect { dbChapters ->
            // Re-sort ASC for reading
            chapters = if (downloadedOnly) {
                dbChapters
                    .filter { downloadManager.isDownloaded(it.mangaUrl, it.url) }
                    .sortedBy { it.chapterNumber }
            } else {
                dbChapters.sortedBy { it.chapterNumber }
            }
            if (currentChapterIndex == -1 && chapters.isNotEmpty()) {
                val idx = chapters.indexOfFirst { it.url == chapterUrl }
                currentChapterIndex = if (idx != -1) idx else 0
            }
        }
    }

    LaunchedEffect(currentChapterIndex) {
        if (currentChapterIndex in chapters.indices) {
            val chapter = chapters[currentChapterIndex]
            isLoadingPages = true
            showTransition = false
            val downloadedPages = downloadManager.getDownloadedPages(chapter.mangaUrl, chapter.url)
            val fetchedPages = if (downloadedPages.isNotEmpty()) {
                downloadedPages
            } else {
                source.getPageList(
                    Chapter(
                        url = chapter.url,
                        name = chapter.name,
                        mangaUrl = chapter.mangaUrl
                    )
                )
            }
            pages = fetchedPages
            
            // Resume from lastReadPage if we are starting fresh (not navigating from previous/next)
            if (!startAtLastPanel && currentChapterPageIndex == 0 && chapter.lastReadPage in fetchedPages.indices) {
                currentChapterPageIndex = chapter.lastReadPage
            } else if (startAtLastPanel && fetchedPages.isNotEmpty()) {
                currentChapterPageIndex = fetchedPages.size - 1
            } else {
                currentChapterPageIndex = 0
            }
            
            isLoadingPages = false
            
            // Update totalPages in DB
            withContext(Dispatchers.IO) {
                val latestChapter = database.chapterDao().getChapter(chapter.url) ?: chapter
                database.chapterDao().updateChapter(latestChapter.copy(totalPages = fetchedPages.size))
            }
        }
    }

    LaunchedEffect(pages, currentChapterPageIndex) {
        if (pages.isNotEmpty() && currentChapterPageIndex in pages.indices) {
            val page = pages[currentChapterPageIndex]
            if (page.imageUrl != null) {
                readerViewModel.loadPageAndDetect(
                    context = context,
                    imageUrl = page.imageUrl!!,
                    startAtLastPanel = startAtLastPanel,
                    fallbackImageUrl = page.fallbackImageUrl
                )
                startAtLastPanel = false // Reset
            }

            pages.getOrNull(currentChapterPageIndex + 1)?.imageUrl?.let { nextUrl ->
                val isMangaDexUrl = nextUrl.contains("mangadex.org") || nextUrl.contains("mangadex.network")
                val prefetchHeadersBuilder = NetworkHeaders.Builder()
                    .set(
                        "User-Agent",
                        if (isMangaDexUrl) "Yohaku/1.2 (Android)"
                        else "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                    )
                if (isMangaDexUrl) {
                    prefetchHeadersBuilder.set("Referer", "https://mangadex.org/")
                }
                val prefetchRequest = ImageRequest.Builder(context)
                    .data(nextUrl)
                    .httpHeaders(prefetchHeadersBuilder.build())
                    .allowHardware(false)
                    .size(Size(2048, 4096))
                    .build()
                SingletonImageLoader.get(context).enqueue(prefetchRequest)
            }
            
            // Update progress in DB
            if (currentChapterIndex in chapters.indices) {
                val chapter = chapters[currentChapterIndex]
                coroutineScope.launch(Dispatchers.IO) {
                    val isRead = (currentChapterPageIndex == pages.size - 1)
                    val latestChapter = database.chapterDao().getChapter(chapter.url) ?: chapter
                    database.chapterDao().updateChapter(
                        latestChapter.copy(
                            totalPages = pages.size,
                            lastReadPage = currentChapterPageIndex,
                            lastReadAt = System.currentTimeMillis(),
                            isRead = latestChapter.isRead || isRead // Don't un-read if already read
                        )
                    )
                }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (isLoadingPages) {
            Box(modifier = Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color.White)
            }
        } else if (showTransition) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .clickable { 
                        // Proceed to next chapter immediately
                        if (currentChapterIndex < chapters.size - 1) {
                            currentChapterIndex += 1
                        } else {
                            onBackClick() // End of manga
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(text = transitionMessage, color = Color.White, style = MaterialTheme.typography.headlineMedium)
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(text = "Tap to continue", color = Color.Gray, style = MaterialTheme.typography.bodyMedium)
                }
            }
        } else if (pages.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(24.dp)
                ) {
                    Text(
                        text = "No pages available for this chapter",
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(onClick = onBackClick) {
                            Text("Go back")
                        }
                        if (currentChapterIndex in 0 until chapters.lastIndex) {
                            Button(onClick = {
                                startAtLastPanel = false
                                currentChapterPageIndex = 0
                                currentChapterIndex += 1
                            }) {
                                Text("Next chapter")
                            }
                        }
                    }
                }
            }
        } else {
            val currentImageUrl = if (pages.isNotEmpty() && currentChapterPageIndex in pages.indices) {
                pages[currentChapterPageIndex].imageUrl
            } else {
                null
            }
            
            ReaderScreen(
                imageUrl = currentImageUrl,
                viewModel = readerViewModel,
                currentPage = currentChapterPageIndex + 1,
                totalPages = pages.size,
                chapters = chapters,
                currentChapterIndex = currentChapterIndex,
                onSelectChapter = { newIndex ->
                    if (newIndex in chapters.indices && newIndex != currentChapterIndex) {
                        startAtLastPanel = false
                        currentChapterPageIndex = 0
                        currentChapterIndex = newIndex
                    }
                },
                onBackClick = onBackClick,
                onPreviousPage = { startAtLast ->
                    if (currentChapterPageIndex > 0) {
                        startAtLastPanel = startAtLast
                        currentChapterPageIndex -= 1
                    } else if (currentChapterIndex > 0) {
                        // Go to previous chapter
                        startAtLastPanel = startAtLast
                        currentChapterIndex -= 1
                    }
                },
                onNextPage = {
                    if (currentChapterPageIndex < pages.size - 1) {
                        currentChapterPageIndex += 1
                    } else {
                        // Reached end of chapter
                        if (currentChapterIndex < chapters.size - 1) {
                            val nextChapter = chapters[currentChapterIndex + 1]
                            transitionMessage = "Next: ${nextChapter.name}"
                            showTransition = true
                        } else {
                            transitionMessage = "End of Manga"
                            showTransition = true
                        }
                    }
                }
            )
        }
    }
}
