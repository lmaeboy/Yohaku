package com.example.yomu.data.source

import com.example.yomu.domain.Chapter
import com.example.yomu.domain.Manga
import com.example.yomu.domain.Page

enum class SearchSort(val parameter: String, val label: String) {
    BEST_MATCH("Best Match", "Best match"),
    POPULARITY("Popularity", "Popularity"),
    LATEST_UPDATES("Latest Updates", "Latest updates"),
    ALPHABET("Alphabet", "A–Z"),
    RECENTLY_ADDED("Recently Added", "Recently added")
}

enum class SearchOrder(val parameter: String) {
    ASCENDING("Ascending"),
    DESCENDING("Descending")
}

enum class HotPeriod(val parameter: String) {
    WEEKLY("weekly_views"),
    MONTHLY("monthly_views"),
    ALL_TIME("total_views")
}

data class MangaSearchFilters(
    val query: String = "",
    val includedTags: Set<String> = emptySet(),
    val includedStatuses: Set<String> = emptySet(),
    val includedTypes: Set<String> = emptySet(),
    val sort: SearchSort = SearchSort.POPULARITY,
    val order: SearchOrder = SearchOrder.DESCENDING,
    val official: String = "Any",
    val anime: String = "Any",
    val adult: String = "False"
)

data class MangaSearchPage(
    val items: List<Manga>,
    val page: Int,
    val hasNextPage: Boolean
)

interface Source {
    val name: String
    
    suspend fun getHotManga(period: HotPeriod = HotPeriod.WEEKLY): List<Manga>
    suspend fun searchManga(filters: MangaSearchFilters, page: Int): MangaSearchPage
    suspend fun getRandomManga(): Manga?
    suspend fun getMangaDetails(manga: Manga): Manga
    suspend fun getChapterList(manga: Manga): List<Chapter>
    suspend fun getPageList(chapter: Chapter): List<Page>
}
