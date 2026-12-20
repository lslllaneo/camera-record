package com.record.camera.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ExportBatchResult(
    val succeeded: Int,
    val failed: Int,
    val deletedOriginals: Int
)

class MediaRepository(
    private val context: Context,
    private val dao: MediaDao
) {
    private val vaultDir: File by lazy {
        File(context.filesDir, "velum_vault").apply {
            if (!exists()) mkdirs()
        }
    }

    private val fileNameFormatter = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US)

    fun observeAll(): Flow<List<MediaItemEntity>> = dao.observeAll()

    fun observeLatest(): Flow<MediaItemEntity?> = dao.observeLatest()

    fun observeUnexportedCount(): Flow<Int> = dao.observeUnexportedCount()

    fun createPhotoFile(burstSuffix: String? = null): File {
        val stamp = synchronized(fileNameFormatter) { fileNameFormatter.format(Date()) }
        val name = if (burstSuffix != null) "IMG_${stamp}_B$burstSuffix.jpg" else "IMG_$stamp.jpg"
        return File(vaultDir, name)
    }

    fun createVideoFile(): File {
        val stamp = synchronized(fileNameFormatter) { fileNameFormatter.format(Date()) }
        return File(vaultDir, "VID_$stamp.mp4")
    }

    fun createAudioFile(): File {
        val stamp = synchronized(fileNameFormatter) { fileNameFormatter.format(Date()) }
        return File(vaultDir, "AUD_$stamp.m4a")
    }

    suspend fun registerCapturedPhoto(
        file: File,
        burstGroupId: String? = null
    ): MediaItemEntity = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val entity = MediaItemEntity(
            filePath = file.absolutePath,
            fileName = file.name,
            mediaType = MediaType.PHOTO,
            createdAt = now,
            durationMs = 0L,
            fileSizeBytes = file.length(),
            burstGroupId = burstGroupId
        )
        val id = dao.insert(entity)
        entity.copy(id = id)
    }

    suspend fun registerCapturedVideo(file: File, durationMs: Long): MediaItemEntity =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val entity = MediaItemEntity(
                filePath = file.absolutePath,
                fileName = file.name,
                mediaType = MediaType.VIDEO,
                createdAt = now,
                durationMs = durationMs,
                fileSizeBytes = file.length()
            )
            val id = dao.insert(entity)
            entity.copy(id = id)
        }

    suspend fun registerCapturedAudio(file: File, durationMs: Long): MediaItemEntity =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val entity = MediaItemEntity(
                filePath = file.absolutePath,
                fileName = file.name,
                mediaType = MediaType.AUDIO,
                createdAt = now,
                durationMs = durationMs,
                fileSizeBytes = file.length()
            )
            val id = dao.insert(entity)
            entity.copy(id = id)
        }

    suspend fun toggleFavorite(item: MediaItemEntity) = withContext(Dispatchers.IO) {
        dao.updateFavorite(item.id, !item.isFavorite)
    }

    suspend fun setFavorites(ids: List<Long>, isFavorite: Boolean) = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext
        dao.updateFavorites(ids, isFavorite)
    }

    suspend fun exportItems(
        items: List<MediaItemEntity>,
        deleteAfterExport: Boolean = false,
        onProgress: (completed: Int, total: Int) -> Unit = { _, _ -> }
    ): ExportBatchResult = withContext(Dispatchers.IO) {
        var succeeded = 0
        var failed = 0
        val toDeleteIds = mutableListOf<Long>()
        val total = items.size

        items.forEachIndexed { index, item ->
            val result = MediaExporter.exportToSystemGallery(context, item)
            result.onSuccess { uri ->
                succeeded++
                if (deleteAfterExport) {
                    File(item.filePath).delete()
                    toDeleteIds.add(item.id)
                } else {
                    dao.markExported(item.id, uri.toString())
                }
            }.onFailure {
                failed++
            }
            onProgress(index + 1, total)
        }

        if (toDeleteIds.isNotEmpty()) {
            dao.deleteByIds(toDeleteIds)
        }

        ExportBatchResult(
            succeeded = succeeded,
            failed = failed,
            deletedOriginals = toDeleteIds.size
        )
    }

    suspend fun deleteItems(items: List<MediaItemEntity>): Int = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext 0
        items.forEach { item ->
            runCatching { File(item.filePath).delete() }
        }
        dao.deleteByIds(items.map { it.id })
        items.size
    }

    suspend fun clearExportedItems(): Int = withContext(Dispatchers.IO) {
        val exported = dao.getExportedOnce()
        deleteItems(exported)
    }

    /**
     * Removes DB rows whose backing private files no longer exist.
     */
    suspend fun reconcileVault() = withContext(Dispatchers.IO) {
        val all = dao.getAllOnce()
        val missingIds = all.filter { !File(it.filePath).exists() }.map { it.id }
        if (missingIds.isNotEmpty()) {
            dao.deleteByIds(missingIds)
        }
    }
}
