package com.record.camera.util

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.record.camera.data.MediaItemEntity
import com.record.camera.data.MediaType
import java.io.File

object MediaShareHelper {
    fun shareItem(context: Context, item: MediaItemEntity) {
        val file = File(item.filePath)
        if (!file.exists()) return

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val mime = if (item.mediaType == MediaType.VIDEO) "video/mp4" else "image/jpeg"
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "分享作品"))
    }

    fun openExternally(context: Context, item: MediaItemEntity): Boolean {
        val file = File(item.filePath)
        if (!file.exists()) return false

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val mime = if (item.mediaType == MediaType.VIDEO) "video/mp4" else "image/jpeg"
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
