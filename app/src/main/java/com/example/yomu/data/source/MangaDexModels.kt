package com.example.yomu.data.source

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class MangaDexResponse<T>(
    val result: String,
    val response: String = "",
    val data: T,
    val limit: Int? = null,
    val offset: Int? = null,
    val total: Int? = null
)

@Serializable
data class MangaDexEntity(
    val id: String,
    val type: String,
    val attributes: MangaDexAttributes? = null,
    val relationships: List<MangaDexRelationship> = emptyList()
)

@Serializable
data class MangaDexAttributes(
    val title: JsonElement? = null,
    val description: JsonElement? = null, // Description can be a Map or a String depending on the endpoint...
    val altTitles: List<Map<String, String>>? = null,
    val status: String? = null,
    val year: Int? = null,
    val contentRating: String? = null,
    val tags: List<MangaDexEntity>? = null,
    val name: JsonElement? = null, // for tags and groups (Map) and authors (String)
    val fileName: String? = null, // for cover_art
    
    // For chapters
    val volume: String? = null,
    val chapter: String? = null,
    val translatedLanguage: String? = null,
    val publishAt: String? = null
)

@Serializable
data class MangaDexRelationship(
    val id: String,
    val type: String,
    val related: String? = null,
    val attributes: MangaDexAttributes? = null
)

@Serializable
data class MangaDexAtHomeResponse(
    val result: String,
    val baseUrl: String = "",
    val chapter: MangaDexAtHomeChapter? = null
)

@Serializable
data class MangaDexAtHomeChapter(
    val hash: String,
    val data: List<String>,
    val dataSaver: List<String> = emptyList()
)
