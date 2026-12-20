package com.record.camera.ui.viewer

import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Forward5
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
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.record.camera.ui.components.rememberVelumHaptic
import com.record.camera.ui.theme.CameraOverlayColors
import com.record.camera.ui.theme.VelumMotion
import com.record.camera.ui.theme.VelumRadius
import com.record.camera.util.Formatters
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.abs

private const val TAG = "ModernVideoPlayer"

/**
 * Reactive bridge between the active [ModernVideoPlayer] page and [ViewerScreen]'s
 * frameless bottom scrubber & transport row.
 */
@Stable
internal class VideoControlsBridge {
    var activeFilePath by mutableStateOf<String?>(null)
    var isPlaying by mutableStateOf(false)
    var durationMs by mutableLongStateOf(0L)
    var positionMs by mutableLongStateOf(0L)
    var isScrubbing by mutableStateOf(false)
    var scrubFraction by mutableFloatStateOf(0f)

    internal var onTogglePlayPause: (() -> Unit)? = null
    internal var onSeekBy: ((Long) -> Unit)? = null
    internal var onScrubStart: ((Float) -> Unit)? = null
    internal var onScrubChange: ((Float) -> Unit)? = null
    internal var onScrubEnd: (() -> Unit)? = null
    internal var onTapSeek: ((Float) -> Unit)? = null

    val safeDuration: Long get() = durationMs.coerceAtLeast(1L)

    val displayPositionMs: Long
        get() = if (isScrubbing) (scrubFraction * safeDuration).toLong() else positionMs

    val displayFraction: Float
        get() = if (isScrubbing) scrubFraction else (positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
}

/**
 * Flagship-style edge-to-edge video player:
 *  - Large centered frosted-glass Play/Pause + ±5s seek buttons when chrome is visible
 *  - Double-tap left/right to seek ±5s; double-tap center to play/pause; long-press for 2.0x boost
 *  - Smooth spring downward swipe to dismiss back to Gallery
 *  - Frameless, full-width 44dp-tall bottom scrubber with live floating timestamp preview
 */
@OptIn(UnstableApi::class)
@Composable
internal fun ModernVideoPlayer(
    filePath: String,
    isActive: Boolean,
    chromeVisible: Boolean,
    isMuted: Boolean,
    playbackSpeed: Float,
    controlsBridge: VideoControlsBridge,
    onChromeVisibleChange: (Boolean) -> Unit,
    onSwipeDownDismiss: () -> Unit
) {
    val context = LocalContext.current
    val performHaptic = rememberVelumHaptic()
    val scope = rememberCoroutineScope()
    val dismissThresholdPx = with(LocalDensity.current) { 110.dp.toPx() }

    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var hasStartedOnce by remember(filePath) { mutableStateOf(false) }
    var isPlaying by remember(filePath) { mutableStateOf(false) }
    var durationMs by remember(filePath) { mutableLongStateOf(0L) }
    var positionMs by remember(filePath) { mutableLongStateOf(0L) }
    var isScrubbing by remember(filePath) { mutableStateOf(false) }
    var scrubFraction by remember(filePath) { mutableFloatStateOf(0f) }
    var isSpeedBoosted by remember(filePath) { mutableStateOf(false) }
    var seekFeedbackLabel by remember(filePath) { mutableStateOf<String?>(null) }
    var interactionTick by remember(filePath) { mutableLongStateOf(0L) }

    val dismissDragY = remember(filePath) { Animatable(0f) }

    val exoPlayer = remember(filePath) {
        // Local files load instantly, so the stock 50s / ~137.5 MiB pre-buffer can pin
        // 130 MB+ of byte[] chunks on the Java heap per player. Cap both duration and
        // bytes (with prioritizeTimeOverSizeThresholds = false so the byte cap wins)
        // to keep playback smooth for both 1080p and 4K without risking OOM.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 1_500,
                /* maxBufferMs = */ 4_000,
                /* bufferForPlaybackMs = */ 500,
                /* bufferForPlaybackAfterRebufferMs = */ 1_000
            )
            .setTargetBufferBytes(12 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(false)
            .setBackBuffer(0, false)
            .build()
        ExoPlayer.Builder(context)
            .setLoadControl(loadControl)
            .build().apply {
                setMediaItem(MediaItem.fromUri(Uri.fromFile(File(filePath))))
                playWhenReady = false
                volume = if (isMuted) 0f else 1f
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
        interactionTick++
        performHaptic(HapticFeedbackType.TextHandleMove)
        flashSeekLabel(if (deltaMs < 0) "-5s" else "+5s")
    }

    fun togglePlayPause() {
        performHaptic(HapticFeedbackType.TextHandleMove)
        if (exoPlayer.isPlaying) {
            exoPlayer.pause()
            onChromeVisibleChange(true)
        } else {
            if (exoPlayer.playbackState == Player.STATE_ENDED) {
                exoPlayer.seekTo(0L)
            }
            exoPlayer.play()
            hasStartedOnce = true
            interactionTick++
        }
    }

    // Bind action callbacks once per active video page
    LaunchedEffect(isActive, filePath) {
        if (isActive) {
            controlsBridge.activeFilePath = filePath
            controlsBridge.onTogglePlayPause = { togglePlayPause() }
            controlsBridge.onSeekBy = { delta -> seekByDelta(delta) }
            controlsBridge.onScrubStart = { fraction ->
                isScrubbing = true
                scrubFraction = fraction
                interactionTick++
            }
            controlsBridge.onScrubChange = { fraction ->
                scrubFraction = fraction
                exoPlayer.seekTo((fraction * durationMs.coerceAtLeast(1L)).toLong())
                interactionTick++
            }
            controlsBridge.onScrubEnd = {
                val targetMs = (scrubFraction * durationMs.coerceAtLeast(1L)).toLong()
                exoPlayer.seekTo(targetMs)
                positionMs = targetMs
                isScrubbing = false
                interactionTick++
            }
            controlsBridge.onTapSeek = { fraction ->
                val targetMs = (fraction * durationMs.coerceAtLeast(1L)).toLong()
                exoPlayer.seekTo(targetMs)
                positionMs = targetMs
                interactionTick++
            }
        }
    }

    // Sync lightweight playback state into the shared controlsBridge
    LaunchedEffect(isActive, isPlaying, durationMs, positionMs, isScrubbing, scrubFraction) {
        if (isActive) {
            controlsBridge.isPlaying = isPlaying
            controlsBridge.durationMs = durationMs
            controlsBridge.positionMs = positionMs
            controlsBridge.isScrubbing = isScrubbing
            controlsBridge.scrubFraction = scrubFraction
        }
    }

    LaunchedEffect(exoPlayer, isMuted) {
        exoPlayer.volume = if (isMuted) 0f else 1f
    }

    LaunchedEffect(exoPlayer, playbackSpeed, isSpeedBoosted) {
        val effective = if (isSpeedBoosted) 2f else playbackSpeed
        exoPlayer.playbackParameters = PlaybackParameters(effective)
    }

    LaunchedEffect(isActive) {
        if (!isActive) {
            isSpeedBoosted = false
            exoPlayer.pause()
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (playing) hasStartedOnce = true
            }

            override fun onPlayerError(error: PlaybackException) {
                Log.w(TAG, "Playback failed for $filePath", error)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    val d = exoPlayer.duration
                    if (d > 0L) durationMs = d
                } else if (playbackState == Player.STATE_ENDED) {
                    isSpeedBoosted = false
                    exoPlayer.seekTo(0L)
                    exoPlayer.pause()
                    positionMs = 0L
                    onChromeVisibleChange(true)
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    // Smooth playback progress ticker
    LaunchedEffect(exoPlayer, isPlaying, isScrubbing, isActive) {
        while (isActive && isPlaying && !isScrubbing) {
            positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            val d = exoPlayer.duration
            if (d > 0L) durationMs = d
            delay(65L)
        }
    }

    // Auto-hide chrome cleanly while playing
    LaunchedEffect(isActive, isPlaying, chromeVisible, isScrubbing, interactionTick) {
        if (isActive && isPlaying && chromeVisible && !isScrubbing) {
            delay(2500L)
            if (isPlaying && !isScrubbing) {
                onChromeVisibleChange(false)
            }
        }
    }

    val safeDuration = durationMs.coerceAtLeast(1L)
    val displayFraction = if (isScrubbing) {
        scrubFraction
    } else {
        (positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    }
    val dismissProgress = (dismissDragY.value / (dismissThresholdPx * 2f)).coerceIn(0f, 1f)
    val dismissScale = (1f - dismissProgress * 0.14f).coerceIn(0.86f, 1f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
            .background(Color.Black.copy(alpha = (1f - dismissProgress * 0.55f).coerceIn(0.35f, 1f)))
    ) {
        // Full-bleed video surface
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                }
            },
            update = { view ->
                if (view.player !== exoPlayer) {
                    view.player = exoPlayer
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(
                    scaleX = dismissScale,
                    scaleY = dismissScale,
                    translationY = dismissDragY.value
                )
        )

        // Gesture layer: tap, double-tap left/center/right, long-press 2x boost, swipe-down dismiss
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(filePath, hasStartedOnce, isPlaying, chromeVisible) {
                    detectTapGestures(
                        onTap = {
                            if (!hasStartedOnce && !isPlaying) {
                                togglePlayPause()
                            } else {
                                val nextChrome = !chromeVisible
                                onChromeVisibleChange(nextChrome)
                                if (nextChrome) interactionTick++
                            }
                        },
                        onDoubleTap = { offset ->
                            val w = containerSize.width.toFloat().coerceAtLeast(1f)
                            when {
                                offset.x < w * 0.30f -> seekByDelta(-5_000L)
                                offset.x > w * 0.70f -> seekByDelta(5_000L)
                                else -> togglePlayPause()
                            }
                        },
                        onPress = {
                            var boosted = false
                            val boostJob = scope.launch {
                                delay(360L)
                                if (exoPlayer.isPlaying && dismissDragY.value < 8f) {
                                    boosted = true
                                    isSpeedBoosted = true
                                    performHaptic(HapticFeedbackType.LongPress)
                                }
                            }
                            try {
                                tryAwaitRelease()
                            } finally {
                                boostJob.cancel()
                                if (boosted) {
                                    isSpeedBoosted = false
                                }
                            }
                        }
                    )
                }
                .pointerInput(filePath) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        var verticalDismissActive = false
                        var totalDx = 0f
                        var totalDy = 0f

                        do {
                            val event = awaitPointerEvent()
                            val panChange = event.calculatePan()
                            if (event.changes.count { it.pressed } == 1 && !isSpeedBoosted && panChange != Offset.Zero) {
                                totalDx += panChange.x
                                totalDy += panChange.y
                                if (!verticalDismissActive && totalDy > 26f && abs(totalDy) > abs(totalDx) * 1.6f) {
                                    verticalDismissActive = true
                                }
                                if (verticalDismissActive) {
                                    val nextY = (dismissDragY.value + panChange.y).coerceAtLeast(0f)
                                    scope.launch { dismissDragY.snapTo(nextY) }
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        } while (event.changes.any { it.pressed })

                        if (verticalDismissActive) {
                            if (dismissDragY.value >= dismissThresholdPx) {
                                onSwipeDownDismiss()
                            } else {
                                scope.launch {
                                    dismissDragY.animateTo(0f, VelumMotion.bouncySpring())
                                }
                            }
                        }
                    }
                }
        )

        // Large modern centered frosted-glass transport controls (visible with chrome or when paused)
        AnimatedVisibility(
            visible = (chromeVisible || !hasStartedOnce || !isPlaying) && !isScrubbing && !isSpeedBoosted,
            enter = fadeIn(tween(160)) + scaleIn(initialScale = 0.92f, animationSpec = tween(160)),
            exit = fadeOut(tween(150)) + scaleOut(targetScale = 0.92f, animationSpec = tween(150)),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(26.dp)
            ) {
                // -5s Seek Button (52dp touch target)
                if (hasStartedOnce) {
                    Surface(
                        onClick = { seekByDelta(-5_000L) },
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.44f),
                        border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.22f)),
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
                }

                // Hero Play/Pause Frosted Button (72dp touch target)
                Surface(
                    onClick = { togglePlayPause() },
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.50f),
                    border = BorderStroke(1.25.dp, Color.White.copy(alpha = 0.34f)),
                    modifier = Modifier.size(72.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "暂停视频" else "播放视频",
                            tint = Color.White,
                            modifier = Modifier.size(38.dp)
                        )
                    }
                }

                // +5s Seek Button (52dp touch target)
                if (hasStartedOnce) {
                    Surface(
                        onClick = { seekByDelta(5_000L) },
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.44f),
                        border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.22f)),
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
        }

        // Transient ±5s seek feedback pill
        AnimatedVisibility(
            visible = seekFeedbackLabel != null && !isSpeedBoosted,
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

        // 2.0x long-press boost indicator pill
        AnimatedVisibility(
            visible = isSpeedBoosted,
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(140)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 70.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(VelumRadius.Pill),
                color = CameraOverlayColors.GlassBgStrong,
                border = BorderStroke(1.dp, CameraOverlayColors.Amber.copy(alpha = 0.5f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FastForward,
                        contentDescription = null,
                        tint = CameraOverlayColors.Amber,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "2.0x 倍速播放中",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Ultra-clean hairline progress indicator during immersive fullscreen playback
        AnimatedVisibility(
            visible = !chromeVisible && isPlaying && durationMs > 0L,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color.White.copy(alpha = 0.18f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(displayFraction)
                        .height(2.5.dp)
                        .background(Color.White.copy(alpha = 0.7f))
                )
            }
        }
    }
}

/**
 * Frameless, full-width modern video scrubber & spacious glass pill controls,
 * rendered directly on [ViewerScreen]'s bottom gradient scrim (no retro gray box).
 */
@Composable
internal fun ModernVideoControlBar(
    bridge: VideoControlsBridge,
    isMuted: Boolean,
    playbackSpeed: Float,
    onToggleMute: () -> Unit,
    onCycleSpeed: () -> Unit,
    showMuteToggle: Boolean = true,
    modifier: Modifier = Modifier
) {
    val performHaptic = rememberVelumHaptic()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Big floating live timestamp preview pill while scrubbing so thumb never blocks time
        AnimatedVisibility(
            visible = bridge.isScrubbing,
            enter = fadeIn(tween(90)) + scaleIn(initialScale = 0.92f, animationSpec = tween(90)),
            exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.92f, animationSpec = tween(120))
        ) {
            Surface(
                shape = RoundedCornerShape(VelumRadius.Pill),
                color = CameraOverlayColors.GlassBgStrong,
                border = BorderStroke(1.dp, CameraOverlayColors.Amber.copy(alpha = 0.6f)),
                modifier = Modifier.padding(bottom = 10.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = Formatters.formatDuration(bridge.displayPositionMs),
                        style = MaterialTheme.typography.titleMedium,
                        color = CameraOverlayColors.Amber,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = " / ${Formatters.formatDuration(bridge.durationMs)}",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White.copy(alpha = 0.72f)
                    )
                }
            }
        }

        // Spacious 44dp-tall interactive scrubber
        ModernFluidScrubber(
            fraction = bridge.displayFraction,
            isScrubbing = bridge.isScrubbing,
            onScrubStart = { bridge.onScrubStart?.invoke(it) },
            onScrubChange = { bridge.onScrubChange?.invoke(it) },
            onScrubEnd = { bridge.onScrubEnd?.invoke() },
            onTapSeek = { bridge.onTapSeek?.invoke(it) }
        )

        Spacer(modifier = Modifier.height(2.dp))

        // Airy row: Crisp Time Readout (left) | Spacious 40dp Speed & Mute Glass Pills (right)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = Formatters.formatDuration(bridge.displayPositionMs),
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                )
                Text(
                    text = " / ${Formatters.formatDuration(bridge.durationMs)}",
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White.copy(alpha = 0.55f),
                    fontSize = 13.sp
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Generous Speed Pill
                Surface(
                    onClick = {
                        performHaptic(HapticFeedbackType.TextHandleMove)
                        onCycleSpeed()
                    },
                    shape = RoundedCornerShape(VelumRadius.Pill),
                    color = if (playbackSpeed > 1.05f) CameraOverlayColors.AmberSoft else Color.White.copy(alpha = 0.14f),
                    border = BorderStroke(
                        0.75.dp,
                        if (playbackSpeed > 1.05f) CameraOverlayColors.Amber.copy(alpha = 0.6f)
                        else Color.White.copy(alpha = 0.16f)
                    )
                ) {
                    Text(
                        text = formatSpeedLabel(playbackSpeed),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (playbackSpeed > 1.05f) CameraOverlayColors.Amber else Color.White,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }

                // Generous Mute / Audio Pill with clear icon + text (shown for video)
                if (showMuteToggle) {
                    Surface(
                        onClick = {
                            performHaptic(HapticFeedbackType.TextHandleMove)
                            onToggleMute()
                        },
                        shape = RoundedCornerShape(VelumRadius.Pill),
                        color = if (isMuted) CameraOverlayColors.AmberSoft else Color.White.copy(alpha = 0.14f),
                        border = BorderStroke(
                            0.75.dp,
                            if (isMuted) CameraOverlayColors.Amber.copy(alpha = 0.6f)
                            else Color.White.copy(alpha = 0.16f)
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = if (isMuted) {
                                    Icons.AutoMirrored.Rounded.VolumeOff
                                } else {
                                    Icons.AutoMirrored.Rounded.VolumeUp
                                },
                                contentDescription = if (isMuted) "取消静音" else "静音",
                                tint = if (isMuted) CameraOverlayColors.Amber else Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = if (isMuted) "静音" else "有声",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (isMuted) CameraOverlayColors.Amber else Color.White,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModernFluidScrubber(
    fraction: Float,
    isScrubbing: Boolean,
    onScrubStart: (Float) -> Unit,
    onScrubChange: (Float) -> Unit,
    onScrubEnd: () -> Unit,
    onTapSeek: (Float) -> Unit
) {
    var trackWidthPx by remember { mutableFloatStateOf(1f) }
    val trackHeight by animateDpAsState(
        targetValue = if (isScrubbing) 9.dp else 5.dp,
        animationSpec = VelumMotion.snappySpring(),
        label = "scrubberHeight"
    )
    val thumbSize by animateDpAsState(
        targetValue = if (isScrubbing) 18.dp else 13.dp,
        animationSpec = VelumMotion.snappySpring(),
        label = "thumbSize"
    )
    val thumbAlpha by animateFloatAsState(
        targetValue = if (isScrubbing) 1f else 0.95f,
        label = "thumbAlpha"
    )
    val thumbSizePx = with(LocalDensity.current) { thumbSize.toPx() }
    val clampedFraction = fraction.coerceIn(0f, 1f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp)
            .onSizeChanged { size ->
                if (size.width > 0) trackWidthPx = size.width.toFloat()
            }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val target = (offset.x / trackWidthPx).coerceIn(0f, 1f)
                    onTapSeek(target)
                }
            }
            .pointerInput(Unit) {
                var currentX = 0f
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        currentX = offset.x
                        onScrubStart((currentX / trackWidthPx).coerceIn(0f, 1f))
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        currentX = (currentX + dragAmount).coerceIn(0f, trackWidthPx)
                        onScrubChange((currentX / trackWidthPx).coerceIn(0f, 1f))
                    },
                    onDragEnd = { onScrubEnd() },
                    onDragCancel = { onScrubEnd() }
                )
            },
        contentAlignment = Alignment.CenterStart
    ) {
        // Inactive pill track
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(trackHeight)
                .clip(RoundedCornerShape(VelumRadius.Pill))
                .background(Color.White.copy(alpha = 0.24f))
        )

        // Active pill track
        Box(
            modifier = Modifier
                .fillMaxWidth(clampedFraction)
                .height(trackHeight)
                .clip(RoundedCornerShape(VelumRadius.Pill))
                .background(if (isScrubbing) CameraOverlayColors.Amber else Color.White)
        )

        // Crisp thumb knob
        Box(
            modifier = Modifier
                .graphicsLayer {
                    translationX = ((trackWidthPx - thumbSizePx).coerceAtLeast(0f)) * clampedFraction
                }
                .size(thumbSize)
                .clip(CircleShape)
                .background(if (isScrubbing) CameraOverlayColors.Amber else Color.White.copy(alpha = thumbAlpha))
        )
    }
}

private fun formatSpeedLabel(speed: Float): String = when {
    speed >= 1.9f -> "2.0x"
    speed >= 1.4f -> "1.5x"
    else -> "1.0x"
}
