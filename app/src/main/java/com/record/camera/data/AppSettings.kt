package com.record.camera.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode(val label: String) {
    SYSTEM("跟随系统"),
    LIGHT("浅色"),
    DARK("深色");

    fun isDarkTheme(systemDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemDark
        DARK -> true
        LIGHT -> false
    }

    companion object {
        fun fromStored(name: String?): ThemeMode =
            entries.firstOrNull { it.name == name } ?: SYSTEM
    }
}

data class AppSettingsState(
    /** Appearance preference for Gallery, Sheets, and Quick Tile panel. */
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    /** Disabled by default so camera never flashes unexpectedly; toggleable in Settings. */
    val flashAllowed: Boolean = false,
    /** Disabled by default so app stays completely silent & vibration-free; toggleable in Settings. */
    val hapticsEnabled: Boolean = false,
    /** Allow hardware volume keys to trigger shutter / recording while on Camera screen. */
    val volumeKeyShutter: Boolean = true,

    // Auto-capture (background interval blind capture) defaults
    val autoIntervalSec: Int = 5,
    val autoShotsPerRound: Int = 2,
    /** 0 means unlimited shots (still capped at 30 minutes for thermal/storage safety). */
    val autoMaxShots: Int = 60,
    val autoStopOnAppResume: Boolean = false
)

class AppSettings(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppSettingsState> = _state.asStateFlow()

    private fun load(): AppSettingsState = AppSettingsState(
        themeMode = ThemeMode.fromStored(prefs.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.name)),
        flashAllowed = prefs.getBoolean(KEY_FLASH_ALLOWED, false),
        hapticsEnabled = prefs.getBoolean(KEY_HAPTICS_ENABLED, false),
        volumeKeyShutter = prefs.getBoolean(KEY_VOLUME_KEY_SHUTTER, true),
        autoIntervalSec = prefs.getInt(KEY_AUTO_INTERVAL_SEC, 5).coerceIn(2, 300),
        autoShotsPerRound = prefs.getInt(KEY_AUTO_SHOTS_PER_ROUND, 2).coerceIn(1, 10),
        autoMaxShots = prefs.getInt(KEY_AUTO_MAX_SHOTS, 60).coerceAtLeast(0),
        autoStopOnAppResume = prefs.getBoolean(KEY_AUTO_STOP_ON_RESUME, false)
    )

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
        _state.value = _state.value.copy(themeMode = mode)
    }

    fun setFlashAllowed(allowed: Boolean) {
        prefs.edit().putBoolean(KEY_FLASH_ALLOWED, allowed).apply()
        _state.value = _state.value.copy(flashAllowed = allowed)
    }

    fun setHapticsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_HAPTICS_ENABLED, enabled).apply()
        _state.value = _state.value.copy(hapticsEnabled = enabled)
    }

    fun setVolumeKeyShutter(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_VOLUME_KEY_SHUTTER, enabled).apply()
        _state.value = _state.value.copy(volumeKeyShutter = enabled)
    }

    fun updateAutoCaptureConfig(
        intervalSec: Int = _state.value.autoIntervalSec,
        shotsPerRound: Int = _state.value.autoShotsPerRound,
        maxShots: Int = _state.value.autoMaxShots,
        stopOnAppResume: Boolean = _state.value.autoStopOnAppResume
    ) {
        val safeInterval = intervalSec.coerceIn(2, 300)
        val safeShots = shotsPerRound.coerceIn(1, 10)
        val safeMax = maxShots.coerceAtLeast(0)
        prefs.edit()
            .putInt(KEY_AUTO_INTERVAL_SEC, safeInterval)
            .putInt(KEY_AUTO_SHOTS_PER_ROUND, safeShots)
            .putInt(KEY_AUTO_MAX_SHOTS, safeMax)
            .putBoolean(KEY_AUTO_STOP_ON_RESUME, stopOnAppResume)
            .apply()
        _state.value = _state.value.copy(
            autoIntervalSec = safeInterval,
            autoShotsPerRound = safeShots,
            autoMaxShots = safeMax,
            autoStopOnAppResume = stopOnAppResume
        )
    }

    companion object {
        private const val PREFS_NAME = "velum_app_settings"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_FLASH_ALLOWED = "flash_allowed"
        private const val KEY_HAPTICS_ENABLED = "haptics_enabled"
        private const val KEY_VOLUME_KEY_SHUTTER = "volume_key_shutter"
        private const val KEY_AUTO_INTERVAL_SEC = "auto_interval_sec"
        private const val KEY_AUTO_SHOTS_PER_ROUND = "auto_shots_per_round"
        private const val KEY_AUTO_MAX_SHOTS = "auto_max_shots"
        private const val KEY_AUTO_STOP_ON_RESUME = "auto_stop_on_resume"
    }
}
