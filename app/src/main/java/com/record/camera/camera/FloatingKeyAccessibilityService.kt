package com.record.camera.camera

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.text.TextUtils
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/**
 * Optional accessibility service used to intercept hardware volume-down key events
 * while the floating camera window is running.
 *
 * A normal [android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY] window
 * cannot receive hardware key events unless it is focusable, and making the overlay
 * focusable steals input focus from the app underneath (typing, games, etc.). Filtering
 * key events here lets the volume shortcut work globally without changing the overlay
 * window's non-focusable, touch-through behavior.
 */
class FloatingKeyAccessibilityService : AccessibilityService() {

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val keyCode = event.keyCode
        if (keyCode != KeyEvent.KEYCODE_VOLUME_DOWN && keyCode != KeyEvent.KEYCODE_VOLUME_UP) {
            return false
        }
        return FloatingCameraService.handleVolumeKeyEvent(event)
    }

    companion object {
        private const val ENABLED_SERVICES_SEPARATOR = ':'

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
