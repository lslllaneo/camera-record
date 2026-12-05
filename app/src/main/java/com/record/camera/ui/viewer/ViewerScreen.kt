package com.record.camera.ui.viewer

import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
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

@Composable
fun ViewerScreen(
    repository: MediaRepository,
    initialMediaId: Long,
    activeFilter: GalleryFilter = GalleryFilter.ALL,
    onBack: () -> Unit
) {
    val allItems by repository.observeAll().collectAsStateWithLifecycle(initialValue = emptyList())
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val colors = MaterialTheme.colorScheme
    val extra = VelumThemeTokens.extra

    var showChrome by remember { mutableStateOf(true) }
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
                .background(colors.background)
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
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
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

    val chromeBg = colors.background
    val topBarGradient = listOf(chromeBg.copy(alpha = 0.94f), chromeBg.copy(alpha = 0.72f), Color.Transparent)
    val bottomDeckGradient = listOf(Color.Transparent, chromeBg.copy(alpha = 0.88f), chromeBg.copy(alpha = 0.98f))

    Scaffold(
        containerColor = chromeBg,
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.padding(bottom = if (showChrome) 142.dp else 16.dp)
            )
        }
    ) { _ ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(chromeBg)
        ) {
            // Main Swipable Pager
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                key = { index -> visibleItems[index].id }
            ) { page ->
                val item = visibleItems[page]
                val isCurrentPage = page == pagerState.currentPage
                if (item.mediaType == MediaType.VIDEO) {
                    VideoPlayerPage(
                        filePath = item.filePath,
                        isActive = isCurrentPage,
                        chromeVisible = showChrome
                    )
                } else {
                    ZoomablePhotoPage(
                        filePath = item.filePath,
                        onSingleTap = { showChrome = !showChrome }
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
                            tint = colors.onBackground
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = Formatters.formatFullDateTime(currentItem.createdAt),
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.onBackground
                        )
                        Text(
                            text = "${pagerState.currentPage + 1}/${visibleItems.size} · ${if (currentItem.mediaType == MediaType.VIDEO) "视频" else "照片"} · ${Formatters.formatFileSize(currentItem.fileSizeBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant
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
                            modifier = Modifier.padding(end = 10.dp)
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
                        .padding(top = 16.dp, bottom = 12.dp)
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
                                            else -> extra.borderSubtle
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

                    Spacer(modifier = Modifier.height(12.dp))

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
                            tint = if (currentItem.isFavorite) extra.accent else colors.onBackground,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                scope.launch { repository.toggleFavorite(currentItem) }
                            }
                        )

                        CullActionButton(
                            icon = Icons.Rounded.Share,
                            label = "分享",
                            tint = colors.onBackground,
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
                                containerColor = if (currentItem.isExported) colors.surfaceVariant else colors.primary,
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
 * Supports:
 * - Pinch-to-zoom directly from 1x (two fingers consume gesture smoothly)
 * - Panning when zoomed > 1x (leaves single-finger horizontal swipe free for HorizontalPager at 1x)
 * - Double-tap to zoom 1x <-> 2.5x
 * - Single-tap to toggle immersive chrome visibility
 */
@Composable
private fun ZoomablePhotoPage(
    filePath: String,
    onSingleTap: () -> Unit
) {
    var scale by remember(filePath) { mutableFloatStateOf(1f) }
    var offset by remember(filePath) { mutableStateOf(Offset.Zero) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(filePath) {
                detectTapGestures(
                    onTap = { onSingleTap() },
                    onDoubleTap = {
                        if (scale > 1.05f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                        }
                    }
                )
            }
            .pointerInput(filePath) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pointerCount = event.changes.count { it.pressed }
                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()

                        if (pointerCount >= 2) {
                            // Two-finger pinch zoom & pan from any zoom level
                            val newScale = (scale * zoomChange).coerceIn(1f, 5f)
                            scale = newScale
                            offset = if (newScale > 1.05f) offset + panChange else Offset.Zero
                            event.changes.forEach { it.consume() }
                        } else if (scale > 1.05f && panChange != Offset.Zero) {
                            // One-finger pan only when zoomed in
                            offset += panChange
                            event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })

                    if (scale <= 1.05f) {
                        scale = 1f
                        offset = Offset.Zero
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        AsyncImage(
            model = File(filePath),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offset.x,
                    translationY = offset.y
                )
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun VideoPlayerPage(
    filePath: String,
    isActive: Boolean,
    chromeVisible: Boolean
) {
    val context = LocalContext.current
    val exoPlayer = remember(filePath) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(File(filePath))))
            prepare()
        }
    }

    LaunchedEffect(isActive) {
        if (!isActive) {
            exoPlayer.pause()
        }
    }

    DisposableEffect(exoPlayer) {
        onDispose {
            exoPlayer.release()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(
                top = if (chromeVisible) 76.dp else 0.dp,
                bottom = if (chromeVisible) 148.dp else 0.dp
            ),
        contentAlignment = Alignment.Center
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = true
                    controllerShowTimeoutMs = 2500
                }
            },
            modifier = Modifier.fillMaxSize()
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
