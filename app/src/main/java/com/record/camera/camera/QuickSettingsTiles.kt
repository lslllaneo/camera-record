package com.record.camera.camera

import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat
import com.record.camera.R

object QuickSettingsTiles {

    fun requestSync(context: Context) {
        val appContext = context.applicationContext
        runCatching {
            TileService.requestListeningState(
                appContext,
                ComponentName(appContext, VelumControlTileService::class.java)
            )
        }
    }

    /**
     * Requests Android 13+ system dialog to add the Velum Quick Settings tile directly.
     * Returns `true` if the system dialog was triggered, `false` on Android 10–12.
     */
    fun requestAddTile(
        context: Context,
        onResult: (String) -> Unit
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return false
        }
        val statusBarManager = context.getSystemService(StatusBarManager::class.java) ?: return false
        statusBarManager.requestAddTileService(
            ComponentName(context, VelumControlTileService::class.java),
            context.getString(R.string.tile_velum),
            Icon.createWithResource(context, R.drawable.ic_tile_velum),
            ContextCompat.getMainExecutor(context)
        ) { result ->
            when (result) {
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> onResult("已添加到下拉磁贴")
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> onResult("磁贴已在下拉栏中")
            }
        }
        return true
    }
}
