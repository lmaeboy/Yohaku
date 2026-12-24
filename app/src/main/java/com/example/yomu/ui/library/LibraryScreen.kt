package com.example.yomu.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.example.yomu.data.database.MangaEntity
import com.example.yomu.data.database.YomuDatabase
import com.example.yomu.data.download.ChapterDownloadManager

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    downloadedOnly: Boolean,
    onDownloadedOnlyChange: (Boolean) -> Unit,
    onMangaClick: (String) -> Unit
) {
    val context = LocalContext.current
    val database = remember { YomuDatabase.getDatabase(context) }
    val downloadManager = remember { ChapterDownloadManager(context) }
    val libraryManga by database.mangaDao().getAllManga().collectAsState(initial = emptyList())
    val downloadVersion by downloadManager.changes.collectAsState()
    var downloadedMangaUrls by remember { mutableStateOf<Set<String>>(emptySet()) }
    val prefs = remember { com.example.yomu.data.PreferencesManager(context) }

    LaunchedEffect(libraryManga, downloadVersion) {
        downloadedMangaUrls = libraryManga
            .filter { downloadManager.hasDownloadedChapters(it.url) }
            .mapTo(mutableSetOf()) { it.url }
    }

    val visibleManga = if (downloadedOnly) {
        libraryManga.filter { it.url in downloadedMangaUrls }
    } else {
        libraryManga
    }

    val titleLanguage by prefs.titleLanguageFlow.collectAsState()

    Scaffold(
        topBar = { TopAppBar(title = { Text("Library", fontWeight = FontWeight.Bold) }) }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .padding(paddingValues)
                .fillMaxSize()
        ) {
            FilterChip(
                selected = downloadedOnly,
                onClick = { onDownloadedOnlyChange(!downloadedOnly) },
                label = { Text("Downloaded only") },
                leadingIcon = {
                    Icon(
                        imageVector = if (downloadedOnly) {
                            Icons.Default.DownloadDone
                        } else {
                            Icons.Outlined.DownloadForOffline
                        },
                        contentDescription = null
                    )
                },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )

            if (visibleManga.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = if (downloadedOnly) "No downloaded titles" else "No titles in library",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 120.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(visibleManga, key = { it.url }) { manga ->
                        LibraryItem(
                            manga = manga,
                            isDownloaded = manga.url in downloadedMangaUrls,
                            titleLanguage = titleLanguage,
                            onClick = { onMangaClick(manga.url) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryItem(
    manga: MangaEntity,
    isDownloaded: Boolean,
    titleLanguage: String,
    onClick: () -> Unit
) {
    val displayTitle = if (titleLanguage == "English" && manga.englishTitle.isNotBlank()) {
        manga.englishTitle
    } else if (titleLanguage == "Romaji" && manga.romajiTitle.isNotBlank()) {
        manga.romajiTitle
    } else {
        manga.title
    }
    Card(
        modifier = Modifier
            .padding(6.dp)
            .clickable(onClick = onClick)
            .fillMaxWidth()
            .aspectRatio(0.7f),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
        shape = RoundedCornerShape(14.dp)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(manga.coverUrl)
                    .crossfade(true)
                    .build(),
                contentDescription = displayTitle,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )

            if (isDownloaded) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)
                ) {
                    Icon(
                        Icons.Default.DownloadDone,
                        contentDescription = "Available offline",
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(6.dp)
                    )
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.86f),
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            ) {
                Text(
                    text = displayTitle,
                    modifier = Modifier.padding(8.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
