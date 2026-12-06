package com.record.camera.camera

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.LifecycleService
import com.record.camera.MainActivity
import com.record.camera.VelumApplication
import com.record.camera.util.Formatters

class CameraRecordingService : LifecycleService() {

    private val sessionManager: CameraSessionManager
        get() = (application as VelumApplication).cameraSessionManager

    private val notificationManager: NotificationManager by lazy {
        getSystemService(NotificationManager::class.java)
    }

    private var lastPausedForTile: Boolean? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_START -> {
                val hasAudio = intent.getBooleanExtra(EXTRA_HAS_AUDIO, false)
                val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    if (hasAudio) {
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                    } else {
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
                    }
                } else {
                    0
                }

                ServiceCompat.startForeground(
                    this,
                    NOTIFICATION_ID,
                    buildNotification(durationMs = 0L, isPaused = false),
                    serviceType
                )
                isRunning = true
                lastPausedForTile = false
                QuickSettingsTiles.requestSync(this)

                sessionManager.bindAndStartRecordingInService(
                    serviceLifecycleOwner = this,
                    hasAudioPermission = hasAudio,
                    onTickNotification = { durationMs, isPaused ->
                        notificationManager.notify(
                            NOTIFICATION_ID,
                            buildNotification(durationMs, isPaused)
                        )
                        if (lastPausedForTile != isPaused) {
                            lastPausedForTile = isPaused
                            QuickSettingsTiles.requestSync(this)
                        }
                    },
                    onRecordingFinished = {
                        finishService()
                    }
                )
            }

            ACTION_TOGGLE_PAUSE -> {
                sessionManager.togglePauseRecording()
            }

            ACTION_STOP -> {
                val awaitingFinalize = sessionManager.stopRecording()
                if (!awaitingFinalize) {
                    finishService()
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        lastPausedForTile = null
        sessionManager.stopRecording()
        QuickSettingsTiles.requestSync(this)
        super.onDestroy()
    }

    private fun finishService() {
        isRunning = false
        lastPausedForTile = null
        QuickSettingsTiles.requestSync(this)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun ensureChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "后台录像状态",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "录像进行中保持后台录制不被系统中断"
            setShowBadge(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun buildNotification(durationMs: Long, isPaused: Boolean): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pauseIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, CameraRecordingService::class.java).apply {
                action = ACTION_TOGGLE_PAUSE
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, CameraRecordingService::class.java).apply {
                action = ACTION_STOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val timeText = Formatters.formatDuration(durationMs)
        val title = if (isPaused) "Velum 已暂停录制 · $timeText" else "Velum 正在录制 · $timeText"
        val pauseLabel = if (isPaused) "继续" else "暂停"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle(title)
            .setContentText("切出应用或锁屏均可继续录制，点击返回取景画面")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openAppIntent)
            .addAction(0, pauseLabel, pauseIntent)
            .addAction(0, "停止录制", stopIntent)
            .build()
    }

    companion object {
        const val ACTION_START = "com.record.camera.action.START_RECORDING"
        const val ACTION_TOGGLE_PAUSE = "com.record.camera.action.TOGGLE_PAUSE"
        const val ACTION_STOP = "com.record.camera.action.STOP_RECORDING"
        const val EXTRA_HAS_AUDIO = "extra_has_audio"

        private const val CHANNEL_ID = "velum_recording_channel"
        private const val NOTIFICATION_ID = 1001

        @Volatile
        var isRunning: Boolean = false
            private set

        fun requestStop(context: Context) {
            if (!isRunning) return
            val intent = Intent(context, CameraRecordingService::class.java)
                .setAction(ACTION_STOP)
            runCatching { context.startService(intent) }
                .onFailure {
                    runCatching { context.stopService(Intent(context, CameraRecordingService::class.java)) }
                }
        }
    }
}
