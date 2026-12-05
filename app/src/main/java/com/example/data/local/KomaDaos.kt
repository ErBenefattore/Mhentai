package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface GalleryDao {

  @Query("SELECT * FROM galleries WHERE storageKey = :storageKey LIMIT 1")
  suspend fun getByStorageKey(storageKey: String): GalleryEntity?

  @Query("SELECT * FROM galleries WHERE storageKey = :storageKey LIMIT 1")
  fun observeByStorageKey(storageKey: String): Flow<GalleryEntity?>

  @Query("SELECT * FROM galleries WHERE isFavorite = 1 ORDER BY favoritedAt DESC")
  fun observeFavorites(): Flow<List<GalleryEntity>>

  @Query("SELECT * FROM galleries WHERE isDownloaded = 1 ORDER BY downloadedAt DESC")
  fun observeDownloads(): Flow<List<GalleryEntity>>

  @Query("SELECT * FROM galleries WHERE lastReadAt > 0 ORDER BY lastReadAt DESC LIMIT 100")
  fun observeHistory(): Flow<List<GalleryEntity>>

  @Query("SELECT * FROM galleries WHERE lastReadAt > 0 ORDER BY lastReadAt DESC LIMIT 1")
  fun observeMostRecentlyRead(): Flow<GalleryEntity?>

  @Query("SELECT storageKey FROM galleries WHERE isFavorite = 1")
  fun observeFavoriteKeys(): Flow<List<String>>

  @Query("SELECT storageKey FROM galleries WHERE isDownloaded = 1")
  fun observeDownloadedKeys(): Flow<List<String>>

  @Query("SELECT * FROM galleries WHERE storageKey IN (:keys)")
  suspend fun getByStorageKeys(keys: List<String>): List<GalleryEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(entity: GalleryEntity)

  @Query("UPDATE galleries SET isFavorite = :favorite, favoritedAt = :timestamp WHERE storageKey = :storageKey")
  suspend fun setFavorite(storageKey: String, favorite: Boolean, timestamp: Long)

  @Query(
    """
    UPDATE galleries
    SET isDownloaded = :downloaded,
        downloadedPages = :downloadedPages,
        downloadSizeBytes = :sizeBytes,
        downloadedAt = :timestamp
    WHERE storageKey = :storageKey
    """
  )
  suspend fun updateDownloadState(
    storageKey: String,
    downloaded: Boolean,
    downloadedPages: Int,
    sizeBytes: Long,
    timestamp: Long,
  )

  @Query("UPDATE galleries SET lastReadPage = :page, lastReadAt = :timestamp WHERE storageKey = :storageKey")
  suspend fun updateReadingProgress(storageKey: String, page: Int, timestamp: Long)

  @Query("UPDATE galleries SET lastReadPage = 0, lastReadAt = 0")
  suspend fun clearAllHistory()

  @Query("UPDATE galleries SET isDownloaded = 0, downloadedPages = 0, downloadSizeBytes = 0, downloadedAt = 0")
  suspend fun clearAllDownloadFlags()

  @Query("SELECT COALESCE(SUM(downloadSizeBytes), 0) FROM galleries WHERE isDownloaded = 1")
  fun observeTotalDownloadBytes(): Flow<Long>

  @Query("SELECT * FROM galleries ORDER BY lastReadAt DESC, favoritedAt DESC LIMIT 200")
  suspend fun getRecentGalleriesForTagIndex(): List<GalleryEntity>
}

@Dao
interface SearchHistoryDao {

  @Query(
    """
    SELECT * FROM search_history
    WHERE sourceKey = :sourceKey AND isSavedPreset = 0
    ORDER BY updatedAt DESC
    LIMIT 25
    """
  )
  fun observeRecentSearches(sourceKey: String): Flow<List<SearchHistoryEntity>>

  @Query(
    """
    SELECT * FROM search_history
    WHERE sourceKey = :sourceKey AND isSavedPreset = 1
    ORDER BY updatedAt DESC
    """
  )
  fun observeSavedPresets(sourceKey: String): Flow<List<SearchHistoryEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(entry: SearchHistoryEntity)

  @Query("DELETE FROM search_history WHERE entryKey = :entryKey")
  suspend fun deleteByEntryKey(entryKey: String)

  @Query("DELETE FROM search_history WHERE sourceKey = :sourceKey AND isSavedPreset = 0")
  suspend fun clearRecentSearches(sourceKey: String)
}
