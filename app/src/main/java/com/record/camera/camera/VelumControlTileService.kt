package com.record.camera.camera

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.record.camera.R
import com.record.camera.ShortcutDispatchActivity
import com.record.camera.VelumApplication
import com.record.camera.util.showShortToast

/**
 * Unified Quick Settings Tile ("Velum") in the pull-down Control Center.
 *
 * - Tap: toggles the floating camera window directly (default action).
 * - Long-press: launches [com.record.camera.TileMenuActivity] via Android's
 *   `ACTION_QS_TILE_PREFERENCES` intent filter for full control options.
 */
class VelumControlTileService : TileService() {

    private val app: VelumApplication get() = application as VelumApplication
    private val sessionManager: CameraSessionManager get() = app.cameraSessionManager
    private val audioManager: AudioRecordingManager get() = app.audioRecordingManager

    override fun onStartListening() {
        super.onStartListening()
        syncTile()
    }

    override fun onClick() {
        super.onClick()
        val status = CameraServiceCoordinator.queryStatus(sessionManager, audioManager)
        when {
            status.floating -> {
                FloatingCameraService.requestStop(this)
                syncTile()
            }

            status.recording -> {
                showShortToast("后台录像进行中，长按磁贴可打开菜单")
                syncTile()
            }

            isLocked -> {
                unlockAndRun {
                    val current = CameraServiceCoordinator.queryStatus(sessionManager, audioManager)
                    if (!current.floating && !current.recording) {
                        launchFloatingCamera()
                    }
                }
            }

            else -> {
                launchFloatingCamera()
            }
        }
    }

    private fun syncTile() {
        val tile = qsTile ?: return
        val state = sessionManager.state.value
        val audioState = audioManager.state.value
        val status = CameraServiceCoordinator.queryStatus(sessionManager, audioManager)

        tile.label = getString(R.string.tile_velum)
        tile.icon = Icon.createWithResource(this, R.drawable.ic_tile_velum)

        when {
            status.recording -> {
                tile.state = Tile.STATE_ACTIVE
                tile.subtitle = if (state.isPaused) "录像暂停" else "录像中"
            }

            status.audioRecording && status.autoCapturing -> {
                tile.state = Tile.STATE_ACTIVE
                tile.subtitle = "录音+盲拍"
            }

            status.audioRecording && status.floating -> {
                tile.state = Tile.STATE_ACTIVE
                tile.subtitle = "录音+悬浮窗"
            }

            status.audioRecording -> {
                tile.state = Tile.STATE_ACTIVE
                tile.subtitle = if (audioState.isPaused) "录音暂停" else "录音中"
            }

            status.autoCapturing -> {
                tile.state = Tile.STATE_ACTIVE
                tile.subtitle = when {
                    state.isAutoCapturePaused -> "盲拍暂停"
                    state.autoCapturedCount > 0 -> "盲拍 ${state.autoCapturedCount}张"
                    else -> "盲拍中"
                }
            }

            status.floating -> {
                tile.state = Tile.STATE_ACTIVE
                tile.subtitle = "悬浮窗"
            }

            else -> {
                tile.state = Tile.STATE_INACTIVE
                tile.subtitle = "待命"
            }
        }
        tile.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun launchFloatingCamera() {
        val intent = Intent(this, ShortcutDispatchActivity::class.java).apply {
            action = ShortcutDispatchActivity.ACTION_TOGGLE_FLOATING_CAMERA
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pendingIntent = PendingIntent.getActivity(
                this,
                REQ_TILE_FLOATING,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            runCatching { startActivityAndCollapse(pendingIntent) }
        } else {
            @Suppress("DEPRECATION")
            runCatching { startActivityAndCollapse(intent) }
        }
    }

    companion object {
        private const val REQ_TILE_FLOATING = 4100
    }
}
