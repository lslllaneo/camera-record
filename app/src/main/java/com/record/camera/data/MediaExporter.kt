package com.record.camera.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object MediaExporter {

    private const val EXPORT_FOLDER = "Velum"

    fun audioExportRelativePath(): String {
        val baseDir = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Environment.DIRECTORY_RECORDINGS
        } else {
            Environment.DIRECTORY_MUSIC
        }
        return "$baseDir/$EXPORT_FOLDER"
    }

    fun exportDestinationLabel(items: List<MediaItemEntity>): String {
        val hasAudio = items.any { it.mediaType == MediaType.AUDIO }
        val hasVisual = items.any { it.mediaType != MediaType.AUDIO }
        return when {
            hasAudio && hasVisual -> "系统相册（DCIM/$EXPORT_FOLDER）与录音目录（${audioExportRelativePath()}）"
            hasAudio -> "系统录音目录（${audioExportRelativePath()}）"
            else -> "系统相册（DCIM/$EXPORT_FOLDER）"
        }
    }

    /**
     * Exports a private vault photo, video, or audio recording to system MediaStore.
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

            val collectionUri: Uri
            val mimeType: String
            val relativePath: String
            when (item.mediaType) {
                MediaType.VIDEO -> {
                    collectionUri = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    mimeType = "video/mp4"
                    relativePath = "${Environment.DIRECTORY_DCIM}/$EXPORT_FOLDER"
                }

                MediaType.PHOTO -> {
                    collectionUri = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    mimeType = "image/jpeg"
                    relativePath = "${Environment.DIRECTORY_DCIM}/$EXPORT_FOLDER"
                }

                MediaType.AUDIO -> {
                    collectionUri = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    mimeType = "audio/mp4"
                    relativePath = audioExportRelativePath()
                }
            }

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, item.fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.DATE_ADDED, item.createdAt / 1000L)
                when (item.mediaType) {
                    MediaType.PHOTO -> {
                        put(MediaStore.MediaColumns.DATE_TAKEN, item.createdAt)
                    }

                    MediaType.VIDEO -> {
                        put(MediaStore.MediaColumns.DATE_TAKEN, item.createdAt)
                        if (item.durationMs > 0L) {
                            put(MediaStore.Video.VideoColumns.DURATION, item.durationMs)
                        }
                    }

                    MediaType.AUDIO -> {
                        if (item.durationMs > 0L) {
                            put(MediaStore.Audio.AudioColumns.DURATION, item.durationMs)
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            put(MediaStore.Audio.AudioColumns.IS_RECORDING, 1)
                        }
                    }
                }
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }

            val resolver = context.contentResolver
            val targetUri = resolver.insert(collectionUri, values)
                ?: error("无法创建系统媒体条目")

            try {
                resolver.openOutputStream(targetUri)?.use { output ->
                    sourceFile.inputStream().use { input ->
                        input.copyTo(output, bufferSize = 64 * 1024)
                    }
                } ?: error("无法打开系统媒体写入流")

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
