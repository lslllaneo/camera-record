package com.record.camera.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface MediaDao {

    @Query("SELECT * FROM media_items ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_items ORDER BY createdAt DESC LIMIT 1")
    fun observeLatest(): Flow<MediaItemEntity?>

    @Query("SELECT COUNT(*) FROM media_items WHERE isExported = 0")
    fun observeUnexportedCount(): Flow<Int>

    @Query("SELECT * FROM media_items ORDER BY createdAt DESC")
    suspend fun getAllOnce(): List<MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE isExported = 1")
    suspend fun getExportedOnce(): List<MediaItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: MediaItemEntity): Long

    @Query("UPDATE media_items SET isFavorite = :isFavorite WHERE id = :id")
    suspend fun updateFavorite(id: Long, isFavorite: Boolean)

    @Query("UPDATE media_items SET isFavorite = :isFavorite WHERE id IN (:ids)")
    suspend fun updateFavorites(ids: List<Long>, isFavorite: Boolean)

    @Query("UPDATE media_items SET isExported = 1, exportedUri = :exportedUri WHERE id = :id")
    suspend fun markExported(id: Long, exportedUri: String)

    @Query("DELETE FROM media_items WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)
}
