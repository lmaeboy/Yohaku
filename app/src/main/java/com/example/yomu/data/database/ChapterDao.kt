package com.example.yomu.data.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
@JvmSuppressWildcards
interface ChapterDao {
    @Query("SELECT * FROM chapters WHERE mangaUrl = :mangaUrl ORDER BY chapterNumber DESC")
    fun getChapters(mangaUrl: String): Flow<List<ChapterEntity>>

    @Query("SELECT * FROM chapters WHERE mangaUrl = :mangaUrl ORDER BY chapterNumber DESC")
    suspend fun getChaptersList(mangaUrl: String): List<ChapterEntity>

    @Query("SELECT * FROM chapters ORDER BY chapterNumber DESC")
    fun getAllChapters(): Flow<List<ChapterEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertChapters(chapters: List<ChapterEntity>): List<Long>

    @Query("UPDATE chapters SET mangaUrl = :newMangaUrl WHERE url IN (:urls)")
    suspend fun updateMangaUrls(newMangaUrl: String, urls: List<String>): Int

    @Query("UPDATE chapters SET isRead = 1 WHERE mangaUrl = :mangaUrl")
    suspend fun markChaptersRead(mangaUrl: String): Int

    @Query("UPDATE chapters SET isRead = :isRead WHERE url = :chapterUrl")
    suspend fun setChapterRead(chapterUrl: String, isRead: Boolean): Int

    @Update
    suspend fun updateChapter(chapter: ChapterEntity): Int

    @Query("SELECT * FROM chapters WHERE url = :chapterUrl")
    suspend fun getChapter(chapterUrl: String): ChapterEntity?
    
    @Query("UPDATE chapters SET isRead = 0, lastReadPage = 0, lastReadPanel = 0, lastReadAt = 0 WHERE mangaUrl = :mangaUrl")
    suspend fun clearReadingProgress(mangaUrl: String): Int
}
