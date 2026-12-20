package com.record.camera.camera

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import com.record.camera.MainActivity

/**
 * Shared foreground-service boilerplate for [CameraRecordingService], [AutoCaptureService],
 * and [FloatingCameraService].
 */
internal object ServiceNotifications {

    fun ensureSilentChannel(
        notificationManager: NotificationManager,
        channelId: String,
        name: String,
        description: String,
        legacyChannelId: String? = null
    ) {
        if (legacyChannelId != null) {
            runCatching { notificationManager.deleteNotificationChannel(legacyChannelId) }
        }
        val channel = NotificationChannel(
            channelId,
            name,
            NotificationManager.IMPORTANCE_MIN
        ).apply {
            this.description = description
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
            lockscreenVisibility = android.app.Notification.VISIBILITY_SECRET
        }
        notificationManager.createNotificationChannel(channel)
    }

    fun openMainAppPendingIntent(context: Context, requestCode: Int): PendingIntent {
        return PendingIntent.getActivity(
            context,
            requestCode,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun serviceActionPendingIntent(
        context: Context,
        serviceClass: Class<out Service>,
        requestCode: Int,
        action: String
    ): PendingIntent {
        return PendingIntent.getService(
            context,
            requestCode,
            Intent(context, serviceClass).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun cameraForegroundServiceType(includeMic: Boolean): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return 0
        return if (includeMic) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        }
    }

    fun microphoneForegroundServiceType(): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return 0
        return ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
    }

    fun requestStopService(
        context: Context,
        serviceClass: Class<out Service>,
        stopAction: String,
        isRunning: Boolean
    ) {
        if (!isRunning) return
        val intent = Intent(context, serviceClass).setAction(stopAction)
        runCatching { context.startService(intent) }
            .onFailure { runCatching { context.stopService(Intent(context, serviceClass)) } }
    }
}
