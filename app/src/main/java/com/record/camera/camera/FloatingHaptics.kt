package com.record.camera.camera

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.record.camera.VelumApplication

/**
 * Distinct tactile cues for the floating window.
 * Strictly gated by [com.record.camera.data.AppSettingsState.hapticsEnabled] (default OFF).
 */
internal class FloatingHaptics(context: Context) {

    private val appSettings = (context.applicationContext as? VelumApplication)?.appSettings

    private val vibrator: Vibrator? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java)
        }
    }.getOrNull()

    private val isEnabled: Boolean
        get() = appSettings?.state?.value?.hapticsEnabled == true

    fun arrival() = oneShot(18L, 90)

    fun uiTap() = oneShot(12L, 80)

    fun photoSaved() = oneShot(24L, 180)

    fun burstTick() = oneShot(10L, 110)

    fun recordingStarted() = oneShot(42L, 210)

    fun recordingPaused() = oneShot(18L, 140)

    fun recordingStopped() = waveform(
        timings = longArrayOf(0L, 32L, 65L, 46L),
        amplitudes = intArrayOf(0, 190, 0, 220)
    )

    fun error() = waveform(
        timings = longArrayOf(0L, 18L, 42L, 18L, 42L, 18L),
        amplitudes = intArrayOf(0, 150, 0, 150, 0, 150)
    )

    private fun oneShot(durationMs: Long, amplitude: Int) {
        if (!isEnabled) return
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        runCatching {
            val effect = if (v.hasAmplitudeControl()) {
                VibrationEffect.createOneShot(durationMs, amplitude.coerceIn(1, 255))
            } else {
                VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE)
            }
            v.vibrate(effect)
        }
    }

    private fun waveform(timings: LongArray, amplitudes: IntArray) {
        if (!isEnabled) return
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        runCatching {
            val effect = if (v.hasAmplitudeControl()) {
                VibrationEffect.createWaveform(timings, amplitudes, -1)
            } else {
                VibrationEffect.createWaveform(timings, -1)
            }
            v.vibrate(effect)
        }
    }
}
