package com.record.camera.camera

import android.content.Context
import android.content.Intent
import android.media.MediaRecorder
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.record.camera.data.AppSettings
import com.record.camera.data.MediaRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.log10

data class AudioRecordingState(
    val isRecording: Boolean = false,
    val isStarting: Boolean = false,
    val isPaused: Boolean = false,
    val durationMs: Long = 0L,
    val amplitude: Float = 0f,
    val waveformSamples: List<Float> = emptyList(),
    val statusMessage: String? = null
)

class AudioRecordingManager(
    private val appContext: Context,
    private val repository: MediaRepository,
    private val appSettings: AppSettings
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val recorderDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    private val _state = MutableStateFlow(AudioRecordingState())
    val state: StateFlow<AudioRecordingState> = _state.asStateFlow()

    private var mediaRecorder: MediaRecorder? = null
    private var outputFile: File? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var tickerJob: Job? = null

    private var segmentStartRealtimeMs: Long = 0L
    private var accumulatedDurationMs: Long = 0L
    private var onTickNotificationCallback: ((Long, Boolean) -> Unit)? = null
    private var onFinishedCallback: (() -> Unit)? = null

    fun postStatusMessage(msg: String) {
        _state.update { it.copy(statusMessage = msg) }
    }

    fun clearStatusMessage() {
        _state.update { it.copy(statusMessage = null) }
    }

    fun startBackgroundRecording() {
        val st = _state.value
        if (st.isRecording || st.isStarting || AudioRecordingService.isRunning) return
        _state.update { it.copy(isStarting = true) }

        val intent = Intent(appContext, AudioRecordingService::class.java).apply {
            action = AudioRecordingService.ACTION_START
        }
        ContextCompat.startForegroundService(appContext, intent)
    }

    internal fun startInService(
        onTickNotification: (durationMs: Long, isPaused: Boolean) -> Unit,
        onRecordingFinished: () -> Unit
    ) {
        scope.launch {
            if (_state.value.isRecording && mediaRecorder != null) {
                onTickNotificationCallback = onTickNotification
                onFinishedCallback = onRecordingFinished
                return@launch
            }

            onTickNotificationCallback = onTickNotification
            onFinishedCallback = onRecordingFinished
            _state.update { it.copy(isStarting = true) }

            val quality = appSettings.state.value.audioQuality
            val targetFile = repository.createAudioFile()

            val started = withContext(recorderDispatcher) {
                runCatching {
                    val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        MediaRecorder(appContext)
                    } else {
                        @Suppress("DEPRECATION")
                        MediaRecorder()
                    }
                    recorder.apply {
                        setAudioSource(MediaRecorder.AudioSource.MIC)
                        setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                        setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                        setAudioChannels(1)
                        setAudioSamplingRate(quality.sampleRateHz)
                        setAudioEncodingBitRate(quality.bitrateBps)
                        setOutputFile(targetFile.absolutePath)
                        prepare()
                        start()
                    }
                }.onFailure { err ->
                    Log.w(TAG, "Failed to start MediaRecorder", err)
                    runCatching { targetFile.delete() }
                }
            }

            val recorder = started.getOrNull()
            if (recorder == null) {
                val errMsg = started.exceptionOrNull()?.localizedMessage ?: "麦克风被占用或不可用"
                resetStateAndNotifyFinish(
                    message = "无法启动录音: $errMsg",
                    finished = onRecordingFinished
                )
                return@launch
            }

            mediaRecorder = recorder
            outputFile = targetFile
            accumulatedDurationMs = 0L
            segmentStartRealtimeMs = SystemClock.elapsedRealtime()
            acquireWakeLock()

            _state.update {
                it.copy(
                    isRecording = true,
                    isStarting = false,
                    isPaused = false,
                    durationMs = 0L,
                    amplitude = 0f,
                    waveformSamples = emptyList()
                )
            }
            onTickNotification(0L, false)
            startTicker()
        }
    }

    fun togglePause() {
        scope.launch {
            val recorder = mediaRecorder ?: return@launch
            val st = _state.value
            if (!st.isRecording) return@launch

            if (st.isPaused) {
                val resumed = withContext(recorderDispatcher) {
                    runCatching { recorder.resume() }.isSuccess
                }
                if (resumed) {
                    segmentStartRealtimeMs = SystemClock.elapsedRealtime()
                    _state.update { it.copy(isPaused = false) }
                    onTickNotificationCallback?.invoke(accumulatedDurationMs, false)
                }
            } else {
                val nowElapsed = currentElapsedMs()
                val paused = withContext(recorderDispatcher) {
                    runCatching { recorder.pause() }.isSuccess
                }
                if (paused) {
                    accumulatedDurationMs = nowElapsed
                    _state.update {
                        it.copy(
                            isPaused = true,
                            durationMs = accumulatedDurationMs,
                            amplitude = 0f
                        )
                    }
                    onTickNotificationCallback?.invoke(accumulatedDurationMs, true)
                }
            }
        }
    }

    fun stopRecording() {
        scope.launch {
            val recorder = mediaRecorder
            val file = outputFile
            val finished = onFinishedCallback

            if (recorder == null) {
                if (_state.value.isRecording || _state.value.isStarting) {
                    resetStateAndNotifyFinish(message = null, finished = finished)
                } else {
                    finished?.invoke()
                }
                return@launch
            }

            tickerJob?.cancel()
            tickerJob = null

            val finalDurationMs = if (_state.value.isPaused) {
                accumulatedDurationMs
            } else {
                currentElapsedMs()
            }

            mediaRecorder = null
            outputFile = null
            onTickNotificationCallback = null
            onFinishedCallback = null
            releaseWakeLock()

            val stoppedCleanly = withContext(recorderDispatcher) {
                val ok = runCatching {
                    recorder.stop()
                }.onFailure { err ->
                    Log.w(TAG, "MediaRecorder stop error (likely too short)", err)
                }.isSuccess
                runCatching { recorder.reset() }
                runCatching { recorder.release() }
                ok
            }

            _state.update {
                it.copy(
                    isRecording = false,
                    isStarting = false,
                    isPaused = false,
                    durationMs = 0L,
                    amplitude = 0f,
                    waveformSamples = emptyList()
                )
            }

            val validFile = file?.takeIf {
                stoppedCleanly && it.exists() && it.length() > 0L && finalDurationMs >= MIN_VALID_DURATION_MS
            }

            if (validFile != null) {
                repository.registerCapturedAudio(validFile, finalDurationMs)
                postStatusMessage("录音已存入私有暗房")
            } else {
                runCatching { file?.delete() }
                postStatusMessage(
                    if (finalDurationMs < MIN_VALID_DURATION_MS) "录音时间过短，已忽略" else "录音保存失败"
                )
            }

            finished?.invoke()
        }
    }

    private fun resetStateAndNotifyFinish(
        message: String?,
        finished: (() -> Unit)?
    ) {
        tickerJob?.cancel()
        tickerJob = null
        mediaRecorder = null
        outputFile = null
        onTickNotificationCallback = null
        onFinishedCallback = null
        releaseWakeLock()

        _state.update {
            it.copy(
                isRecording = false,
                isStarting = false,
                isPaused = false,
                durationMs = 0L,
                amplitude = 0f,
                waveformSamples = emptyList(),
                statusMessage = message ?: it.statusMessage
            )
        }
        finished?.invoke()
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            var lastNotifiedSec = 0L
            while (isActive) {
                delay(TICK_INTERVAL_MS)
                val st = _state.value
                if (!st.isRecording) break
                if (st.isPaused) continue

                val elapsed = currentElapsedMs()
                val rawAmp = withContext(recorderDispatcher) {
                    runCatching { mediaRecorder?.maxAmplitude ?: 0 }.getOrDefault(0)
                }
                val normalized = normalizeAmplitude(rawAmp)

                _state.update { cur ->
                    val nextSamples = (cur.waveformSamples + normalized).takeLast(MAX_WAVEFORM_BARS)
                    cur.copy(
                        durationMs = elapsed,
                        amplitude = normalized,
                        waveformSamples = nextSamples
                    )
                }

                val sec = elapsed / 1000L
                if (sec != lastNotifiedSec) {
                    lastNotifiedSec = sec
                    onTickNotificationCallback?.invoke(elapsed, false)
                }
            }
        }
    }

    private fun currentElapsedMs(): Long {
        val delta = (SystemClock.elapsedRealtime() - segmentStartRealtimeMs).coerceAtLeast(0L)
        return accumulatedDurationMs + delta
    }

    private fun normalizeAmplitude(raw: Int): Float {
        if (raw <= 80) return 0.04f
        // Map 80..32767 to a pleasing 0.06..1.0 perceptual curve via dB scale
        val db = 20.0 * log10(raw.coerceAtMost(32767) / 32767.0)
        // Roughly -52 dB (quiet room) .. 0 dB (loud speech)
        val linear = ((db + 52.0) / 52.0).toFloat()
        return linear.coerceIn(0.06f, 1f)
    }

    private fun acquireWakeLock() {
        releaseWakeLock()
        val pm = appContext.getSystemService(PowerManager::class.java) ?: return
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "velum:audio_recording").apply {
            setReferenceCounted(false)
            acquire(MAX_WAKELOCK_MS)
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    companion object {
        private const val TAG = "VelumAudio"
        private const val TICK_INTERVAL_MS = 80L
        private const val MIN_VALID_DURATION_MS = 350L
        private const val MAX_WAVEFORM_BARS = 44
        private const val MAX_WAKELOCK_MS = 6 * 60 * 60 * 1000L // 6 hours safety bound
    }
}
