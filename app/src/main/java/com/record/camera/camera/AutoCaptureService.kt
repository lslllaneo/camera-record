package com.record.camera.camera

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import com.record.camera.MainActivity
import com.record.camera.VelumApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Completely silent, vibration-free, flash-off background interval blind capture service.
 *
 * Captures [shotsPerRound] photos every [intervalSec] seconds into the private vault
 * even when the app is backgrounded or the screen is off, stopping automatically when
 * [maxShots] or the 30-minute safety duration cap is reached.
 */
class AutoCaptureService : LifecycleService() {

    private val app: VelumApplication get() = application as VelumApplication
    private val sessionManager: CameraSessionManager get() = app.cameraSessionManager
    private val repository get() = app.repository
    private val settings get() = app.appSettings

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var notificationManager: NotificationManager
    private var wakeLock: PowerManager.WakeLock? = null

    private var captureLoopJob: Job? = null
    private var startedForeground = false
    private var stopped = false

    @Volatile
    private var isPaused = false
    private var intervalSec = 5
    private var shotsPerRound = 2
    private var maxShots = 60
    private var capturedCount = 0
    private var nextShotInSec = 0

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(NotificationManager::class.java)
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_START -> startAutoCapture()
            ACTION_TOGGLE_PAUSE -> togglePause()
            ACTION_STOP -> stopAndRelease()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopAndRelease(fromDestroy = true)
        scope.cancel()
        super.onDestroy()
    }

    private fun startAutoCapture() {
        if (captureLoopJob?.isActive == true) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            stopSelf()
            return
        }
        if (sessionManager.isBoundToRecordingService || sessionManager.isBoundToOverlay) {
            Log.w(TAG, "AutoCapture blocked: camera owned by another service")
            stopSelf()
            return
        }

        val cfg = settings.state.value
        intervalSec = cfg.autoIntervalSec.coerceIn(2, 300)
        shotsPerRound = cfg.autoShotsPerRound.coerceIn(1, 10)
        maxShots = cfg.autoMaxShots.coerceAtLeast(0)
        capturedCount = 0
        nextShotInSec = 0
        isPaused = false
        stopped = false

        acquireWakeLock()
        startForegroundNow()
        publishProgress()

        sessionManager.bindForAutoCapture(this) { ready ->
            if (!ready || stopped) {
                Log.w(TAG, "AutoCapture bind failed ready=$ready")
                sessionManager.postStatusMessage("自动盲拍启动失败")
                stopAndRelease()
                return@bindForAutoCapture
            }
            launchCaptureLoop()
        }
    }

    private fun launchCaptureLoop() {
        captureLoopJob?.cancel()
        val groupId = "AUTO_${System.currentTimeMillis()}"
        val startUptimeMs = SystemClock.elapsedRealtime()

        captureLoopJob = scope.launch {
            try {
                // Brief warm-up so 3A settles cleanly after backgrounding before the 1st shot.
                delay(INITIAL_WARMUP_MS)

                while (isActive && !stopped) {
                    if (isPaused) {
                        delay(250L)
                        continue
                    }

                    // Capture a round of [shotsPerRound] photos silently.
                    nextShotInSec = 0
                    publishProgress()

                    var roundFailures = 0
                    for (shotIndex in 0 until shotsPerRound) {
                        if (!isActive || stopped || isPaused) break
                        if (maxShots > 0 && capturedCount >= maxShots) break

                        val suffix = String.format(Locale.US, "%03d", capturedCount + 1)
                        val file = repository.createPhotoFile(burstSuffix = suffix)
                        val ok = sessionManager.captureBurstFrame(file)
                        if (ok) {
                            capturedCount++
                            repository.registerCapturedPhoto(file = file, burstGroupId = groupId)
                            publishProgress()
                        } else {
                            roundFailures++
                            Log.w(TAG, "AutoCapture frame failed ($roundFailures)")
                        }

                        if (shotIndex + 1 < shotsPerRound && isActive && !stopped && !isPaused) {
                            delay(INTRA_ROUND_GAP_MS)
                        }
                    }

                    // Check automatic stop caps (shot count or 30-minute thermal/storage safeguard).
                    val reachedCountCap = maxShots > 0 && capturedCount >= maxShots
                    val reachedTimeCap = SystemClock.elapsedRealtime() - startUptimeMs >= MAX_SAFE_DURATION_MS
                    if (reachedCountCap || reachedTimeCap) {
                        Log.i(TAG, "AutoCapture completed: count=$capturedCount cap=$maxShots")
                        sessionManager.postStatusMessage("自动盲拍已完成，共 $capturedCount 张")
                        stopAndRelease()
                        return@launch
                    }

                    // Wait [intervalSec] seconds, ticking every second for live countdown & responsive pause/stop.
                    var remaining = intervalSec
                    while (remaining > 0 && isActive && !stopped) {
                        if (isPaused) {
                            delay(250L)
                            continue
                        }
                        nextShotInSec = remaining
                        publishProgress()
                        delay(1000L)
                        remaining--
                    }
                }
            } finally {
                if (!stopped) {
                    stopAndRelease()
                }
            }
        }
    }

    private fun togglePause() {
        if (stopped) return
        isPaused = !isPaused
        publishProgress()
        QuickSettingsTiles.requestSync(this)
    }

    private fun publishProgress() {
        sessionManager.updateAutoCaptureState(
            isCapturing = !stopped,
            isPaused = isPaused,
            capturedCount = capturedCount,
            maxShots = maxShots,
            nextShotInSec = nextShotInSec,
            intervalSec = intervalSec,
            shotsPerRound = shotsPerRound
        )
        updateNotification()
    }

    private fun stopAndRelease(fromDestroy: Boolean = false) {
        if (stopped) return
        stopped = true
        captureLoopJob?.cancel()
        captureLoopJob = null

        releaseWakeLock()
        sessionManager.unbindAutoCapture(triggerHandback = true)

        if (startedForeground) {
            startedForeground = false
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        isRunning = false
        QuickSettingsTiles.requestSync(this)
        if (!fromDestroy) {
            stopSelf()
        }
    }

    // ------------------------------------------------------------ WakeLock

    private fun acquireWakeLock() {
        releaseWakeLock()
        runCatching {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Velum:AutoCapture").apply {
                setReferenceCounted(false)
                acquire(MAX_SAFE_DURATION_MS + 5 * 60_000L)
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            wakeLock?.let { if (it.isHeld) it.release() }
        }
        wakeLock = null
    }

    // ------------------------------------------------------------ Notification

    private fun startForegroundNow() {
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        )
        startedForeground = true
        isRunning = true
        QuickSettingsTiles.requestSync(this)
    }

    private fun updateNotification() {
        if (!startedForeground) return
        runCatching { notificationManager.notify(NOTIFICATION_ID, buildNotification()) }
    }

    private fun buildNotification(): Notification {
        val countLabel = if (maxShots > 0) "$capturedCount / $maxShots 张" else "$capturedCount 张"
        val title = if (isPaused) {
            "Velum · 自动盲拍已暂停（$countLabel）"
        } else {
            "Velum · 自动盲拍中（$countLabel）"
        }
        val text = when {
            isPaused -> "已暂停 · 每 ${intervalSec} 秒拍 ${shotsPerRound} 张"
            nextShotInSec > 0 -> "每 ${intervalSec} 秒拍 ${shotsPerRound} 张 · 下一轮 ${nextShotInSec}s"
            else -> "正在静默拍摄中…"
        }

        val openIntent = PendingIntent.getActivity(
            this,
            20,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pauseLabel = if (isPaused) "继续" else "暂停"
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setContentIntent(openIntent)
            .addAction(0, pauseLabel, servicePendingIntent(21, ACTION_TOGGLE_PAUSE))
            .addAction(0, "停止", servicePendingIntent(22, ACTION_STOP))
            .build()
    }

    private fun servicePendingIntent(requestCode: Int, action: String): PendingIntent {
        return PendingIntent.getService(
            this,
            requestCode,
            Intent(this, AutoCaptureService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun ensureChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "自动盲拍",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "后台定时静默盲拍运行状态"
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }
        notificationManager.createNotificationChannel(channel)
    }

    companion object {
        private const val TAG = "VelumAutoCapture"

        const val ACTION_START = "com.record.camera.autocapture.START"
        const val ACTION_TOGGLE_PAUSE = "com.record.camera.autocapture.TOGGLE_PAUSE"
        const val ACTION_STOP = "com.record.camera.autocapture.STOP"

        private const val INITIAL_WARMUP_MS = 1200L
        private const val INTRA_ROUND_GAP_MS = 180L
        private const val MAX_SAFE_DURATION_MS = 30 * 60_000L

        private const val CHANNEL_ID = "velum_autocapture_channel"
        private const val NOTIFICATION_ID = 1003

        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(context: Context) {
            val intent = Intent(context, AutoCaptureService::class.java)
                .setAction(ACTION_START)
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun togglePause(context: Context) {
            if (!isRunning) return
            val intent = Intent(context, AutoCaptureService::class.java)
                .setAction(ACTION_TOGGLE_PAUSE)
            runCatching { context.startService(intent) }
        }

        fun requestStop(context: Context) {
            if (!isRunning) return
            val intent = Intent(context, AutoCaptureService::class.java)
                .setAction(ACTION_STOP)
            runCatching { context.startService(intent) }
                .onFailure {
                    runCatching { context.stopService(Intent(context, AutoCaptureService::class.java)) }
                }
        }
    }
}
