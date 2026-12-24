package com.example.yomu.data.source

import android.content.Context
import com.example.yomu.data.PreferencesManager
import com.example.yomu.domain.Chapter
import com.example.yomu.domain.Manga
import com.example.yomu.domain.Page
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

class SourceManager(context: Context) {
    private val prefs = PreferencesManager(context)
    private val mangadex = MangaDexSource(prefs)
    private val weebcentral = WeebcentralSource(prefs)
    
    // We can use a composite source for unified operations
    val composite = CompositeSource(this)

    fun getActiveSources(): List<Source> {
        val active = mutableListOf<Source>()
        if (prefs.isMangaDexEnabled) active.add(mangadex)
        if (prefs.isWeebCentralEnabled) active.add(weebcentral)
        return active
    }

    fun getSourceForUrl(url: String): Source {
        if (url.startsWith("composite:")) return composite
        return if (url.contains("mangadex.org") || url.startsWith("mangadex:")) {
            mangadex
        } else {
            weebcentral
        }
    }
}

class CompositeSource(private val sourceManager: SourceManager) : Source {
    override val name: String = "Unified"

    override suspend fun getHotManga(period: HotPeriod): List<Manga> = coroutineScope {
        val sources = sourceManager.getActiveSources()
        val results = sources.map { source ->
            async {
                try {
                    source.getHotManga(period)
                } catch (e: Exception) {
                    emptyList()
                }
            }
        }.awaitAll()
        
        mergeDuplicateManga(interleaveLists(results))
    }

    override suspend fun searchManga(filters: MangaSearchFilters, page: Int): MangaSearchPage = coroutineScope {
        val sources = sourceManager.getActiveSources()
        val results = sources.map { source ->
            async {
                try {
                    source.searchManga(filters, page)
                } catch (e: Exception) {
                    MangaSearchPage(emptyList(), page, false)
                }
            }
        }.awaitAll()
        
        val allItems = mergeDuplicateManga(interleaveLists(results.map { it.items }))
        val hasNextPage = results.any { it.hasNextPage }
        
        MangaSearchPage(allItems, page, hasNextPage)
    }

    override suspend fun getRandomManga(): Manga? = coroutineScope {
        val sources = sourceManager.getActiveSources().shuffled()
        if (sources.isEmpty()) return@coroutineScope null

        var picked: Manga? = null
        var pickedSource: Source? = null
        for (source in sources) {
            val candidate = try {
                source.getRandomManga()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (candidate != null) {
                picked = candidate
                pickedSource = source
                break
            }
        }

        val baseManga = picked ?: return@coroutineScope null
        if (sources.size <= 1) return@coroutineScope baseManga

        val searchTitle = baseManga.englishTitle.ifBlank { baseManga.title }
        val otherItems = sources
            .filter { it !== pickedSource }
            .map { other ->
                async {
                    try {
                        other.searchManga(MangaSearchFilters(query = searchTitle), 1).items
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        emptyList()
                    }
                }
            }
            .awaitAll()
            .flatten()

        mergeDuplicateManga(listOf(baseManga) + otherItems).firstOrNull() ?: baseManga
    }

    override suspend fun getMangaDetails(manga: Manga): Manga = coroutineScope {
        val urls = if (manga.url.startsWith("composite:")) manga.url.removePrefix("composite:").split("|") else listOf(manga.url)
        
        if (urls.size == 1) {
            val primaryUrl = urls.first()
            val details = sourceManager.getSourceForUrl(primaryUrl).getMangaDetails(manga.copy(url = primaryUrl))
            return@coroutineScope details.copy(url = manga.url)
        }

        val results = urls.map { u ->
            async {
                try {
                    sourceManager.getSourceForUrl(u).getMangaDetails(manga.copy(url = u))
                } catch (e: Exception) {
                    null
                }
            }
        }.awaitAll().filterNotNull()

        if (results.isEmpty()) return@coroutineScope manga

        val primary = results.first()
        val mergedAltTitles = results.flatMap { it.altTitles }.distinct()
        val mergedTags = results.flatMap { it.tags.split(", ") }.map { it.trim() }.filter { it.isNotBlank() }.distinct().joinToString(", ")
        val mergedRelated = results.flatMap { it.relatedSeries }.distinctBy { it.title.lowercase() }

        return@coroutineScope primary.copy(
            url = manga.url,
            altTitles = mergedAltTitles,
            tags = mergedTags,
            relatedSeries = mergedRelated
        )
    }

    override suspend fun getChapterList(manga: Manga): List<Chapter> = coroutineScope {
        val urls = if (manga.url.startsWith("composite:")) manga.url.removePrefix("composite:").split("|") else listOf(manga.url)
        
        if (urls.size == 1) {
            return@coroutineScope sourceManager.getSourceForUrl(urls.first()).getChapterList(manga)
        }
        
        val allChapters = urls.map { u ->
            async {
                try {
                    val source = sourceManager.getSourceForUrl(u)
                    val chaps = source.getChapterList(manga.copy(url = u))
                    android.util.Log.d("YOMU_DEBUG", "Fetched ${chaps.size} chapters from ${source.name} for url $u")
                    chaps
                } catch (e: Exception) {
                    android.util.Log.e("YOMU_DEBUG", "Error fetching chapters for $u", e)
                    emptyList()
                }
            }
        }.awaitAll().flatten()
        
        android.util.Log.d("YOMU_DEBUG", "Total chapters before merge: ${allChapters.size}")
        
        val mergedChapters = allChapters.groupBy { if (it.chapterNumber > 0) it.chapterNumber.toString() else it.name }
            .map { (_, chaps) ->
                if (chaps.size > 1) {
                    chaps.find { it.url.contains("weebcentral") } ?: chaps.first()
                } else {
                    chaps.first()
                }
            }
            
        android.util.Log.d("YOMU_DEBUG", "Total chapters after merge: ${mergedChapters.size}")
        mergedChapters.sortedByDescending { it.chapterNumber }.map { it.copy(mangaUrl = manga.url) }
    }

    override suspend fun getPageList(chapter: Chapter): List<Page> {
        return sourceManager.getSourceForUrl(chapter.url).getPageList(chapter)
    }
    
    private fun mergeDuplicateManga(allItems: List<Manga>): List<Manga> {
        val mergedItems = mutableListOf<Manga>()
        for (item in allItems) {
            val itemKeys = (listOf(item.title, item.englishTitle, item.romajiTitle) + item.altTitles)
                .map { it.lowercase().replace(Regex("[^a-z0-9]"), "") }
                .filter { it.isNotBlank() }
                .toSet()

            val existingIndex = mergedItems.indexOfFirst { existing ->
                val existingKeys = (listOf(existing.title, existing.englishTitle, existing.romajiTitle) + existing.altTitles)
                    .map { it.lowercase().replace(Regex("[^a-z0-9]"), "") }
                    .filter { it.isNotBlank() }
                    .toSet()
                itemKeys.intersect(existingKeys).isNotEmpty()
            }

            if (existingIndex != -1) {
                val existing = mergedItems[existingIndex]
                val itemScore = item.description.length + (if (item.tags.isNotBlank()) 100 else 0)
                val existingScore = existing.description.length + (if (existing.tags.isNotBlank()) 100 else 0)
                
                val newUrl = if (existing.url.startsWith("composite:")) "${existing.url}|${item.url}" else "composite:${existing.url}|${item.url}"
                val mergedAltTitles = (existing.altTitles + item.altTitles).distinct()
                val mergedEnglishTitle = existing.englishTitle.ifBlank { item.englishTitle }
                val mergedRomajiTitle = existing.romajiTitle.ifBlank { item.romajiTitle }
                
                if (itemScore > existingScore) {
                    mergedItems[existingIndex] = item.copy(
                        url = newUrl, 
                        altTitles = mergedAltTitles,
                        englishTitle = mergedEnglishTitle,
                        romajiTitle = mergedRomajiTitle
                    )
                } else {
                    mergedItems[existingIndex] = existing.copy(
                        url = newUrl, 
                        altTitles = mergedAltTitles,
                        englishTitle = mergedEnglishTitle,
                        romajiTitle = mergedRomajiTitle
                    )
                }
            } else {
                mergedItems.add(item)
            }
        }
        return mergedItems
    }
    
    private fun <T> interleaveLists(lists: List<List<T>>): List<T> {
        val result = mutableListOf<T>()
        var index = 0
        var itemsAdded = true
        while (itemsAdded) {
            itemsAdded = false
            for (list in lists) {
                if (index < list.size) {
                    result.add(list[index])
                    itemsAdded = true
                }
            }
            index++
        }
        return result
    }
}
