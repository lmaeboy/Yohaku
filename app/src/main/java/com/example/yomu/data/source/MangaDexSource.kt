package com.example.yomu.data.source

import com.example.yomu.domain.Chapter
import com.example.yomu.domain.Manga
import com.example.yomu.domain.Page
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder

import com.example.yomu.data.PreferencesManager
import com.example.yomu.domain.RelatedSeries

class MangaDexSource(private val prefs: PreferencesManager? = null) : Source {
    override val name: String = "MangaDex"
    private val baseUrl = "https://api.mangadex.org"
    private val webUrl = "https://mangadex.org"
    
    private val client = OkHttpClient.Builder()
        .addInterceptor { chain ->
            chain.proceed(
                chain.request().newBuilder()
                    .header("User-Agent", "Yohaku/1.2 (Android)")
                    .build()
            )
        }
        .build()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    
    private fun getCoverUrl(mangaId: String, fileName: String?): String {
        return if (fileName.isNullOrBlank()) "" else "https://uploads.mangadex.org/covers/$mangaId/$fileName.512.jpg"
    }
    
    private fun getLocalizedText(map: Map<String, String>?): String {
        if (map == null) return ""
        return map["en"] ?: map.values.firstOrNull() ?: ""
    }
    
    private fun parseDescription(element: kotlinx.serialization.json.JsonElement?): String {
        if (element == null) return ""
        return try {
            if (element.jsonObject.containsKey("en")) {
                element.jsonObject["en"]?.jsonPrimitive?.content ?: ""
            } else {
                element.jsonObject.values.firstOrNull()?.jsonPrimitive?.content ?: ""
            }
        } catch (e: Exception) {
            try {
                element.jsonPrimitive.content
            } catch (ex: Exception) {
                ""
            }
        }
    }

    override suspend fun getHotManga(period: HotPeriod): List<Manga> = withContext(Dispatchers.IO) {
        runCatching {
            // MangaDex doesn't have a direct "hot" endpoint without stats, we will sort by followedCount
            val url = "$baseUrl/manga?includes[]=cover_art&order[followedCount]=desc&limit=30&hasAvailableChapters=true&availableTranslatedLanguage[]=en&excludedTags[]=b13b2a48-c720-44a9-8c77-39c9979373fb"
            val request = Request.Builder().url(url).build()
            val response = client.newCall(request).execute()
            val body = response.body?.string() ?: throw Exception("Empty body")
            val dexResponse = json.decodeFromString<MangaDexResponse<List<MangaDexEntity>>>(body)
            
            dexResponse.data.mapNotNull { parseManga(it) }
        }.getOrElse {
            if (it is CancellationException) throw it
            it.printStackTrace()
            emptyList()
        }
    }

    override suspend fun searchManga(filters: MangaSearchFilters, page: Int): MangaSearchPage = withContext(Dispatchers.IO) {
        runCatching {
            val limit = 32
            val offset = (page - 1) * limit
            
            val urlBuilder = "$baseUrl/manga".toHttpUrlOrNull()?.newBuilder() ?: return@withContext MangaSearchPage(emptyList(), page, false)
            urlBuilder.addQueryParameter("limit", limit.toString())
            urlBuilder.addQueryParameter("offset", offset.toString())
            urlBuilder.addQueryParameter("includes[]", "cover_art")
            urlBuilder.addQueryParameter("includes[]", "author")
            
            if (filters.query.isNotBlank()) {
                urlBuilder.addQueryParameter("title", filters.query)
            }
            urlBuilder.addQueryParameter("hasAvailableChapters", "true")
            urlBuilder.addQueryParameter("availableTranslatedLanguage[]", "en")
            
            // Map our sorts to MangaDex sorts
            when (filters.sort) {
                SearchSort.BEST_MATCH -> urlBuilder.addQueryParameter("order[relevance]", if (filters.order == SearchOrder.DESCENDING) "desc" else "asc")
                SearchSort.POPULARITY -> urlBuilder.addQueryParameter("order[followedCount]", if (filters.order == SearchOrder.DESCENDING) "desc" else "asc")
                SearchSort.LATEST_UPDATES -> urlBuilder.addQueryParameter("order[latestUploadedChapter]", if (filters.order == SearchOrder.DESCENDING) "desc" else "asc")
                SearchSort.ALPHABET -> urlBuilder.addQueryParameter("order[title]", if (filters.order == SearchOrder.DESCENDING) "desc" else "asc")
                SearchSort.RECENTLY_ADDED -> urlBuilder.addQueryParameter("order[createdAt]", if (filters.order == SearchOrder.DESCENDING) "desc" else "asc")
            }
            
            // Apply adult content filter
            if (prefs?.showAdultContent == true) {
                urlBuilder.addQueryParameter("contentRating[]", "safe")
                urlBuilder.addQueryParameter("contentRating[]", "suggestive")
                urlBuilder.addQueryParameter("contentRating[]", "erotica")
                urlBuilder.addQueryParameter("contentRating[]", "pornographic")
            } else {
                urlBuilder.addQueryParameter("contentRating[]", "safe")
                urlBuilder.addQueryParameter("contentRating[]", "suggestive")
            }
            // Always exclude Doujinshi (UUID: b13b2a48-c720-44a9-8c77-39c9979373fb) because they usually have empty English chapters
            urlBuilder.addQueryParameter("excludedTags[]", "b13b2a48-c720-44a9-8c77-39c9979373fb")
            
            // Note: We are ignoring some tags/filters for brevity in this initial implementation
            // A full implementation would map our generic tags to MangaDex's specific UUID tags
            
            val request = Request.Builder().url(urlBuilder.build()).build()
            val response = client.newCall(request).execute()
            val body = response.body?.string() ?: throw Exception("Empty body")
            val dexResponse = json.decodeFromString<MangaDexResponse<List<MangaDexEntity>>>(body)
            
            val items = dexResponse.data.mapNotNull { parseManga(it) }
            
            MangaSearchPage(
                items = items,
                page = page,
                hasNextPage = (dexResponse.offset ?: 0) + items.size < (dexResponse.total ?: 0)
            )
        }.getOrElse {
            if (it is CancellationException) throw it
            it.printStackTrace()
            throw it
        }
    }

    override suspend fun getRandomManga(): Manga? = withContext(Dispatchers.IO) {
        val ratings = if (prefs?.showAdultContent == true) {
            listOf("safe", "suggestive", "erotica", "pornographic")
        } else {
            listOf("safe", "suggestive")
        }

        fun buildBaseMangaQuery(limit: Int, offset: Int, includeRelations: Boolean): okhttp3.HttpUrl? {
            val builder = "$baseUrl/manga".toHttpUrlOrNull()?.newBuilder() ?: return null
            builder.addQueryParameter("limit", limit.toString())
            builder.addQueryParameter("offset", offset.toString())
            builder.addQueryParameter("hasAvailableChapters", "true")
            builder.addQueryParameter("availableTranslatedLanguage[]", "en")
            builder.addQueryParameter("excludedTags[]", "b13b2a48-c720-44a9-8c77-39c9979373fb")
            ratings.forEach { builder.addQueryParameter("contentRating[]", it) }
            if (includeRelations) {
                builder.addQueryParameter("includes[]", "cover_art")
                builder.addQueryParameter("includes[]", "author")
            }
            return builder.build()
        }

        val pickedFromList = runCatching {
            val countUrl = buildBaseMangaQuery(limit = 1, offset = 0, includeRelations = false)
                ?: throw IllegalStateException("Invalid MangaDex URL")
            val countBody = client.newCall(Request.Builder().url(countUrl).build()).execute().use { response ->
                check(response.isSuccessful) { "MangaDex count HTTP ${response.code}" }
                response.body?.string() ?: throw Exception("Empty body")
            }
            val countResponse = json.decodeFromString<MangaDexResponse<List<MangaDexEntity>>>(countBody)
            val maxPool = minOf(countResponse.total ?: 0, 10000)
            if (maxPool <= 0) return@runCatching null

            val randomOffset = (0 until maxPool).random()
            val pickUrl = buildBaseMangaQuery(limit = 1, offset = randomOffset, includeRelations = true)
                ?: return@runCatching null
            val pickBody = client.newCall(Request.Builder().url(pickUrl).build()).execute().use { response ->
                check(response.isSuccessful) { "MangaDex pick HTTP ${response.code}" }
                response.body?.string() ?: throw Exception("Empty body")
            }
            val pickResponse = json.decodeFromString<MangaDexResponse<List<MangaDexEntity>>>(pickBody)
            pickResponse.data.firstOrNull()?.let { parseManga(it) }
        }.getOrElse {
            if (it is CancellationException) throw it
            it.printStackTrace()
            null
        }

        if (pickedFromList != null) return@withContext pickedFromList

        runCatching {
            val randomBuilder = "$baseUrl/manga/random".toHttpUrlOrNull()?.newBuilder()
                ?: return@runCatching null
            randomBuilder.addQueryParameter("includes[]", "cover_art")
            randomBuilder.addQueryParameter("includes[]", "author")
            randomBuilder.addQueryParameter("excludedTags[]", "b13b2a48-c720-44a9-8c77-39c9979373fb")
            ratings.forEach { randomBuilder.addQueryParameter("contentRating[]", it) }
            val body = client.newCall(Request.Builder().url(randomBuilder.build()).build()).execute().use { response ->
                check(response.isSuccessful) { "MangaDex random HTTP ${response.code}" }
                response.body?.string() ?: throw Exception("Empty body")
            }
            val dexResponse = json.decodeFromString<MangaDexResponse<MangaDexEntity>>(body)
            parseManga(dexResponse.data)
        }.getOrElse {
            if (it is CancellationException) throw it
            it.printStackTrace()
            null
        }
    }

    override suspend fun getMangaDetails(manga: Manga): Manga = withContext(Dispatchers.IO) {
        runCatching {
            val mangaId = extractMangaId(manga.url) ?: return@withContext manga
            val request = Request.Builder().url("$baseUrl/manga/$mangaId?includes[]=cover_art&includes[]=author&includes[]=manga").build()
            val response = client.newCall(request).execute()
            val body = response.body?.string() ?: throw Exception("Empty body")
            val dexResponse = json.decodeFromString<MangaDexResponse<MangaDexEntity>>(body)
            
            parseManga(dexResponse.data) ?: manga
        }.getOrElse {
            if (it is CancellationException) throw it
            it.printStackTrace()
            manga
        }
    }

    override suspend fun getChapterList(manga: Manga): List<Chapter> = withContext(Dispatchers.IO) {
        runCatching {
            val mangaId = extractMangaId(manga.url) ?: return@runCatching emptyList()
            android.util.Log.d("YOMU_DEBUG", "Fetching chapters for MangaDex ID: $mangaId")
            var offset = 0
            val limit = 500
            val allChapters = mutableListOf<Chapter>()
            
            while (true) {
                val url = "$baseUrl/manga/$mangaId/feed?limit=$limit&offset=$offset&translatedLanguage[]=en&order[chapter]=desc&includes[]=scanlation_group"
                val request = Request.Builder().url(url).build()
                val response = client.newCall(request).execute()
                val body = response.body?.string() ?: break
                val dexResponse = json.decodeFromString<MangaDexResponse<List<MangaDexEntity>>>(body)
                
                android.util.Log.d("YOMU_DEBUG", "MangaDex parsed ${dexResponse.data.size} chapters")
                
                if (dexResponse.data.isEmpty()) break
                
                for (ch in dexResponse.data) {
                    val attrs = ch.attributes ?: continue
                    val chNumber = attrs.chapter?.toFloatOrNull() ?: -1f
                    
                    val groupRel = ch.relationships.firstOrNull { it.type == "scanlation_group" }
                    val groupName = parseName(groupRel?.attributes?.name).ifBlank { "No Group" }
                    
                    val baseName = if (attrs.chapter.isNullOrBlank()) "Oneshot" else "Chapter ${attrs.chapter}"
                    // Append the scanlation group name to differentiate multiple uploads
                    val chapterName = "$baseName - [$groupName]"
                    
                    allChapters.add(
                        Chapter(
                            url = "$webUrl/chapter/${ch.id}",
                            name = chapterName,
                            dateUpload = attrs.publishAt ?: "",
                            chapterNumber = chNumber,
                            mangaUrl = manga.url
                        )
                    )
                }
                
                offset += limit
                if (offset >= (dexResponse.total ?: 0)) break
            }
            
            allChapters
        }.onFailure {
            android.util.Log.e("YOMU_DEBUG", "MangaDexSource getChapterList failed", it)
        }.getOrElse { emptyList() }
    }

    override suspend fun getPageList(chapter: Chapter): List<Page> = withContext(Dispatchers.IO) {
        runCatching {
            val chapterId = extractChapterId(chapter.url) ?: return@runCatching emptyList()
            val request = Request.Builder().url("$baseUrl/at-home/server/$chapterId").build()
            val response = client.newCall(request).execute()
            val body = response.body?.string() ?: throw Exception("Empty body")
            val dexResponse = json.decodeFromString<MangaDexAtHomeResponse>(body)
            
            val host = dexResponse.baseUrl
            val hash = dexResponse.chapter?.hash ?: return@runCatching emptyList()
            val files = dexResponse.chapter.data
            val dataSaverFiles = dexResponse.chapter.dataSaver
            
            files.mapIndexed { index, fileName ->
                val dataSaverFile = dataSaverFiles.getOrNull(index)
                Page(
                    index = index,
                    url = chapter.url,
                    imageUrl = "$host/data/$hash/$fileName",
                    fallbackImageUrl = dataSaverFile?.let { "https://uploads.mangadex.org/data-saver/$hash/$it" }
                )
            }
        }.getOrElse {
            if (it is CancellationException) throw it
            it.printStackTrace()
            emptyList()
        }
    }
    
    private fun parseName(element: kotlinx.serialization.json.JsonElement?): String {
        if (element == null) return ""
        return try {
            if (element is kotlinx.serialization.json.JsonObject) {
                val preferEnglish = prefs?.titleLanguage == "English"
                if (preferEnglish && element.containsKey("en")) {
                    element["en"]?.jsonPrimitive?.content ?: ""
                } else if (!preferEnglish && element.containsKey("ja-ro")) {
                    element["ja-ro"]?.jsonPrimitive?.content ?: ""
                } else if (element.containsKey("en")) {
                    element["en"]?.jsonPrimitive?.content ?: ""
                } else {
                    element.values.firstOrNull()?.jsonPrimitive?.content ?: ""
                }
            } else {
                element.jsonPrimitive.content
            }
        } catch (e: Exception) {
            ""
        }
    }

    private fun parseManga(entity: MangaDexEntity): Manga? {
        val attrs = entity.attributes ?: return null
        
        // Extract English and Romaji titles from attributes.title and altTitles
        var englishTitle = ""
        var romajiTitle = ""
        
        // Helper to check title map
        fun checkMap(map: Map<String, String>?) {
            if (map == null) return
            if (englishTitle.isBlank() && map.containsKey("en")) englishTitle = map["en"] ?: ""
            if (romajiTitle.isBlank() && map.containsKey("ja-ro")) romajiTitle = map["ja-ro"] ?: ""
        }
        
        checkMap(attrs.title?.jsonObject?.mapValues { it.value.jsonPrimitive.content })
        attrs.altTitles?.forEach { checkMap(it) }
        
        val title = englishTitle.ifBlank { romajiTitle.ifBlank { parseName(attrs.title) } }
        
        val coverRel = entity.relationships.firstOrNull { it.type == "cover_art" }
        val coverFileName = coverRel?.attributes?.fileName
        val coverUrl = getCoverUrl(entity.id, coverFileName)
        
        val authorRel = entity.relationships.firstOrNull { it.type == "author" }
        val authorName = parseName(authorRel?.attributes?.name)
        
        val description = parseDescription(attrs.description)
        
        val tags = attrs.tags?.mapNotNull { parseName(it.attributes?.name) }?.joinToString(", ") ?: ""
        val status = attrs.status ?: "Unknown"
        val isAdult = attrs.contentRating == "pornographic" || attrs.contentRating == "erotica"
        
        val relatedSeries = mutableListOf<RelatedSeries>()
        entity.relationships.forEach { rel ->
            if (rel.type == "manga" && rel.related != null) {
                // Filter out Doujinshi
                if (rel.related == "doujinshi") return@forEach
                
                // Filter out adult content from related series if adult is disabled
                val relRating = rel.attributes?.contentRating
                val isRelAdult = relRating == "pornographic" || relRating == "erotica"
                if (isRelAdult && prefs?.showAdultContent != true) return@forEach
                
                val relTitle = parseName(rel.attributes?.title)
                if (relTitle.isNotBlank()) {
                    val relationType = rel.related.replace("_", " ").replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
                    relatedSeries.add(
                        RelatedSeries(
                            url = "https://mangadex.org/title/${rel.id}",
                            title = relTitle,
                            relationType = relationType
                        )
                    )
                }
            }
        }

        return Manga(
            url = "$webUrl/title/${entity.id}",
            title = title.ifBlank { "Unknown Title" },
            coverUrl = coverUrl,
            author = authorName,
            description = description,
            status = status,
            tags = tags,
            releaseDate = attrs.year?.toString() ?: "",
            isAdult = isAdult,
            altTitles = attrs.altTitles?.mapNotNull { map -> 
                map["en"] ?: map["ja-ro"] ?: map["ja"]
            }?.distinct() ?: emptyList(),
            relatedSeries = relatedSeries,
            englishTitle = englishTitle,
            romajiTitle = romajiTitle
        )
    }
    
    private fun extractMangaId(url: String): String? {
        val match = Regex("/title/([a-f0-9\\-]+)").find(url)
        return match?.groupValues?.getOrNull(1)
    }
    
    private fun extractChapterId(url: String): String? {
        val match = Regex("/chapter/([a-f0-9\\-]+)").find(url)
        return match?.groupValues?.getOrNull(1)
    }
}
