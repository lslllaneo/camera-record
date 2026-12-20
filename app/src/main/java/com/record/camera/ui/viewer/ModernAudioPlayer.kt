package com.record.camera.ui.viewer

import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Forward5
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay5
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import com.record.camera.data.MediaItemEntity
import com.record.camera.ui.components.rememberVelumHaptic
import com.record.camera.ui.theme.CameraOverlayColors
import com.record.camera.ui.theme.VelumMotion
import com.record.camera.ui.theme.VelumRadius
import com.record.camera.util.Formatters
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.abs

private const val TAG = "ModernAudioPlayer"

/**
 * Neutral darkroom audio playback page powered by Media3 ExoPlayer.
 * Wires into [VideoControlsBridge] so [ViewerScreen]'s shared fluid scrubber
 * and speed selector drive audio playback seamlessly.
 */
@OptIn(UnstableApi::class)
@Composable
internal fun ModernAudioPlayer(
    item: MediaItemEntity,
    isActive: Boolean,
    playbackSpeed: Float,
    controlsBridge: VideoControlsBridge,
    onSwipeDownDismiss: () -> Unit,
    onSwipeUpDiscard: () -> Unit
) {
    val filePath = item.filePath
    val context = LocalContext.current
    val performHaptic = rememberVelumHaptic()
    val scope = rememberCoroutineScope()
    val dismissThresholdPx = with(LocalDensity.current) { 110.dp.toPx() }

    var isPlaying by remember(filePath) { mutableStateOf(false) }
    var durationMs by remember(filePath) { mutableLongStateOf(item.durationMs.coerceAtLeast(0L)) }
    var positionMs by remember(filePath) { mutableLongStateOf(0L) }
    var isScrubbing by remember(filePath) { mutableStateOf(false) }
    var scrubFraction by remember(filePath) { mutableFloatStateOf(0f) }
    var seekFeedbackLabel by remember(filePath) { mutableStateOf<String?>(null) }

    val dragOffsetY = remember(filePath) { Animatable(0f) }

    val exoPlayer = remember(filePath) {
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(1_000, 3_000, 400, 800)
            .setTargetBufferBytes(4 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(false)
            .setBackBuffer(0, false)
            .build()
        ExoPlayer.Builder(context)
            .setLoadControl(loadControl)
            .build().apply {
                setMediaItem(MediaItem.fromUri(Uri.fromFile(File(filePath))))
                playWhenReady = false
                volume = 1f
                playbackParameters = PlaybackParameters(playbackSpeed)
                prepare()
            }
    }

    fun flashSeekLabel(label: String) {
        seekFeedbackLabel = label
        scope.launch {
            delay(520L)
            if (seekFeedbackLabel == label) {
                seekFeedbackLabel = null
            }
        }
    }

    fun seekByDelta(deltaMs: Long) {
        val dur = durationMs.coerceAtLeast(0L)
        val next = (exoPlayer.currentPosition + deltaMs).coerceIn(0L, if (dur > 0L) dur else Long.MAX_VALUE)
        exoPlayer.seekTo(next)
        positionMs = next
        performHaptic(HapticFeedbackType.TextHandleMove)
        flashSeekLabel(if (deltaMs < 0) "-5s" else "+5s")
    }

    fun togglePlayPause() {
        performHaptic(HapticFeedbackType.TextHandleMove)
        if (exoPlayer.isPlaying) {
            exoPlayer.pause()
        } else {
            if (exoPlayer.playbackState == Player.STATE_ENDED) {
                exoPlayer.seekTo(0L)
            }
            exoPlayer.play()
        }
    }

    LaunchedEffect(isActive, filePath) {
        if (isActive) {
            controlsBridge.activeFilePath = filePath
            controlsBridge.onTogglePlayPause = { togglePlayPause() }
            controlsBridge.onSeekBy = { delta -> seekByDelta(delta) }
            controlsBridge.onScrubStart = { fraction ->
                isScrubbing = true
                scrubFraction = fraction
            }
            controlsBridge.onScrubChange = { fraction ->
                scrubFraction = fraction
                exoPlayer.seekTo((fraction * durationMs.coerceAtLeast(1L)).toLong())
            }
            controlsBridge.onScrubEnd = {
                val targetMs = (scrubFraction * durationMs.coerceAtLeast(1L)).toLong()
                exoPlayer.seekTo(targetMs)
                positionMs = targetMs
                isScrubbing = false
            }
            controlsBridge.onTapSeek = { fraction ->
                val targetMs = (fraction * durationMs.coerceAtLeast(1L)).toLong()
                exoPlayer.seekTo(targetMs)
                positionMs = targetMs
            }
        }
    }

    LaunchedEffect(isActive, isPlaying, durationMs, positionMs, isScrubbing, scrubFraction) {
        if (isActive) {
            controlsBridge.isPlaying = isPlaying
            controlsBridge.durationMs = durationMs
            controlsBridge.positionMs = positionMs
            controlsBridge.isScrubbing = isScrubbing
            controlsBridge.scrubFraction = scrubFraction
        }
    }

    LaunchedEffect(exoPlayer, playbackSpeed) {
        exoPlayer.playbackParameters = PlaybackParameters(playbackSpeed)
    }

    LaunchedEffect(isActive) {
        if (!isActive) {
            exoPlayer.pause()
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlayerError(error: PlaybackException) {
                Log.w(TAG, "Audio playback failed for $filePath", error)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    val d = exoPlayer.duration
                    if (d > 0L) durationMs = d
                } else if (playbackState == Player.STATE_ENDED) {
                    exoPlayer.seekTo(0L)
                    exoPlayer.pause()
                    positionMs = 0L
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    LaunchedEffect(exoPlayer, isPlaying, isScrubbing, isActive) {
        while (isActive && isPlaying && !isScrubbing) {
            positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            val d = exoPlayer.duration
            if (d > 0L) durationMs = d
            delay(65L)
        }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "audioPlaybackPulse")
    val ringScale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.14f,
        animationSpec = infiniteRepeatable(
            animation = tween(950),
            repeatMode = RepeatMode.Reverse
        ),
        label = "ringScale"
    )

    val displayPos = if (isScrubbing) (scrubFraction * durationMs.coerceAtLeast(1L)).toLong() else positionMs

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(filePath) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var verticalActive = false
                    var totalDx = 0f
                    var totalDy = 0f

                    do {
                        val event = awaitPointerEvent()
                        val pan = event.calculatePan()
                        if (event.changes.count { it.pressed } == 1 && pan != Offset.Zero) {
                            totalDx += pan.x
                            totalDy += pan.y
                            if (!verticalActive && abs(totalDy) > 28f && abs(totalDy) > abs(totalDx) * 1.6f) {
                                verticalActive = true
                            }
                            if (verticalActive) {
                                val nextY = dragOffsetY.value + pan.y
                                scope.launch { dragOffsetY.snapTo(nextY) }
                                event.changes.forEach { it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })

                    if (verticalActive) {
                        when {
                            dragOffsetY.value >= dismissThresholdPx -> onSwipeDownDismiss()
                            dragOffsetY.value <= -dismissThresholdPx -> {
                                scope.launch { dragOffsetY.snapTo(0f) }
                                onSwipeUpDiscard()
                            }
                            else -> scope.launch { dragOffsetY.animateTo(0f, VelumMotion.bouncySpring()) }
                        }
                    }
                }
            }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(translationY = dragOffsetY.value)
                .padding(horizontal = 28.dp)
                .padding(bottom = 178.dp, top = 76.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            // Neutral darkroom acoustic emblem
            Box(contentAlignment = Alignment.Center) {
                if (isPlaying) {
                    Surface(
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.05f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                        modifier = Modifier
                            .size(132.dp)
                            .scale(ringScale)
                    ) {}
                }
                Surface(
                    shape = CircleShape,
                    color = Color.White.copy(alpha = 0.08f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                    modifier = Modifier.size(104.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.GraphicEq else Icons.Rounded.Mic,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(44.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(26.dp))

            Text(
                text = Formatters.formatDuration(displayPos),
                style = TextStyle(
                    fontSize = 46.sp,
                    lineHeight = 52.sp,
                    fontWeight = FontWeight.Light,
                    fontFeatureSettings = "tnum"
                ),
                color = Color.White
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = "${item.fileName} · ${Formatters.formatFileSize(item.fileSizeBytes)}",
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = 0.58f)
            )

            Spacer(modifier = Modifier.height(34.dp))

            // Centered transport controls matching ModernVideoPlayer
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(26.dp)
            ) {
                Surface(
                    onClick = { seekByDelta(-5_000L) },
                    shape = CircleShape,
                    color = Color.White.copy(alpha = 0.10f),
                    border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.20f)),
                    modifier = Modifier.size(52.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Replay5,
                            contentDescription = "快退 5 秒",
                            tint = Color.White,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }

                Surface(
                    onClick = { togglePlayPause() },
                    shape = CircleShape,
                    color = Color.White.copy(alpha = 0.16f),
                    border = BorderStroke(1.25.dp, Color.White.copy(alpha = 0.36f)),
                    modifier = Modifier.size(72.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "暂停录音" else "播放录音",
                            tint = Color.White,
                            modifier = Modifier.size(38.dp)
                        )
                    }
                }

                Surface(
                    onClick = { seekByDelta(5_000L) },
                    shape = CircleShape,
                    color = Color.White.copy(alpha = 0.10f),
                    border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.20f)),
                    modifier = Modifier.size(52.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Forward5,
                            contentDescription = "快进 5 秒",
                            tint = Color.White,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = seekFeedbackLabel != null,
            enter = fadeIn(tween(100)),
            exit = fadeOut(tween(180)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 70.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(VelumRadius.Pill),
                color = CameraOverlayColors.GlassBgStrong,
                border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.18f))
            ) {
                Text(
                    text = seekFeedbackLabel.orEmpty(),
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
internal fun AudioPagePreview(item: MediaItemEntity) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.padding(bottom = 120.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = Color.White.copy(alpha = 0.08f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                modifier = Modifier.size(96.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(40.dp)
                    )
                }
            }
            Text(
                text = Formatters.formatDuration(item.durationMs),
                style = MaterialTheme.typography.titleLarge,
                color = Color.White
            )
        }
    }
}
