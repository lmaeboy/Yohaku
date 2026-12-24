package com.example.yomu.ui.browse

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.example.yomu.data.source.MangaSearchFilters
import com.example.yomu.data.source.SearchOrder
import com.example.yomu.data.source.SearchSort
import com.example.yomu.data.source.WeebcentralSource
import com.example.yomu.domain.Manga
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val browseCategories = listOf(
    "Trending", "All", "Action", "Adventure", "Fantasy", "Romance", "Sci-fi", "Mystery"
)

private val statusOptions = listOf("Ongoing", "Complete", "Hiatus", "Canceled")
private val typeOptions = listOf("Manga", "Manhwa", "Manhua", "OEL")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseScreen(onMangaClick: (String) -> Unit) {
    val context = LocalContext.current
    val sourceManager = remember { com.example.yomu.data.source.SourceManager(context) }
    val source = remember { sourceManager.composite }
    val coroutineScope = rememberCoroutineScope()

    var searchQuery by remember { mutableStateOf("") }
    val prefs = remember { com.example.yomu.data.PreferencesManager(context) }
    val titleLanguage by prefs.titleLanguageFlow.collectAsState()
    var selectedCategory by rememberSaveable { mutableStateOf("Trending") }
    var filters by remember { mutableStateOf(MangaSearchFilters()) }
    var searchResults by remember { mutableStateOf<List<Manga>>(emptyList()) }
    var currentPage by remember { mutableStateOf(1) }
    var hasNextPage by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    var isLoadingMore by remember { mutableStateOf(false) }
    var isLoadingRandom by remember { mutableStateOf(false) }
    var showFilters by rememberSaveable { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var reloadToken by remember { mutableStateOf(0) }
    val snackbarHostState = remember { SnackbarHostState() }

    fun effectiveFilters(pageQuery: String = searchQuery): MangaSearchFilters {
        val selectedTag = selectedCategory.takeUnless { it == "Trending" || it == "All" }
        return filters.copy(
            query = pageQuery.trim(),
            includedTags = filters.includedTags + listOfNotNull(selectedTag),
            sort = if (pageQuery.isNotBlank() && filters.sort == SearchSort.POPULARITY) {
                SearchSort.BEST_MATCH
            } else {
                filters.sort
            }
        )
    }

    LaunchedEffect(searchQuery, selectedCategory, filters, reloadToken) {
        if (searchQuery.isNotBlank()) delay(500)
        isLoading = true
        errorMessage = null
        currentPage = 1

        try {
            val isUnfilteredTrending = selectedCategory == "Trending" &&
                searchQuery.isBlank() &&
                filters == MangaSearchFilters()

            if (isUnfilteredTrending) {
                searchResults = source.getHotManga()
                hasNextPage = false
            } else {
                val result = source.searchManga(effectiveFilters(), 1)
                searchResults = result.items
                hasNextPage = result.hasNextPage
            }
        } catch (error: Throwable) {
            if (error is CancellationException) throw error
            searchResults = emptyList()
            hasNextPage = false
            errorMessage = error.message ?: "We couldn't load manga right now."
        } finally {
            isLoading = false
        }
    }

    if (showFilters) {
        BrowseFilterSheet(
            filters = filters,
            onDismiss = { showFilters = false },
            onApply = { updated ->
                filters = updated
                if (selectedCategory == "Trending") selectedCategory = "All"
                showFilters = false
            }
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .padding(paddingValues)
                .fillMaxSize()
                .padding(horizontal = 20.dp)
        ) {
            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Browse",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                FilledTonalIconButton(
                    onClick = {
                        if (!isLoadingRandom) {
                            coroutineScope.launch {
                                isLoadingRandom = true
                                val randomManga = source.getRandomManga()
                                isLoadingRandom = false
                                if (randomManga != null) onMangaClick(randomManga.url)
                                else snackbarHostState.showSnackbar("We couldn't pick a random manga. Try again.")
                            }
                        }
                    },
                    enabled = !isLoadingRandom
                ) {
                    if (isLoadingRandom) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Casino, contentDescription = "Open a random manga")
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Search titles") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (searchQuery.isNotBlank()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear search")
                            }
                        }
                        IconButton(onClick = { showFilters = true }) {
                            Icon(
                                Icons.Default.FilterList,
                                contentDescription = "Search filters",
                                tint = if (filters == MangaSearchFilters()) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.primary
                                }
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(26.dp)
            )

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                browseCategories.forEach { category ->
                    FilterChip(
                        selected = category == selectedCategory,
                        onClick = { selectedCategory = category },
                        label = { Text(category) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val heading = when {
                    searchQuery.isNotBlank() -> "Results for \"$searchQuery\""
                    selectedCategory == "Trending" -> "Hot this week"
                    selectedCategory == "All" -> "All manga"
                    else -> "$selectedCategory manga"
                }
                Text(heading, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                if (!isLoading) {
                    Text(
                        text = if (hasNextPage) "${searchResults.size}+ titles" else "${searchResults.size} titles",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            when {
                isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }

                errorMessage != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(errorMessage.orEmpty(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(onClick = { reloadToken++ }) {
                            Icon(Icons.Default.Refresh, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Try again")
                        }
                    }
                }

                searchResults.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("No manga matched these filters", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                else -> LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(searchResults, key = { it.url }) { manga ->
                        BrowseMangaCard(
                            manga = manga, 
                            titleLanguage = titleLanguage,
                            onClick = { onMangaClick(manga.url) }
                        )
                    }

                    if (hasNextPage) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Button(
                                onClick = {
                                    if (!isLoadingMore) {
                                        coroutineScope.launch {
                                            isLoadingMore = true
                                            try {
                                                val nextPage = currentPage + 1
                                                val result = source.searchManga(effectiveFilters(), nextPage)
                                                searchResults = (searchResults + result.items).distinctBy { it.url }
                                                currentPage = nextPage
                                                hasNextPage = result.hasNextPage
                                            } catch (error: Throwable) {
                                                errorMessage = error.message ?: "The next page couldn't be loaded."
                                            } finally {
                                                isLoadingMore = false
                                            }
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                enabled = !isLoadingMore
                            ) {
                                if (isLoadingMore) {
                                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text(if (isLoadingMore) "Loading…" else "Load more")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowseMangaCard(manga: Manga, titleLanguage: String, onClick: () -> Unit) {
    val displayTitle = if (titleLanguage == "English" && manga.englishTitle.isNotBlank()) {
        manga.englishTitle
    } else if (titleLanguage == "Romaji" && manga.romajiTitle.isNotBlank()) {
        manga.romajiTitle
    } else {
        manga.title
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(bottom = 2.dp)
    ) {
        AsyncImage(
            model = ImageRequest.Builder(LocalContext.current)
                .data(manga.coverUrl)
                .crossfade(true)
                .build(),
            contentDescription = displayTitle,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .height(232.dp)
                .clip(RoundedCornerShape(16.dp))
        )
        Column(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalAlignment = Alignment.Start
        ) {
                Text(
                    text = displayTitle,
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val firstTag = manga.tags.split(",").firstOrNull()?.trim().orEmpty()
                val realMetadata = listOf(firstTag, manga.type, manga.releaseDate)
                    .filter { it.isNotBlank() }
                    .distinct()
                    .take(2)
                    .joinToString(" · ")
                    .ifBlank { manga.status.takeUnless { it == "Unknown" }.orEmpty() }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    manga.rating?.let { rating ->
                        Icon(
                            Icons.Default.Star,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("$rating", style = MaterialTheme.typography.bodySmall)
                        if (realMetadata.isNotBlank()) Text(" · ", style = MaterialTheme.typography.bodySmall)
                    }
                    Text(
                        text = realMetadata,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BrowseFilterSheet(
    filters: MangaSearchFilters,
    onDismiss: () -> Unit,
    onApply: (MangaSearchFilters) -> Unit
) {
    var draft by remember(filters) { mutableStateOf(filters) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Text("Browse filters", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(
                "Advanced search",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(20.dp))
            FilterSectionTitle("Sort by")
            ScrollableFilterRow {
                SearchSort.entries.forEach { sort ->
                    FilterChip(
                        selected = draft.sort == sort,
                        onClick = { draft = draft.copy(sort = sort) },
                        label = { Text(sort.label) }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Descending order", fontWeight = FontWeight.Medium)
                    Text("Show newest or most popular first", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = draft.order == SearchOrder.DESCENDING,
                    onCheckedChange = {
                        draft = draft.copy(order = if (it) SearchOrder.DESCENDING else SearchOrder.ASCENDING)
                    }
                )
            }

            HorizontalDivider()
            Spacer(Modifier.height(16.dp))
            FilterSectionTitle("Status")
            ScrollableFilterRow {
                statusOptions.forEach { status ->
                    FilterChip(
                        selected = status in draft.includedStatuses,
                        onClick = {
                            draft = draft.copy(
                                includedStatuses = if (status in draft.includedStatuses) {
                                    draft.includedStatuses - status
                                } else {
                                    draft.includedStatuses + status
                                }
                            )
                        },
                        label = { Text(status) }
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            FilterSectionTitle("Type")
            ScrollableFilterRow {
                typeOptions.forEach { type ->
                    FilterChip(
                        selected = type in draft.includedTypes,
                        onClick = {
                            draft = draft.copy(
                                includedTypes = if (type in draft.includedTypes) {
                                    draft.includedTypes - type
                                } else {
                                    draft.includedTypes + type
                                }
                            )
                        },
                        label = { Text(type) }
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            FilterSectionTitle("Anime adaptation")
            ScrollableFilterRow {
                listOf("Any", "True", "False").forEach { value ->
                    FilterChip(
                        selected = draft.anime == value,
                        onClick = { draft = draft.copy(anime = value) },
                        label = { Text(if (value == "True") "Yes" else if (value == "False") "No" else value) }
                    )
                }
            }

            Spacer(Modifier.height(24.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    onClick = { draft = MangaSearchFilters() },
                    modifier = Modifier.weight(1f)
                ) { Text("Reset") }
                Button(
                    onClick = { onApply(draft) },
                    modifier = Modifier.weight(1f)
                ) { Text("Apply") }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun FilterSectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun ScrollableFilterRow(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        content = content
    )
}
