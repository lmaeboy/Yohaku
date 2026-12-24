package com.example.yomu.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.example.yomu.data.database.ChapterEntity
import com.example.yomu.data.database.MangaEntity
import com.example.yomu.data.database.YomuDatabase
import com.example.yomu.data.download.ChapterDownloadManager
import com.example.yomu.ui.detail.formatRelativeDate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

data class ContinueItem(
    val manga: MangaEntity,
    val chapter: ChapterEntity,
    val totalMangaProgress: Float,
    val mangaProgressPercent: Int,
    val lastReadAt: Long
)

data class CollectionItem(
    val manga: MangaEntity,
    val latestUploadDate: String,
    val unreadCount: Int
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    downloadedOnly: Boolean,
    onMangaClick: (String) -> Unit,
    onContinueClick: (String, String) -> Unit
) {
    val context = LocalContext.current
    val database = remember { YomuDatabase.getDatabase(context) }
    val downloadManager = remember { ChapterDownloadManager(context) }

    val savedMangaList by database.mangaDao().getAllManga().collectAsState(initial = emptyList())
    val allChapters by database.chapterDao().getAllChapters().collectAsState(initial = emptyList())
    val downloadVersion by downloadManager.changes.collectAsState()
    var downloadedChapterUrls by remember { mutableStateOf<Set<String>>(emptySet()) }
    var continueList by remember { mutableStateOf<List<ContinueItem>>(emptyList()) }
    var sortedCollectionList by remember { mutableStateOf<List<CollectionItem>>(emptyList()) }
    
    var showAllContinue by remember { mutableStateOf(false) }
    var isSearching by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    val formattedDate = remember {
        SimpleDateFormat("EEEE, MMMM d", Locale.getDefault()).format(Date()).uppercase()
    }

    LaunchedEffect(savedMangaList, allChapters, downloadVersion) {
        downloadedChapterUrls = savedMangaList.flatMapTo(mutableSetOf()) { manga ->
            val chapterUrls = allChapters.filter { it.mangaUrl == manga.url }.map { it.url }
            downloadManager.getDownloadedChapterUrls(manga.url, chapterUrls)
        }
    }

    LaunchedEffect(savedMangaList, allChapters, downloadedOnly, downloadedChapterUrls) {
        val contItems = mutableListOf<ContinueItem>()
        val collectionItems = mutableListOf<CollectionItem>()
        val visibleManga = if (downloadedOnly) {
            savedMangaList.filter { manga ->
                allChapters.any { it.mangaUrl == manga.url && it.url in downloadedChapterUrls }
            }
        } else {
            savedMangaList
        }

        for (manga in visibleManga) {
            val chapters = allChapters.filter { it.mangaUrl == manga.url }
            val availableChapters = if (downloadedOnly) {
                chapters.filter { it.url in downloadedChapterUrls }
            } else {
                chapters
            }
            val continueChapter = selectContinueChapter(availableChapters)
            val totalProgress = calculateMangaProgress(chapters)
            val unreadCount = availableChapters.count { !it.isRead }
            val latestDate = chapters.firstOrNull()?.dateUpload.orEmpty()

            collectionItems.add(
                CollectionItem(
                    manga = manga,
                    latestUploadDate = latestDate,
                    unreadCount = unreadCount
                )
            )

            if (continueChapter != null) {
                contItems.add(
                    ContinueItem(
                        manga = manga,
                        chapter = continueChapter,
                        totalMangaProgress = totalProgress,
                        mangaProgressPercent = (totalProgress * 100f).roundToInt().coerceIn(0, 100),
                        lastReadAt = chapters.maxOfOrNull { it.lastReadAt } ?: 0L
                    )
                )
            }
        }

        continueList = contItems.sortedByDescending { it.lastReadAt }
        sortedCollectionList = collectionItems.sortedByDescending { it.latestUploadDate }
    }

    val filteredCollection = remember(sortedCollectionList, searchQuery) {
        if (searchQuery.isBlank()) {
            sortedCollectionList
        } else {
            sortedCollectionList.filter { it.manga.title.contains(searchQuery, ignoreCase = true) }
        }
    }

    Scaffold(
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = formattedDate,
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.Gray,
                        fontWeight = FontWeight.SemiBold
                    )
                    IconButton(onClick = { 
                        isSearching = !isSearching
                        if (!isSearching) searchQuery = ""
                    }) {
                        Icon(
                            imageVector = if (isSearching) Icons.Default.Close else Icons.Default.Search,
                            contentDescription = "Search",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                
                Text(
                    text = "My library",
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                AnimatedVisibility(visible = isSearching) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        placeholder = { Text("Search your collection...") },
                        singleLine = true,
                        shape = RoundedCornerShape(24.dp)
                    )
                }
            }
        }
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .padding(paddingValues)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp)
        ) {
            // Section 1: Continue reading
            if (continueList.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Continue reading",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        TextButton(onClick = { showAllContinue = !showAllContinue }) {
                            Text(
                                text = if (showAllContinue) "Show less" else "See all",
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                val displayedContinue = if (showAllContinue) continueList else continueList.take(2)
                items(displayedContinue) { item ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                            .clickable { onContinueClick(item.manga.url, item.chapter.url) },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AsyncImage(
                                model = ImageRequest.Builder(context)
                                    .data(item.manga.coverUrl)
                                    .crossfade(true)
                                    .build(),
                                contentDescription = item.manga.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .width(56.dp)
                                    .height(76.dp)
                                    .clip(RoundedCornerShape(10.dp))
                            )
                            Spacer(modifier = Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.manga.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "${item.chapter.name} · ${item.mangaProgressPercent}% complete",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color.Gray
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                LinearProgressIndicator(
                                    progress = { item.totalMangaProgress },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(5.dp)
                                        .clip(RoundedCornerShape(3.dp)),
                                    color = MaterialTheme.colorScheme.primary,
                                    trackColor = Color(0xFFE2E8F0)
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = "Continue",
                                tint = Color.Gray
                            )
                        }
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }

            // Section 2: Your collection (Recency Sorted)
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Your collection",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${filteredCollection.size} titles",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.Gray
                    )
                }
            }

            if (filteredCollection.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 40.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = when {
                                searchQuery.isNotBlank() -> "No matching titles found"
                                downloadedOnly -> "No downloaded titles"
                                else -> "No titles in library"
                            },
                            color = Color.Gray
                        )
                    }
                }
            } else {
                item {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 1400.dp),
                        userScrollEnabled = false
                    ) {
                        items(filteredCollection) { item ->
                            val manga = item.manga
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onMangaClick(manga.url) }
                            ) {
                                Box {
                                    AsyncImage(
                                        model = ImageRequest.Builder(context)
                                            .data(manga.coverUrl)
                                            .crossfade(true)
                                            .build(),
                                        contentDescription = manga.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(0.72f)
                                            .clip(RoundedCornerShape(16.dp))
                                    )
                                    if (item.unreadCount > 0) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.primary,
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(8.dp)
                                        ) {
                                            Text(
                                                text = "${item.unreadCount} unread",
                                                color = Color.White,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = manga.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val timeText = if (item.latestUploadDate.isNotBlank()) {
                                    "Updated ${formatRelativeDate(item.latestUploadDate)}"
                                } else {
                                    "In library"
                                }
                                Text(
                                    text = timeText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.Gray
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun selectContinueChapter(chapters: List<ChapterEntity>): ChapterEntity? {
    val sorted = chapters.sortedBy { it.chapterNumber }
    val inProgress = sorted
        .filter { !it.isRead && it.lastReadPage > 0 }
        .maxWithOrNull(compareBy<ChapterEntity> { it.lastReadAt }.thenBy { it.chapterNumber })
    if (inProgress != null) return inProgress

    val lastCompleted = sorted.filter { it.isRead }.maxByOrNull { it.chapterNumber } ?: return null
    return sorted.firstOrNull { !it.isRead && it.chapterNumber > lastCompleted.chapterNumber }
        ?: sorted.firstOrNull { !it.isRead }
}

private fun calculateMangaProgress(chapters: List<ChapterEntity>): Float {
    if (chapters.isEmpty()) return 0f
    val completed = chapters.sumOf { chapter ->
        when {
            chapter.isRead -> 1.0
            chapter.lastReadPage > 0 && chapter.totalPages > 0 -> {
                ((chapter.lastReadPage + 1).toDouble() / chapter.totalPages.toDouble()).coerceIn(0.0, 1.0)
            }
            else -> 0.0
        }
    }
    return (completed / chapters.size.toDouble()).toFloat().coerceIn(0f, 1f)
}
