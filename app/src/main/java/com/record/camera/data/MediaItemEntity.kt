package com.record.camera.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "media_items")
data class MediaItemEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val filePath: String,
    val fileName: String,
    val mediaType: MediaType,
    val createdAt: Long,
    val durationMs: Long = 0L,
    val fileSizeBytes: Long = 0L,
    val isExported: Boolean = false,
    val isFavorite: Boolean = false,
    val exportedUri: String? = null,
    val burstGroupId: String? = null
)
