package com.example.yomu.data.source

import com.example.yomu.domain.Chapter
import com.example.yomu.domain.Manga
import com.example.yomu.domain.Page
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URLEncoder

import com.example.yomu.data.PreferencesManager
import com.example.yomu.domain.RelatedSeries

class WeebcentralSource(private val prefs: PreferencesManager? = null) : Source {
    override val name: String = "Weebcentral"
    private val baseUrl = "https://weebcentral.com"
    private val pageSize = 32

    private val headers = mapOf(
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36",
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8",
        "Accept-Language" to "en-US,en;q=0.5"
    )

    override suspend fun getHotManga(period: HotPeriod): List<Manga> = withContext(Dispatchers.IO) {
        // WeebCentral's hot-series endpoint doesn't return genres/types in the HTML cards.
        // Instead, we use the search endpoint sorted by popularity, which returns full cards.
        val filters = MangaSearchFilters(query = "", sort = SearchSort.POPULARITY, order = SearchOrder.DESCENDING)
        searchManga(filters, 1).items
    }

    override suspend fun searchManga(filters: MangaSearchFilters, page: Int): MangaSearchPage = withContext(Dispatchers.IO) {
        runCatching {
            val safePage = page.coerceAtLeast(1)
            val parameters = buildList {
                add("text" to filters.query.trim())
                add("sort" to filters.sort.parameter)
                add("order" to filters.order.parameter)
                add("official" to filters.official)
                add("anime" to filters.anime)
                add("adult" to if (prefs?.showAdultContent == true) "Any" else "False")
                add("limit" to pageSize.toString())
                add("offset" to ((safePage - 1) * pageSize).toString())
                add("display_mode" to "Full Display")
                filters.includedTags.forEach { add("included_tag" to it) }
                filters.includedStatuses.forEach { add("included_status" to it) }
                filters.includedTypes.forEach { add("included_type" to it) }
            }
            val queryString = parameters.joinToString("&") { (key, value) ->
                "${encode(key)}=${encode(value)}"
            }
            val doc = Jsoup.connect("$baseUrl/search/data?$queryString").headers(headers).get()
            val items = doc.select("article.bg-base-300")
                .mapNotNull(::parseSearchCard)
                .distinctBy { it.url }

            MangaSearchPage(
                items = items,
                page = safePage,
                hasNextPage = items.size >= pageSize
            )
        }.getOrElse {
            if (it is CancellationException) throw it
            it.printStackTrace()
            throw it
        }
    }

    override suspend fun getRandomManga(): Manga? = withContext(Dispatchers.IO) {
        runCatching {
            for (attempt in 0 until 3) {
                val response = Jsoup.connect("$baseUrl/series/random")
                    .headers(headers)
                    .followRedirects(true)
                    .execute()
                val doc = response.parse()
                val url = doc.location().ifBlank { response.url().toString() }
                val seed = Manga(
                    url = url,
                    title = doc.selectFirst("h1")?.text().orEmpty(),
                    coverUrl = doc.selectFirst("meta[property=og:image]")?.attr("content").orEmpty()
                )
                val parsed = parseMangaDetails(doc, seed)
                if (prefs?.showAdultContent == true || !parsed.isAdult) {
                    return@runCatching parsed
                }
            }
            null
        }.getOrElse {
            if (it is CancellationException) throw it
            it.printStackTrace()
            null
        }
    }

    override suspend fun getMangaDetails(manga: Manga): Manga = withContext(Dispatchers.IO) {
        runCatching {
            val doc = Jsoup.connect(manga.url).headers(headers).get()
            parseMangaDetails(doc, manga)
        }.getOrElse {
            if (it is CancellationException) throw it
            it.printStackTrace()
            manga
        }
    }
    override suspend fun getChapterList(manga: Manga): List<Chapter> = withContext(Dispatchers.IO) {
        runCatching {
            val seriesId = Regex("/series/([A-Z0-9]+)").find(manga.url)?.groupValues?.getOrNull(1)
            if (seriesId == null) return@runCatching emptyList()
            val chapterListUrl = "$baseUrl/series/$seriesId/full-chapter-list"
            val chapterDoc = Jsoup.connect(chapterListUrl).headers(headers).get()
            chapterDoc.select("div[x-data]").mapNotNull { element ->
                val link = element.selectFirst("a[href*=/chapters/]") ?: return@mapNotNull null
                val url = absoluteUrl(link.attr("href"))
                val name = link.selectFirst("span.flex > span")?.text() ?: link.text()
                val chapterNumber = Regex("""\b(\d+(?:\.\d+)?)\b""")
                    .find(name)?.groupValues?.getOrNull(1)?.toFloatOrNull() ?: -1f
                if (url.isBlank()) null else Chapter(
                    url = url,
                    name = name,
                    dateUpload = element.selectFirst("time")?.attr("datetime").orEmpty(),
                    chapterNumber = chapterNumber,
                    mangaUrl = manga.url
                )
            }.distinctBy { it.url }
        }.getOrElse {
            if (it is CancellationException) throw it
            it.printStackTrace()
            emptyList()
        }
    }

    private fun extractPageImageUrls(doc: Document): List<String> {
        val candidates = doc.select("section[x-data~=scroll] img").ifEmpty {
            doc.select("img[alt~=^Page\\s+\\d+]").ifEmpty {
                doc.select("section img")
            }
        }
        val excludedTokens = listOf("/static/", "brand", "logo", "avatar", "icon", "404")
        return candidates.mapNotNull { element ->
            if (element.parents().any { it.tagName().lowercase() in setOf("header", "nav", "footer") }) {
                return@mapNotNull null
            }
            val rawSrc = element.attr("src").takeIf { it.isNotBlank() }
                ?: element.attr("data-src").takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val imageUrl = absoluteUrl(rawSrc)
            val altText = element.attr("alt")
            val combinedLower = "${imageUrl.lowercase()} ${altText.lowercase()}"
            if (excludedTokens.any { token -> token in combinedLower }) {
                return@mapNotNull null
            }
            imageUrl
        }.distinct()
    }

    override suspend fun getPageList(chapter: Chapter): List<Page> = withContext(Dispatchers.IO) {
        runCatching {
            val pageUrl = "${chapter.url}/images?is_prev=False&current_page=1&reading_style=long_strip"
            val response = Jsoup.connect(pageUrl)
                .headers(headers)
                .ignoreHttpErrors(true)
                .execute()
            var imageUrls = if (response.statusCode() in 200..299) {
                extractPageImageUrls(response.parse())
            } else {
                emptyList()
            }

            if (imageUrls.isEmpty()) {
                val fallbackResponse = Jsoup.connect(chapter.url)
                    .headers(headers)
                    .ignoreHttpErrors(true)
                    .execute()
                if (fallbackResponse.statusCode() in 200..299) {
                    imageUrls = extractPageImageUrls(fallbackResponse.parse())
                }
            }

            imageUrls.mapIndexed { index, imageUrl ->
                Page(index = index, url = chapter.url, imageUrl = imageUrl)
            }
        }.getOrElse {
            if (it is CancellationException) throw it
            it.printStackTrace()
            emptyList()
        }
    }

    private fun parseSearchCard(card: Element): Manga? {
        val link = card.selectFirst("a[href*=/series/]") ?: return null
        val url = link.absUrl("href").ifBlank { absoluteUrl(link.attr("href")) }
        val image = card.selectFirst("img")
        val title = card.selectFirst("a.line-clamp-1")?.text()
            ?.takeIf { it.isNotBlank() }
            ?: image?.attr("alt")?.removeSuffix(" cover")
            ?: return null
        val coverUrl = image?.absUrl("src")?.ifBlank { image.attr("src") }.orEmpty()
        val tags = valueForLabel(card, "Tag(s)")
        val year = valueForLabel(card, "Year")
        val status = valueForLabel(card, "Status").ifBlank { "Unknown" }
        val type = valueForLabel(card, "Type")
        val authors = card.select("a[href*=author]").joinToString(", ") { it.text() }
        
        // Weebcentral search card URLs usually look like: /series/id/Alt-Title-With-Dashes
        val altTitle = url.substringAfterLast("/").replace("-", " ")
        val altTitlesList = if (altTitle.isNotBlank() && altTitle != url) listOf(altTitle) else emptyList()
        
        // Weebcentral cards don't have all info, so we guess title language
        val englishTitle = title
        val romajiTitle = altTitle.takeIf { it != title } ?: ""

        return Manga(
            url = url,
            title = title,
            coverUrl = absoluteUrl(coverUrl),
            author = authors,
            status = status,
            tags = tags,
            releaseDate = year,
            hasAnime = card.select("[data-tip='Anime Adaptation']").isNotEmpty(),
            isAdult = card.select("[data-tip='Adult Content']").isNotEmpty(),
            type = type,
            rating = parseRating(card),
            altTitles = altTitlesList,
            englishTitle = englishTitle,
            romajiTitle = romajiTitle
        )
    }

    private fun parseMangaDetails(doc: Document, manga: Manga): Manga {
        var author = manga.author.ifBlank { "Unknown" }
        var description = manga.description.ifBlank { "No description available." }
        var status = manga.status
        var title = manga.title
        var coverUrl = manga.coverUrl
        var tags = manga.tags
        var releaseDate = manga.releaseDate
        var hasAnime = manga.hasAnime
        var isAdult = manga.isAdult
        var type = manga.type

        coverUrl = doc.selectFirst("meta[property=og:image]")?.attr("content")
            ?.takeIf { it.isNotBlank() }
            ?: coverUrl
        title = doc.selectFirst("h1")?.text()?.takeIf { it.isNotBlank() } ?: title

        doc.select("strong").forEach { strong ->
            val label = strong.text().trim().trimEnd(':').lowercase()
            val parent = strong.parent() ?: return@forEach
            val value = parent.text().removePrefix(strong.text()).trim().trimStart(':').trim()
            when {
                label.startsWith("author") -> author = parent.select("a").joinToString(", ") { it.text() }.ifBlank { value }
                label.startsWith("status") -> status = parent.select("a").text().ifBlank { value }
                label.startsWith("released") -> releaseDate = value
                label.startsWith("type") -> type = value
                label.startsWith("anime adaptation") -> hasAnime = value.equals("yes", ignoreCase = true)
                label.startsWith("adult content") -> isAdult = value.equals("yes", ignoreCase = true)
                label.startsWith("tag") -> tags = parent.select("a").joinToString(", ") { it.text() }.ifBlank { value }
            }
        }

        doc.selectFirst("li:has(strong:contains(Description)) > p")?.text()?.takeIf { it.isNotBlank() }?.let {
            description = it
        } ?: doc.select("p").maxByOrNull { it.text().length }?.text()?.takeIf { it.isNotBlank() }?.let {
            description = it
        }

        var altTitles = manga.altTitles
        doc.selectFirst("li:has(strong:contains(Associated Name(s))) > ul")?.select("li")?.map { it.text() }?.let { names ->
            altTitles = (altTitles + names).distinct()
        }

        val relatedSeries = mutableListOf<RelatedSeries>()
        doc.selectFirst("li:has(strong:contains(Related Series(s))) > ul")?.select("li")?.forEach { li ->
            val a = li.selectFirst("a")
            val relTitle = a?.text()
            val url = a?.attr("href")
            val relationType = li.selectFirst("span")?.text()?.removePrefix("(")?.removeSuffix(")") ?: ""
            if (!relTitle.isNullOrBlank() && !url.isNullOrBlank()) {
                relatedSeries.add(RelatedSeries(url = absoluteUrl(url), title = relTitle, relationType = relationType))
            }
        }

        // WeebCentral defaults to English for the main title, but sometimes it's Romaji
        // We will assign englishTitle and romajiTitle based on a heuristic
        val englishTitle = title
        val romajiTitle = altTitles.firstOrNull { it != title } ?: ""

        return manga.copy(
            author = author,
            description = description,
            status = status,
            title = title,
            coverUrl = absoluteUrl(coverUrl),
            tags = tags,
            releaseDate = releaseDate,
            hasAnime = hasAnime,
            isAdult = isAdult,
            type = type,
            rating = parseRating(doc) ?: manga.rating,
            altTitles = altTitles,
            relatedSeries = relatedSeries,
            englishTitle = englishTitle,
            romajiTitle = romajiTitle
        )
    }

    private fun valueForLabel(element: Element, label: String): String {
        val strong = element.select("strong").firstOrNull {
            it.text().trim().trimEnd(':').equals(label, ignoreCase = true)
        } ?: return ""
        val parent = strong.parent() ?: return ""
        return parent.text()
            .removePrefix(strong.text())
            .trim()
            .trimStart(':')
            .trim()
            .trimEnd(',')
    }

    private fun parseRating(element: Element): Float? {
        val ratingText = element.select("[data-rating], [class*=rating], [class*=score]")
            .joinToString(" ") { candidate ->
                candidate.attr("data-rating").ifBlank { candidate.text() }
            }
        return Regex("""\b(\d(?:\.\d+)?)\b""")
            .find(ratingText)?.groupValues?.getOrNull(1)?.toFloatOrNull()
    }

    private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())

    private fun absoluteUrl(url: String): String = when {
        url.isBlank() -> ""
        url.startsWith("//") -> "https:$url"
        url.startsWith("/") -> "$baseUrl$url"
        else -> url
    }
}
