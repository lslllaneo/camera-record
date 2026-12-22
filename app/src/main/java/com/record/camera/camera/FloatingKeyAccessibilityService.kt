package com.record.camera.camera

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.provider.Settings
import android.text.TextUtils
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/**
 * Optional accessibility service used to intercept hardware volume key events
 * while the floating camera window is running.
 *
 * A normal [android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY] window
 * cannot receive hardware key events unless it is focusable, and making the overlay
 * focusable steals input focus from the app underneath (typing, games, etc.). Filtering
 * key events here lets the volume shortcut work globally without changing the overlay
 * window's non-focusable, touch-through behavior.
 */
class FloatingKeyAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        syncConnection()
    }

    override fun onUnbind(intent: Intent): Boolean {
        disconnected()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        disconnected()
        super.onDestroy()
    }

    private fun disconnected() {
        if (instance !== this) return
        instance = null
        syncConnection()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val keyCode = event.keyCode
        if (keyCode != KeyEvent.KEYCODE_VOLUME_DOWN && keyCode != KeyEvent.KEYCODE_VOLUME_UP) {
            return false
        }
        return sendToOverlay(Message.obtain(null, FloatingKeyBridgeService.KEY, event))
    }

    private fun setKeyFiltering(enabled: Boolean) {
        val info = serviceInfo ?: return
        val flag = FLAG_REQUEST_FILTER_KEY_EVENTS
        val filtering = info.flags and flag != 0
        if (filtering == enabled) return
        info.flags = if (enabled) info.flags or flag else info.flags and flag.inv()
        serviceInfo = info
    }

    companion object {
        private const val ENABLED_SERVICES_SEPARATOR = ':'
        private var instance: FloatingKeyAccessibilityService? = null
        private var overlay: Messenger? = null

        fun attachOverlay(client: Messenger?) {
            overlay = client
            syncConnection()
        }

        private fun syncConnection() {
            instance?.setKeyFiltering(overlay != null)
            if (overlay != null) {
                val connected = if (instance != null) 1 else 0
                sendToOverlay(Message.obtain(null, FloatingKeyBridgeService.STATUS, connected, 0))
            }
        }

        private fun sendToOverlay(message: Message): Boolean {
            val client = overlay ?: return false
            return try {
                client.send(message)
                true
            } catch (_: RemoteException) {
                overlay = null
                instance?.setKeyFiltering(false)
                false
            }
        }

        fun isEnabled(context: Context): Boolean {
            val expected = ComponentName(context, FloatingKeyAccessibilityService::class.java)
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val splitter = TextUtils.SimpleStringSplitter(ENABLED_SERVICES_SEPARATOR)
            splitter.setString(enabledServices)
            while (splitter.hasNext()) {
                val component = ComponentName.unflattenFromString(splitter.next())
                if (component == expected) return true
            }
            return false
        }

        fun openSettings(context: Context) {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            runCatching { context.startActivity(intent) }
        }
    }
}
