package com.record.camera.camera

import android.content.Context

/**
 * Persists lightweight user preferences for the floating camera window.
 *
 * Defaults to the right edge in the lower-middle thumb zone so one-handed
 * operation on large screens is immediately comfortable.
 */
internal class FloatingCameraPrefs(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var dockSide: Int
        get() = prefs.getInt(KEY_DOCK_SIDE, SIDE_RIGHT).coerceIn(SIDE_LEFT, SIDE_RIGHT)
        set(value) = prefs.edit().putInt(KEY_DOCK_SIDE, value.coerceIn(SIDE_LEFT, SIDE_RIGHT)).apply()

    var dockYFraction: Float
        get() = prefs.getFloat(KEY_DOCK_Y_FRACTION, DEFAULT_Y_FRACTION).coerceIn(0.10f, 0.86f)
        set(value) = prefs.edit().putFloat(KEY_DOCK_Y_FRACTION, value.coerceIn(0.10f, 0.86f)).apply()

    var isLargePanel: Boolean
        get() = prefs.getBoolean(KEY_LARGE_PANEL, false)
        set(value) = prefs.edit().putBoolean(KEY_LARGE_PANEL, value).apply()

    var isStealthMode: Boolean
        get() = prefs.getBoolean(KEY_STEALTH_MODE, true)
        set(value) = prefs.edit().putBoolean(KEY_STEALTH_MODE, value).apply()

    var hasShownStealthHint: Boolean
        get() = prefs.getBoolean(KEY_STEALTH_HINT_SHOWN, false)
        set(value) = prefs.edit().putBoolean(KEY_STEALTH_HINT_SHOWN, value).apply()

    /**
     * Stealth expanded-panel opacity level:
     *  0 -> ultra-low (0.38f)
     *  1 -> translucent (0.66f, default)
     *  2 -> clear (0.94f)
     */
    var stealthAlphaLevel: Int
        get() = prefs.getInt(KEY_STEALTH_ALPHA_LEVEL, 1).coerceIn(0, 2)
        set(value) = prefs.edit().putInt(KEY_STEALTH_ALPHA_LEVEL, value.coerceIn(0, 2)).apply()

    fun currentStealthAlpha(): Float = when (stealthAlphaLevel) {
        0 -> 0.38f
        2 -> 0.94f
        else -> 0.66f
    }

    fun currentStealthAlphaLabel(): String = when (stealthAlphaLevel) {
        0 -> "极透"
        2 -> "不透"
        else -> "半透"
    }

    fun cycleStealthAlpha(): Int {
        val next = (stealthAlphaLevel + 1) % 3
        stealthAlphaLevel = next
        return next
    }

    companion object {
        const val SIDE_LEFT = 0
        const val SIDE_RIGHT = 1

        private const val PREFS_NAME = "velum_floating_prefs"
        private const val KEY_DOCK_SIDE = "dock_side_v2"
        private const val KEY_DOCK_Y_FRACTION = "dock_y_fraction_v2"
        private const val KEY_LARGE_PANEL = "large_panel"
        private const val KEY_STEALTH_MODE = "stealth_mode"
        private const val KEY_STEALTH_HINT_SHOWN = "stealth_hint_shown_v2"
        private const val KEY_STEALTH_ALPHA_LEVEL = "stealth_alpha_level"
        private const val DEFAULT_Y_FRACTION = 0.62f
    }
}
