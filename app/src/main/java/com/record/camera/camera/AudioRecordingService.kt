package com.record.camera.camera

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.LifecycleService
import com.record.camera.R
import com.record.camera.VelumApplication
import com.record.camera.util.Formatters

class AudioRecordingService : LifecycleService() {

    private val audioManager: AudioRecordingManager
        get() = (application as VelumApplication).audioRecordingManager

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
                ServiceCompat.startForeground(
                    this,
                    NOTIFICATION_ID,
                    buildNotification(durationMs = 0L, isPaused = false),
                    ServiceNotifications.microphoneForegroundServiceType()
                )
                isRunning = true
                lastPausedForTile = false
                QuickSettingsTiles.requestSync(this)

                audioManager.startInService(
                    onTickNotification = { durationMs, isPaused ->
                        if (isRunning) {
                            notificationManager.notify(
                                NOTIFICATION_ID,
                                buildNotification(durationMs, isPaused)
                            )
                            if (lastPausedForTile != isPaused) {
                                lastPausedForTile = isPaused
                                QuickSettingsTiles.requestSync(this)
                            }
                        }
                    },
                    onRecordingFinished = {
                        finishService()
                    }
                )
            }

            ACTION_TOGGLE_PAUSE -> {
                audioManager.togglePause()
            }

            ACTION_STOP -> {
                audioManager.stopRecording()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        lastPausedForTile = null
        audioManager.stopRecording()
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
        ServiceNotifications.ensureSilentChannel(
            notificationManager = notificationManager,
            channelId = CHANNEL_ID,
            name = "后台录音状态",
            description = "录音进行中保持后台录制不被系统中断",
            legacyChannelId = "velum_audio_recording_channel"
        )
    }

    private fun buildNotification(durationMs: Long, isPaused: Boolean): Notification {
        val openAppIntent = ServiceNotifications.openMainAppPendingIntent(this, 10)
        val pauseIntent = ServiceNotifications.serviceActionPendingIntent(
            this, AudioRecordingService::class.java, 11, ACTION_TOGGLE_PAUSE
        )
        val stopIntent = ServiceNotifications.serviceActionPendingIntent(
            this, AudioRecordingService::class.java, 12, ACTION_STOP
        )

        val timeText = Formatters.formatDuration(durationMs)
        val title = if (isPaused) "Velum 已暂停录音 · $timeText" else "Velum 正在录音 · $timeText"
        val pauseLabel = if (isPaused) "继续" else "暂停"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_velum)
            .setContentTitle(title)
            .setContentText("切出应用、锁屏或拍照均可继续录音")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openAppIntent)
            .addAction(0, pauseLabel, pauseIntent)
            .addAction(0, "停止录音", stopIntent)
            .build()
    }

    companion object {
        const val ACTION_START = "com.record.camera.action.START_AUDIO_RECORDING"
        const val ACTION_TOGGLE_PAUSE = "com.record.camera.action.TOGGLE_AUDIO_PAUSE"
        const val ACTION_STOP = "com.record.camera.action.STOP_AUDIO_RECORDING"

        private const val CHANNEL_ID = "velum_audio_recording_channel_min"
        private const val NOTIFICATION_ID = 1004

        @Volatile
        var isRunning: Boolean = false
            private set

        fun togglePause(context: Context) {
            if (!isRunning) return
            val intent = Intent(context, AudioRecordingService::class.java).setAction(ACTION_TOGGLE_PAUSE)
            runCatching { context.startService(intent) }
        }

        fun requestStop(context: Context) {
            ServiceNotifications.requestStopService(
                context = context,
                serviceClass = AudioRecordingService::class.java,
                stopAction = ACTION_STOP,
                isRunning = isRunning
            )
        }
    }
}
