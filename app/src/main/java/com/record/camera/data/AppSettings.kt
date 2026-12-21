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

enum class PhotoQualityOption(
    val label: String,
    val jpegQuality: Int,
    val maximizeQuality: Boolean,
    val description: String
) {
    STANDARD(
        label = "标准",
        jpegQuality = 85,
        maximizeQuality = false,
        description = "JPEG 质量 85 · 体积更小，适合连拍与盲拍"
    ),
    HIGH(
        label = "高清",
        jpegQuality = 95,
        maximizeQuality = false,
        description = "JPEG 质量 95 · 兼顾画质与快门响应（默认）"
    ),
    MAX(
        label = "极致",
        jpegQuality = 100,
        maximizeQuality = true,
        description = "JPEG 质量 100 · 画质优先，快门略慢"
    );

    companion object {
        fun fromStored(name: String?): PhotoQualityOption =
            entries.firstOrNull { it.name == name } ?: HIGH
    }
}

enum class VideoQualityOption(
    val label: String,
    val shortLabel: String
) {
    HD(label = "720p", shortLabel = "720P"),
    FHD(label = "1080p", shortLabel = "1080P"),
    UHD(label = "4K", shortLabel = "4K");

    fun next(): VideoQualityOption {
        val list = entries
        return list[(ordinal + 1) % list.size]
    }

    companion object {
        fun fromStored(name: String?): VideoQualityOption =
            entries.firstOrNull { it.name == name } ?: FHD
    }
}

enum class VideoBitrateOption(
    val label: String,
    val shortLabel: String,
    val bitrateBps: Int,
    val approxMbPerMin: Int?
) {
    AUTO(label = "自动", shortLabel = "自动", bitrateBps = 0, approxMbPerMin = null),
    MBPS_4(label = "4M", shortLabel = "4M", bitrateBps = 4_000_000, approxMbPerMin = 30),
    MBPS_8(label = "8M", shortLabel = "8M", bitrateBps = 8_000_000, approxMbPerMin = 60),
    MBPS_12(label = "12M", shortLabel = "12M", bitrateBps = 12_000_000, approxMbPerMin = 90),
    MBPS_20(label = "20M", shortLabel = "20M", bitrateBps = 20_000_000, approxMbPerMin = 150),
    MBPS_35(label = "35M", shortLabel = "35M", bitrateBps = 35_000_000, approxMbPerMin = 263);

    fun next(): VideoBitrateOption {
        val list = entries
        return list[(ordinal + 1) % list.size]
    }

    companion object {
        fun fromStored(name: String?): VideoBitrateOption =
            entries.firstOrNull { it.name == name } ?: AUTO
    }
}

enum class AudioQualityOption(
    val label: String,
    val shortLabel: String,
    val bitrateBps: Int,
    val sampleRateHz: Int,
    val description: String
) {
    STANDARD(
        label = "标准",
        shortLabel = "64k",
        bitrateBps = 64_000,
        sampleRateHz = 32_000,
        description = "AAC 64 kbps · 约 0.5 MB/分钟，适合长时间录音"
    ),
    HIGH(
        label = "高清",
        shortLabel = "128k",
        bitrateBps = 128_000,
        sampleRateHz = 44_100,
        description = "AAC 128 kbps · 约 1.0 MB/分钟，人声清晰均衡（默认）"
    ),
    STUDIO(
        label = "高保真",
        shortLabel = "256k",
        bitrateBps = 256_000,
        sampleRateHz = 48_000,
        description = "AAC 256 kbps · 约 1.9 MB/分钟，48 kHz 保留更多细节"
    );

    fun next(): AudioQualityOption {
        val list = entries
        return list[(ordinal + 1) % list.size]
    }

    companion object {
        fun fromStored(name: String?): AudioQualityOption =
            entries.firstOrNull { it.name == name } ?: HIGH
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
    /** Allow volume-down key shortcuts (blind capture / double-press exit) while floating window is running. */
    val floatingVolumeKeyShortcut: Boolean = false,

    // Photo, video & audio capture quality / bitrate settings
    val photoQuality: PhotoQualityOption = PhotoQualityOption.HIGH,
    val videoQuality: VideoQualityOption = VideoQualityOption.FHD,
    val videoBitrate: VideoBitrateOption = VideoBitrateOption.AUTO,
    val audioQuality: AudioQualityOption = AudioQualityOption.HIGH,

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
        floatingVolumeKeyShortcut = prefs.getBoolean(KEY_FLOATING_VOLUME_KEY_SHORTCUT, false),
        photoQuality = PhotoQualityOption.fromStored(prefs.getString(KEY_PHOTO_QUALITY, PhotoQualityOption.HIGH.name)),
        videoQuality = VideoQualityOption.fromStored(prefs.getString(KEY_VIDEO_QUALITY, VideoQualityOption.FHD.name)),
        videoBitrate = VideoBitrateOption.fromStored(prefs.getString(KEY_VIDEO_BITRATE, VideoBitrateOption.AUTO.name)),
        audioQuality = AudioQualityOption.fromStored(prefs.getString(KEY_AUDIO_QUALITY, AudioQualityOption.HIGH.name)),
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

    fun setFloatingVolumeKeyShortcut(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_FLOATING_VOLUME_KEY_SHORTCUT, enabled).apply()
        _state.value = _state.value.copy(floatingVolumeKeyShortcut = enabled)
    }

    fun setPhotoQuality(quality: PhotoQualityOption) {
        prefs.edit().putString(KEY_PHOTO_QUALITY, quality.name).apply()
        _state.value = _state.value.copy(photoQuality = quality)
    }

    fun setVideoQuality(quality: VideoQualityOption) {
        prefs.edit().putString(KEY_VIDEO_QUALITY, quality.name).apply()
        _state.value = _state.value.copy(videoQuality = quality)
    }

    fun setVideoBitrate(bitrate: VideoBitrateOption) {
        prefs.edit().putString(KEY_VIDEO_BITRATE, bitrate.name).apply()
        _state.value = _state.value.copy(videoBitrate = bitrate)
    }

    fun setAudioQuality(quality: AudioQualityOption) {
        prefs.edit().putString(KEY_AUDIO_QUALITY, quality.name).apply()
        _state.value = _state.value.copy(audioQuality = quality)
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
        private const val KEY_FLOATING_VOLUME_KEY_SHORTCUT = "floating_volume_key_shortcut"
        private const val KEY_PHOTO_QUALITY = "photo_quality"
        private const val KEY_VIDEO_QUALITY = "video_quality"
        private const val KEY_VIDEO_BITRATE = "video_bitrate"
        private const val KEY_AUDIO_QUALITY = "audio_quality"
        private const val KEY_AUTO_INTERVAL_SEC = "auto_interval_sec"
        private const val KEY_AUTO_SHOTS_PER_ROUND = "auto_shots_per_round"
        private const val KEY_AUTO_MAX_SHOTS = "auto_max_shots"
        private const val KEY_AUTO_STOP_ON_RESUME = "auto_stop_on_resume"
    }
}
