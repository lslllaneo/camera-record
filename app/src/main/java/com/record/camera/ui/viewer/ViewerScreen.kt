package com.record.camera.ui.viewer

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.BurstMode
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.record.camera.VelumApplication
import com.record.camera.data.MediaItemEntity
import com.record.camera.data.MediaRepository
import com.record.camera.data.MediaType
import com.record.camera.ui.gallery.GalleryFilter
import com.record.camera.ui.theme.VelumThemeTokens
import com.record.camera.util.Formatters
import com.record.camera.util.MediaShareHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.abs

@Composable
fun ViewerScreen(
    repository: MediaRepository,
    initialMediaId: Long,
    activeFilter: GalleryFilter = GalleryFilter.ALL,
    onBack: () -> Unit
) {
    val loadedItems by repository.observeAll().collectAsStateWithLifecycle(initialValue = null)
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val hapticsEnabled = remember(context) {
        (context.applicationContext as? VelumApplication)?.appSettings
    }?.state?.collectAsStateWithLifecycle()?.value?.hapticsEnabled == true
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val colors = MaterialTheme.colorScheme
    val extra = VelumThemeTokens.extra

    var showChrome by remember { mutableStateOf(true) }
    // Video playback preferences persist across swipes in the same viewing session.
    // Defaults to muted on first play (Option C).
    var isVideoMuted by rememberSaveable { mutableStateOf(true) }
    var videoPlaybackSpeed by rememberSaveable { mutableFloatStateOf(1f) }

    // Pending-delete items for zero-popup instant culling with Undo!
    var pendingDeleteMap by remember { mutableStateOf<Map<Long, MediaItemEntity>>(emptyMap()) }

    // Commit any un-undone deletions if user leaves ViewerScreen
    DisposableEffect(Unit) {
        onDispose {
            val leftovers = pendingDeleteMap.values.toList()
            if (leftovers.isNotEmpty()) {
                CoroutineScope(Dispatchers.IO).launch {
                    repository.deleteItems(leftovers)
                }
            }
        }
    }

    // Wait for Room's initial emission before deciding the list is empty;
    // otherwise frame 1 sees emptyList() and immediately pops back to GalleryScreen.
    val allItems = loadedItems
    if (allItems == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        )
        return
    }

    val burstCounts = remember(allItems) {
        allItems.mapNotNull { it.burstGroupId }.groupingBy { it }.eachCount()
    }

    // Respect the filter from GalleryScreen (and keep initial item visible if its status changed mid-view)
    val visibleItems = remember(allItems, activeFilter, pendingDeleteMap, burstCounts) {
        val base = when (activeFilter) {
            GalleryFilter.ALL -> allItems
            GalleryFilter.UNEXPORTED -> allItems.filter { !it.isExported || it.id == initialMediaId }
            GalleryFilter.FAVORITES -> allItems.filter { it.isFavorite || it.id == initialMediaId }
            GalleryFilter.BURSTS -> allItems.filter {
                val gid = it.burstGroupId
                (gid != null && (burstCounts[gid] ?: 0) >= 2) || it.id == initialMediaId
            }
            GalleryFilter.VIDEOS -> allItems.filter { it.mediaType == MediaType.VIDEO }
        }
        base.filterNot { it.id in pendingDeleteMap }
    }

    if (visibleItems.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        )
        LaunchedEffect(allItems.isNotEmpty(), pendingDeleteMap.isNotEmpty()) {
            if (allItems.isEmpty() || pendingDeleteMap.isEmpty()) {
                onBack()
            }
        }
        // Still allow Undo snackbar if the very last item was just discarded
        Box(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding(),
            contentAlignment = Alignment.BottomCenter
        ) {
            SnackbarHost(hostState = snackbarHostState)
        }
        return
    }

    val initialPage = remember(initialMediaId, visibleItems.isNotEmpty()) {
        visibleItems.indexOfFirst { it.id == initialMediaId }.coerceAtLeast(0)
    }

    val pagerState = rememberPagerState(
        initialPage = initialPage,
        pageCount = { visibleItems.size }
    )
    val filmstripState = rememberLazyListState()

    LaunchedEffect(pagerState.currentPage, visibleItems.size) {
        if (visibleItems.isNotEmpty()) {
            filmstripState.animateScrollToItem(
                index = pagerState.currentPage.coerceIn(0, visibleItems.lastIndex)
            )
        }
    }

    val currentItem = visibleItems.getOrNull(pagerState.currentPage) ?: visibleItems.first()

    val burstPositionLabel = remember(currentItem.id, visibleItems) {
        val gid = currentItem.burstGroupId ?: return@remember null
        val group = visibleItems.filter { it.burstGroupId == gid }.sortedBy { it.createdAt }
        if (group.size < 2) null
        else {
            val pos = group.indexOfFirst { it.id == currentItem.id } + 1
            "连拍 $pos/${group.size}"
        }
    }

    fun discardCurrentWithUndo(target: MediaItemEntity) {
        if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        pendingDeleteMap = pendingDeleteMap + (target.id to target)

        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            val result = snackbarHostState.showSnackbar(
                message = "已丢弃该作品",
                actionLabel = "撤销",
                duration = SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed) {
                pendingDeleteMap = pendingDeleteMap - target.id
            } else {
                if (target.id in pendingDeleteMap) {
                    pendingDeleteMap = pendingDeleteMap - target.id
                    repository.deleteItems(listOf(target))
                }
            }
        }
    }

    val topBarGradient = listOf(Color.Black.copy(alpha = 0.78f), Color.Black.copy(alpha = 0.36f), Color.Transparent)
    val bottomDeckGradient = listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f), Color.Black.copy(alpha = 0.92f))
    val chromeFg = Color.White
    val chromeSubtle = Color.White.copy(alpha = 0.72f)

    Scaffold(
        containerColor = Color.Black,
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.padding(
                    bottom = when {
                        !showChrome -> 20.dp
                        currentItem.mediaType == MediaType.VIDEO -> 216.dp
                        else -> 148.dp
                    }
                )
            )
        }
    ) { _ ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            // Main Swipable Pager
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                key = { index -> visibleItems.getOrNull(index)?.id ?: index }
            ) { page ->
                val item = visibleItems.getOrNull(page) ?: return@HorizontalPager
                val isCurrentPage = page == pagerState.currentPage
                if (item.mediaType == MediaType.VIDEO) {
                    ModernVideoPlayer(
                        filePath = item.filePath,
                        isActive = isCurrentPage,
                        chromeVisible = showChrome,
                        isMuted = isVideoMuted,
                        playbackSpeed = videoPlaybackSpeed,
                        onToggleMute = { isVideoMuted = !isVideoMuted },
                        onCycleSpeed = {
                            videoPlaybackSpeed = when {
                                videoPlaybackSpeed < 1.25f -> 1.5f
                                videoPlaybackSpeed < 1.75f -> 2.0f
                                else -> 1.0f
                            }
                        },
                        onChromeVisibleChange = { showChrome = it }
                    )
                } else {
                    ZoomablePhotoPage(
                        filePath = item.filePath,
                        onSingleTap = { showChrome = !showChrome },
                        onSwipeDownDismiss = onBack
                    )
                }
            }

            // Top Info Overlay (toggles with single tap)
            AnimatedVisibility(
                visible = showChrome,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(colors = topBarGradient))
                        .statusBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "返回",
                            tint = chromeFg
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = Formatters.formatFullDateTime(currentItem.createdAt),
                            style = MaterialTheme.typography.titleMedium,
                            color = chromeFg
                        )
                        Text(
                            text = "${pagerState.currentPage + 1}/${visibleItems.size} · ${if (currentItem.mediaType == MediaType.VIDEO) "视频" else "照片"} · ${Formatters.formatFileSize(currentItem.fileSizeBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = chromeSubtle
                        )
                    }

                    if (burstPositionLabel != null) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = extra.accentSoft,
                            border = androidx.compose.foundation.BorderStroke(1.dp, extra.accent.copy(alpha = 0.5f)),
                            modifier = Modifier.padding(end = 6.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.BurstMode,
                                    contentDescription = null,
                                    tint = extra.accent,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = burstPositionLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = extra.accent
                                )
                            }
                        }
                    }

                    if (currentItem.isExported) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = extra.emerald.copy(alpha = 0.16f),
                            border = androidx.compose.foundation.BorderStroke(1.dp, extra.emerald.copy(alpha = 0.5f)),
                            modifier = Modifier.padding(end = 4.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = extra.emerald,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = "已导出",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = extra.emerald
                                )
                            }
                        }
                    }

                    IconButton(
                        onClick = {
                            val opened = MediaShareHelper.openExternally(context, currentItem)
                            if (!opened) {
                                scope.launch {
                                    snackbarHostState.showSnackbar("未找到可打开此文件的系统应用")
                                }
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = "用系统应用打开",
                            tint = chromeFg
                        )
                    }
                }
            }

            // Bottom Filmstrip + Quick-Cull Action Deck (toggles with single tap)
            AnimatedVisibility(
                visible = showChrome,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(colors = bottomDeckGradient))
                        .navigationBarsPadding()
                        .padding(top = 14.dp, bottom = 10.dp)
                ) {
                    // Filmstrip Thumbnail Scroller
                    LazyRow(
                        state = filmstripState,
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        itemsIndexed(visibleItems, key = { _, item -> item.id }) { index, thumb ->
                            val isCurrent = index == pagerState.currentPage
                            val isSameBurst = currentItem.burstGroupId != null &&
                                thumb.burstGroupId == currentItem.burstGroupId &&
                                !isCurrent
                            Box(
                                modifier = Modifier
                                    .size(width = if (isCurrent) 52.dp else 44.dp, height = 52.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .border(
                                        width = when {
                                            isCurrent -> 2.dp
                                            isSameBurst -> 1.2.dp
                                            else -> 0.5.dp
                                        },
                                        color = when {
                                            isCurrent -> extra.accent
                                            isSameBurst -> extra.accent.copy(alpha = 0.45f)
                                            else -> Color.White.copy(alpha = 0.22f)
                                        },
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                    .clickable {
                                        scope.launch { pagerState.animateScrollToPage(index) }
                                    }
                            ) {
                                AsyncImage(
                                    model = File(thumb.filePath),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                if (thumb.mediaType == MediaType.VIDEO) {
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier
                                            .align(Alignment.Center)
                                            .size(18.dp)
                                    )
                                }
                                if (thumb.isFavorite) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .padding(3.dp)
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xFFF59E0B))
                                    )
                                }
                                if (thumb.isExported) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(3.dp)
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(extra.emerald)
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Quick Cull Actions: Instant Delete (Undo) | Favorite | Share | Export
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        CullActionButton(
                            icon = Icons.Rounded.DeleteOutline,
                            label = "丢弃",
                            tint = extra.crimson,
                            onClick = { discardCurrentWithUndo(currentItem) }
                        )

                        CullActionButton(
                            icon = if (currentItem.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                            label = if (currentItem.isFavorite) "已标星" else "标星",
                            tint = if (currentItem.isFavorite) extra.accent else chromeFg,
                            onClick = {
                                if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                scope.launch { repository.toggleFavorite(currentItem) }
                            }
                        )

                        CullActionButton(
                            icon = Icons.Rounded.Share,
                            label = "分享",
                            tint = chromeFg,
                            onClick = { MediaShareHelper.shareItem(context, currentItem) }
                        )

                        Button(
                            onClick = {
                                scope.launch {
                                    val result = repository.exportItems(listOf(currentItem), deleteAfterExport = false)
                                    val msg = if (result.succeeded > 0) {
                                        "已导出至系统相册 (DCIM/Velum)"
                                    } else {
                                        "导出失败，请重试"
                                    }
                                    snackbarHostState.showSnackbar(msg)
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (currentItem.isExported) Color.White.copy(alpha = 0.14f) else colors.primary,
                                contentColor = if (currentItem.isExported) extra.emerald else colors.onPrimary
                            ),
                            shape = RoundedCornerShape(22.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                        ) {
                            Icon(
                                imageVector = if (currentItem.isExported) Icons.Rounded.CheckCircle else Icons.Rounded.FileUpload,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = if (currentItem.isExported) "再次导出" else "导出相册",
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Smooth zoomable photo page:
 * - Animated double-tap zoom (1x <-> 2.5x) centered towards the tapped position
 * - Two-finger pinch zoom & bounded pan (never pans off into black void)
 * - Single-tap toggles immersive chrome
 * - Gentle downward swipe when unzoomed returns to the vault grid
 */
@Composable
private fun ZoomablePhotoPage(
    filePath: String,
    onSingleTap: () -> Unit,
    onSwipeDownDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val dismissThresholdPx = with(LocalDensity.current) { 110.dp.toPx() }

    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    val scaleAnim = remember(filePath) { Animatable(1f) }
    val offsetXAnim = remember(filePath) { Animatable(0f) }
    val offsetYAnim = remember(filePath) { Animatable(0f) }
    var dismissDragY by remember(filePath) { mutableFloatStateOf(0f) }

    fun clampOffset(x: Float, y: Float, scale: Float): Offset {
        if (scale <= 1.02f || containerSize.width <= 0 || containerSize.height <= 0) {
            return Offset.Zero
        }
        val maxX = (containerSize.width * (scale - 1f)) / 2f
        val maxY = (containerSize.height * (scale - 1f)) / 2f
        return Offset(
            x = x.coerceIn(-maxX, maxX),
            y = y.coerceIn(-maxY, maxY)
        )
    }

    val dismissProgress = (dismissDragY / (dismissThresholdPx * 2f)).coerceIn(0f, 1f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = (1f - dismissProgress * 0.5f).coerceIn(0.4f, 1f)))
            .onSizeChanged { containerSize = it }
            .pointerInput(filePath) {
                detectTapGestures(
                    onTap = { onSingleTap() },
                    onDoubleTap = { tapOffset ->
                        scope.launch {
                            val animSpec = tween<Float>(durationMillis = 220, easing = FastOutSlowInEasing)
                            if (scaleAnim.value > 1.05f) {
                                launch { scaleAnim.animateTo(1f, animSpec) }
                                launch { offsetXAnim.animateTo(0f, animSpec) }
                                launch { offsetYAnim.animateTo(0f, animSpec) }
                            } else {
                                val targetScale = 2.5f
                                val cx = containerSize.width / 2f
                                val cy = containerSize.height / 2f
                                val rawX = (cx - tapOffset.x) * (targetScale - 1f)
                                val rawY = (cy - tapOffset.y) * (targetScale - 1f)
                                val clamped = clampOffset(rawX, rawY, targetScale)
                                launch { scaleAnim.animateTo(targetScale, animSpec) }
                                launch { offsetXAnim.animateTo(clamped.x, animSpec) }
                                launch { offsetYAnim.animateTo(clamped.y, animSpec) }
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
                        val pointerCount = event.changes.count { it.pressed }
                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()

                        if (pointerCount >= 2) {
                            verticalDismissActive = false
                            dismissDragY = 0f
                            val newScale = (scaleAnim.value * zoomChange).coerceIn(1f, 5f)
                            val clamped = clampOffset(
                                offsetXAnim.value + panChange.x,
                                offsetYAnim.value + panChange.y,
                                newScale
                            )
                            scope.launch {
                                scaleAnim.snapTo(newScale)
                                offsetXAnim.snapTo(clamped.x)
                                offsetYAnim.snapTo(clamped.y)
                            }
                            event.changes.forEach { it.consume() }
                        } else if (scaleAnim.value > 1.05f && panChange != Offset.Zero) {
                            val clamped = clampOffset(
                                offsetXAnim.value + panChange.x,
                                offsetYAnim.value + panChange.y,
                                scaleAnim.value
                            )
                            scope.launch {
                                offsetXAnim.snapTo(clamped.x)
                                offsetYAnim.snapTo(clamped.y)
                            }
                            event.changes.forEach { it.consume() }
                        } else if (panChange != Offset.Zero) {
                            totalDx += panChange.x
                            totalDy += panChange.y
                            if (!verticalDismissActive && totalDy > 24f && abs(totalDy) > abs(totalDx) * 1.6f) {
                                verticalDismissActive = true
                            }
                            if (verticalDismissActive) {
                                dismissDragY = (dismissDragY + panChange.y).coerceAtLeast(0f)
                                event.changes.forEach { it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })

                    if (verticalDismissActive) {
                        if (dismissDragY >= dismissThresholdPx) {
                            dismissDragY = 0f
                            onSwipeDownDismiss()
                        } else {
                            dismissDragY = 0f
                        }
                    } else if (scaleAnim.value <= 1.05f) {
                        scope.launch {
                            scaleAnim.snapTo(1f)
                            offsetXAnim.snapTo(0f)
                            offsetYAnim.snapTo(0f)
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        val dismissScale = (1f - dismissProgress * 0.14f).coerceIn(0.86f, 1f)
        AsyncImage(
            model = File(filePath),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(
                    scaleX = scaleAnim.value * dismissScale,
                    scaleY = scaleAnim.value * dismissScale,
                    translationX = offsetXAnim.value,
                    translationY = offsetYAnim.value + dismissDragY
                )
        )
    }
}

@Composable
private fun CullActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(23.dp)
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint
        )
    }
}
