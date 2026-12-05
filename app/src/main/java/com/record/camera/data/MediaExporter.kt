package com.record.camera.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object MediaExporter {

    private const val EXPORT_FOLDER = "Velum"

    /**
     * Exports a private vault photo or video to the system gallery via MediaStore.
     * Uses IS_PENDING to guarantee atomic visibility and requires no storage permissions on Android 10+.
     */
    suspend fun exportToSystemGallery(
        context: Context,
        item: MediaItemEntity
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val sourceFile = File(item.filePath)
            require(sourceFile.exists() && sourceFile.length() > 0L) {
                "源文件不存在或已损坏: ${item.fileName}"
            }

            val isVideo = item.mediaType == MediaType.VIDEO
            val collectionUri = if (isVideo) {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            }

            val mimeType = if (isVideo) "video/mp4" else "image/jpeg"
            val relativePath = "${Environment.DIRECTORY_DCIM}/$EXPORT_FOLDER"

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, item.fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.DATE_TAKEN, item.createdAt)
                put(MediaStore.MediaColumns.DATE_ADDED, item.createdAt / 1000L)
                if (isVideo && item.durationMs > 0L) {
                    put(MediaStore.Video.VideoColumns.DURATION, item.durationMs)
                }
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }

            val resolver = context.contentResolver
            val targetUri = resolver.insert(collectionUri, values)
                ?: error("无法创建系统相册条目")

            try {
                resolver.openOutputStream(targetUri)?.use { output ->
                    sourceFile.inputStream().use { input ->
                        input.copyTo(output, bufferSize = 64 * 1024)
                    }
                } ?: error("无法打开系统相册写入流")

                val publishValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(targetUri, publishValues, null, null)
                targetUri
            } catch (t: Throwable) {
                resolver.delete(targetUri, null, null)
                throw t
            }
        }
    }
}
