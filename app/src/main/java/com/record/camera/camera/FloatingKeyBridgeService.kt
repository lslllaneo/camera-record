package com.record.camera.camera

import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Messenger

/** Runs beside the accessibility service, bound only for the lifetime of the overlay. */
class FloatingKeyBridgeService : Service() {
    private val handler = Handler(Looper.getMainLooper()) { message ->
        FloatingKeyAccessibilityService.attachOverlay(message.replyTo)
        true
    }

    override fun onBind(intent: Intent): IBinder = Messenger(handler).binder

    override fun onUnbind(intent: Intent): Boolean {
        handler.removeCallbacksAndMessages(null)
        FloatingKeyAccessibilityService.attachOverlay(null)
        return false
    }

    companion object {
        const val STATUS = 1
        const val KEY = 2
    }
}
