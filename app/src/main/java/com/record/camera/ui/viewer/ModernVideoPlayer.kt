package com.record.camera.ui.viewer

import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.record.camera.VelumApplication
import com.record.camera.util.Formatters
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/**
 * Full-bleed modern video player without Media3's legacy controller overlay.
 *
 * Interaction contract:
 *  - Starts paused on the first frame (Option C).
 *  - First single tap starts playback immediately (default muted; remembers mute across videos).
 *  - While playing: single tap toggles chrome (auto-hides after 2.4s); double tap pauses/resumes
 *    with a transient non-sticky glyph; long press boosts playback to 2.0x until released.
 *  - Sleek Compose scrubber + compact play/mute/speed row sits neatly above the bottom deck.
 */
@OptIn(UnstableApi::class)
@Composable
internal fun ModernVideoPlayer(
    filePath: String,
    isActive: Boolean,
    chromeVisible: Boolean,
    isMuted: Boolean,
    playbackSpeed: Float,
    onToggleMute: () -> Unit,
    onCycleSpeed: () -> Unit,
    onChromeVisibleChange: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val appSettings = remember(context) { (context.applicationContext as? VelumApplication)?.appSettings }
    val scope = rememberCoroutineScope()

    fun performHaptic(type: HapticFeedbackType) {
        if (appSettings?.state?.value?.hapticsEnabled == true) {
            haptic.performHapticFeedback(type)
        }
    }

    var hasStartedOnce by remember(filePath) { mutableStateOf(false) }
    var isPlaying by remember(filePath) { mutableStateOf(false) }
    var durationMs by remember(filePath) { mutableLongStateOf(0L) }
    var positionMs by remember(filePath) { mutableLongStateOf(0L) }
    var isScrubbing by remember(filePath) { mutableStateOf(false) }
    var scrubFraction by remember(filePath) { mutableFloatStateOf(0f) }
    var isSpeedBoosted by remember(filePath) { mutableStateOf(false) }
    var transientGlyph by remember(filePath) { mutableStateOf<Boolean?>(null) } // true=play, false=pause
    var interactionTick by remember(filePath) { mutableLongStateOf(0L) }

    val exoPlayer = remember(filePath) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(File(filePath))))
            playWhenReady = false
            volume = if (isMuted) 0f else 1f
            playbackParameters = PlaybackParameters(playbackSpeed)
            prepare()
        }
    }

    // Keep player volume synced with shared session mute state
    LaunchedEffect(exoPlayer, isMuted) {
        exoPlayer.volume = if (isMuted) 0f else 1f
    }

    // Keep player speed synced with shared speed & temporary 2x long-press boost
    LaunchedEffect(exoPlayer, playbackSpeed, isSpeedBoosted) {
        val effective = if (isSpeedBoosted) 2f else playbackSpeed
        exoPlayer.playbackParameters = PlaybackParameters(effective)
    }

    // Pause when user swipes to another page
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
            delay(80L)
        }
    }

    // Auto-hide chrome cleanly while playing (never hides while scrubbing or paused)
    LaunchedEffect(isActive, isPlaying, chromeVisible, isScrubbing, interactionTick) {
        if (isActive && isPlaying && chromeVisible && !isScrubbing) {
            delay(2400L)
            if (isPlaying && !isScrubbing) {
                onChromeVisibleChange(false)
            }
        }
    }

    fun flashGlyph(nowPlaying: Boolean) {
        transientGlyph = nowPlaying
        scope.launch {
            delay(380L)
            if (transientGlyph == nowPlaying) {
                transientGlyph = null
            }
        }
    }

    fun togglePlayPause(showFeedbackGlyph: Boolean) {
        if (exoPlayer.isPlaying) {
            exoPlayer.pause()
            if (showFeedbackGlyph) flashGlyph(false)
            onChromeVisibleChange(true)
        } else {
            if (exoPlayer.playbackState == Player.STATE_ENDED) {
                exoPlayer.seekTo(0L)
            }
            exoPlayer.play()
            hasStartedOnce = true
            interactionTick++
            if (showFeedbackGlyph) flashGlyph(true)
        }
    }

    val safeDuration = durationMs.coerceAtLeast(1L)
    val displayPositionMs = if (isScrubbing) {
        (scrubFraction * safeDuration).toLong()
    } else {
        positionMs
    }
    val displayFraction = if (isScrubbing) {
        scrubFraction
    } else {
        (positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // Pure edge-to-edge video surface (legacy Media3 controller disabled)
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
            modifier = Modifier.fillMaxSize()
        )

        // Gesture layer over the video surface
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(filePath, hasStartedOnce, isPlaying, chromeVisible) {
                    detectTapGestures(
                        onTap = {
                            if (!hasStartedOnce && !isPlaying) {
                                // Option C: first tap on the paused first frame starts playback immediately.
                                togglePlayPause(showFeedbackGlyph = false)
                            } else {
                                val nextChrome = !chromeVisible
                                onChromeVisibleChange(nextChrome)
                                if (nextChrome) interactionTick++
                            }
                        },
                        onDoubleTap = {
                            performHaptic(HapticFeedbackType.TextHandleMove)
                            togglePlayPause(showFeedbackGlyph = true)
                        },
                        onPress = {
                            var boosted = false
                            val boostJob = scope.launch {
                                delay(360L)
                                if (exoPlayer.isPlaying) {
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
        )

        // Subtle initial play pill ONLY before first playback starts (never stays during playback)
        AnimatedVisibility(
            visible = !hasStartedOnce && !isPlaying,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Surface(
                onClick = { togglePlayPause(showFeedbackGlyph = false) },
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.45f),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
                modifier = Modifier.size(56.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "播放视频",
                        tint = Color.White,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
        }

        // Brief transient Play/Pause pulse on double-tap (fades away in 380ms, never sticky)
        AnimatedVisibility(
            visible = transientGlyph != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.52f),
                modifier = Modifier.size(52.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (transientGlyph == true) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
        }

        // 2.0x long-press boost indicator pill
        AnimatedVisibility(
            visible = isSpeedBoosted,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 64.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = Color.Black.copy(alpha = 0.65f),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FastForward,
                        contentDescription = null,
                        tint = Color(0xFFF59E0B),
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "2.0x 快进中",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Ultra-subtle hairline progress indicator during immersive fullscreen playback
        AnimatedVisibility(
            visible = !chromeVisible && isPlaying && durationMs > 0L,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 4.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(Color.White.copy(alpha = 0.16f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(displayFraction)
                        .height(2.dp)
                        .background(Color.White.copy(alpha = 0.55f))
                )
            }
        }

        // Modern compact video scrubber + control strip (sits cleanly above ViewerScreen's bottom deck)
        AnimatedVisibility(
            visible = chromeVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 148.dp, start = 14.dp, end = 14.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black.copy(alpha = 0.56f))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                // Sleek interactive scrubber bar
                SlimVideoScrubber(
                    fraction = displayFraction,
                    isScrubbing = isScrubbing,
                    onScrubStart = { fraction ->
                        isScrubbing = true
                        scrubFraction = fraction
                        interactionTick++
                    },
                    onScrubChange = { fraction ->
                        scrubFraction = fraction
                        exoPlayer.seekTo((fraction * safeDuration).toLong())
                        interactionTick++
                    },
                    onScrubEnd = {
                        val targetMs = (scrubFraction * safeDuration).toLong()
                        exoPlayer.seekTo(targetMs)
                        positionMs = targetMs
                        isScrubbing = false
                        interactionTick++
                    },
                    onTapSeek = { fraction ->
                        val targetMs = (fraction * safeDuration).toLong()
                        exoPlayer.seekTo(targetMs)
                        positionMs = targetMs
                        interactionTick++
                    }
                )

                Spacer(modifier = Modifier.height(4.dp))

                // Compact control row: Play/Pause + Time  |  Mute + Speed
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.14f))
                                .clickable {
                                    interactionTick++
                                    togglePlayPause(showFeedbackGlyph = false)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (isPlaying) "暂停" else "播放",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        Text(
                            text = "${Formatters.formatDuration(displayPositionMs)} / ${Formatters.formatDuration(durationMs)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 11.5.sp
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        // Speed cycle pill (1x / 1.5x / 2x)
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (playbackSpeed > 1.05f) Color(0xFFF59E0B).copy(alpha = 0.24f)
                                    else Color.White.copy(alpha = 0.12f)
                                )
                                .clickable {
                                    performHaptic(HapticFeedbackType.TextHandleMove)
                                    onCycleSpeed()
                                    interactionTick++
                                }
                                .padding(horizontal = 9.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = formatSpeedLabel(playbackSpeed),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (playbackSpeed > 1.05f) Color(0xFFF59E0B) else Color.White,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        // Mute / Unmute toggle (follows previous video state)
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isMuted) Color(0xFFF59E0B).copy(alpha = 0.22f)
                                    else Color.White.copy(alpha = 0.12f)
                                )
                                .clickable {
                                    performHaptic(HapticFeedbackType.TextHandleMove)
                                    onToggleMute()
                                    interactionTick++
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isMuted) {
                                    Icons.AutoMirrored.Rounded.VolumeOff
                                } else {
                                    Icons.AutoMirrored.Rounded.VolumeUp
                                },
                                contentDescription = if (isMuted) "取消静音" else "静音",
                                tint = if (isMuted) Color(0xFFF59E0B) else Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SlimVideoScrubber(
    fraction: Float,
    isScrubbing: Boolean,
    onScrubStart: (Float) -> Unit,
    onScrubChange: (Float) -> Unit,
    onScrubEnd: () -> Unit,
    onTapSeek: (Float) -> Unit
) {
    var trackWidthPx by remember { mutableFloatStateOf(1f) }
    val trackHeight by animateDpAsState(
        targetValue = if (isScrubbing) 6.dp else 3.dp,
        label = "scrubberHeight"
    )
    val thumbAlpha by animateFloatAsState(
        targetValue = if (isScrubbing) 1f else 0.85f,
        label = "thumbAlpha"
    )
    val thumbSize by animateDpAsState(
        targetValue = if (isScrubbing) 13.dp else 8.dp,
        label = "thumbSize"
    )
    val thumbSizePx = with(LocalDensity.current) { thumbSize.toPx() }
    val clampedFraction = fraction.coerceIn(0f, 1f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(24.dp)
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
        // Inactive track
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(trackHeight)
                .clip(RoundedCornerShape(4.dp))
                .background(Color.White.copy(alpha = 0.24f))
        )

        // Active track
        Box(
            modifier = Modifier
                .fillMaxWidth(clampedFraction)
                .height(trackHeight)
                .clip(RoundedCornerShape(4.dp))
                .background(if (isScrubbing) Color(0xFFF59E0B) else Color.White)
        )

        // Clean thumb dot positioned along track without relayout jitter
        Box(
            modifier = Modifier
                .graphicsLayer {
                    translationX = ((trackWidthPx - thumbSizePx).coerceAtLeast(0f)) * clampedFraction
                }
                .size(thumbSize)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = thumbAlpha))
        )
    }
}

private fun formatSpeedLabel(speed: Float): String = when {
    speed >= 1.9f -> "2x"
    speed >= 1.4f -> "1.5x"
    else -> "1x"
}
