package com.record.camera.ui.viewer

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.record.camera.data.MediaExporter
import com.record.camera.data.MediaItemEntity
import com.record.camera.data.MediaRepository
import com.record.camera.data.MediaType
import com.record.camera.ui.components.rememberVelumHaptic
import com.record.camera.ui.gallery.GalleryFilter
import com.record.camera.ui.gallery.computeBurstCounts
import com.record.camera.ui.theme.CameraOverlayColors
import com.record.camera.ui.theme.VelumRadius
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
    val loadedItems by repository.observeAll().collectAsStateWithLifecycle(initialValue = null)
    val context = LocalContext.current
    val performHaptic = rememberVelumHaptic()
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val videoControlsBridge = remember { VideoControlsBridge() }

    var showChrome by remember { mutableStateOf(true) }
    var isVideoMuted by rememberSaveable { mutableStateOf(true) }
    var videoPlaybackSpeed by rememberSaveable { mutableFloatStateOf(1f) }
    var pendingDeleteMap by remember { mutableStateOf<Map<Long, MediaItemEntity>>(emptyMap()) }

    // Commit any un-undone deletions when leaving ViewerScreen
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

    val allItems = loadedItems
    if (allItems == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        )
        return
    }

    val burstCounts = remember(allItems) { computeBurstCounts(allItems) }

    val visibleItems = remember(allItems, activeFilter, pendingDeleteMap, burstCounts) {
        activeFilter
            .filter(allItems, burstCounts, alwaysIncludeId = initialMediaId)
            .filterNot { it.id in pendingDeleteMap }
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
    val density = LocalDensity.current

    val currentItem = visibleItems.getOrNull(pagerState.currentPage) ?: visibleItems.first()

    // Always keep chrome visible when switching onto an audio item so scrubber & actions are ready
    LaunchedEffect(currentItem.id) {
        if (currentItem.mediaType == MediaType.AUDIO) {
            showChrome = true
        }
    }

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
        performHaptic(HapticFeedbackType.LongPress)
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

    val topBarGradient = listOf(Color.Black.copy(alpha = 0.78f), Color.Black.copy(alpha = 0.34f), Color.Transparent)
    val bottomDeckGradient = listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f), Color.Black.copy(alpha = 0.94f))
    val chromeFg = Color.White
    val chromeSubtle = Color.White.copy(alpha = 0.72f)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        val halfViewportPx = with(density) { (maxWidth / 2 - 26.dp).roundToPx().coerceAtLeast(0) }

        // Keep active filmstrip thumbnail centered nicely in the strip
        LaunchedEffect(pagerState.currentPage, visibleItems.size, halfViewportPx) {
            if (visibleItems.isNotEmpty()) {
                filmstripState.animateScrollToItem(
                    index = pagerState.currentPage.coerceIn(0, visibleItems.lastIndex),
                    scrollOffset = -halfViewportPx
                )
            }
        }

        // Main Swipable Pager
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            key = { index -> visibleItems.getOrNull(index)?.id ?: index }
        ) { page ->
            val item = visibleItems.getOrNull(page) ?: return@HorizontalPager
            val isCurrentPage = page == pagerState.currentPage
            when (item.mediaType) {
                MediaType.VIDEO -> {
                    if (isCurrentPage) {
                        ModernVideoPlayer(
                            filePath = item.filePath,
                            isActive = true,
                            chromeVisible = showChrome,
                            isMuted = isVideoMuted,
                            playbackSpeed = videoPlaybackSpeed,
                            controlsBridge = videoControlsBridge,
                            onChromeVisibleChange = { showChrome = it },
                            onSwipeDownDismiss = onBack
                        )
                    } else {
                        VideoPagePreview(filePath = item.filePath)
                    }
                }

                MediaType.AUDIO -> {
                    if (isCurrentPage) {
                        ModernAudioPlayer(
                            item = item,
                            isActive = true,
                            playbackSpeed = videoPlaybackSpeed,
                            controlsBridge = videoControlsBridge,
                            onSwipeDownDismiss = onBack,
                            onSwipeUpDiscard = { discardCurrentWithUndo(item) }
                        )
                    } else {
                        AudioPagePreview(item = item)
                    }
                }

                MediaType.PHOTO -> {
                    ZoomablePhotoPage(
                        filePath = item.filePath,
                        onSingleTap = { showChrome = !showChrome },
                        onSwipeDownDismiss = onBack,
                        onSwipeUpDiscard = { discardCurrentWithUndo(item) }
                    )
                }
            }
        }

        // Top Info Overlay
        AnimatedVisibility(
            visible = showChrome,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(160)),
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
                    val mediaTypeLabel = when (currentItem.mediaType) {
                        MediaType.VIDEO -> "视频"
                        MediaType.AUDIO -> "录音"
                        MediaType.PHOTO -> "照片"
                    }
                    Text(
                        text = "${pagerState.currentPage + 1}/${visibleItems.size} · $mediaTypeLabel · ${Formatters.formatFileSize(currentItem.fileSizeBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = chromeSubtle
                    )
                }

                if (burstPositionLabel != null) {
                    Surface(
                        shape = RoundedCornerShape(VelumRadius.Pill),
                        color = CameraOverlayColors.AmberSoft,
                        border = BorderStroke(1.dp, CameraOverlayColors.Amber.copy(alpha = 0.5f)),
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
                                tint = CameraOverlayColors.Amber,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = burstPositionLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = CameraOverlayColors.Amber
                            )
                        }
                    }
                }

                if (currentItem.isExported) {
                    Surface(
                        shape = RoundedCornerShape(VelumRadius.Pill),
                        color = CameraOverlayColors.Emerald.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, CameraOverlayColors.Emerald.copy(alpha = 0.5f)),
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
                                tint = CameraOverlayColors.Emerald,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "已导出",
                                style = MaterialTheme.typography.labelSmall,
                                color = CameraOverlayColors.Emerald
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

        // Unified Bottom Stack: Snackbar + (optional Video Bar) + Filmstrip + Quick-Cull Deck
        // Guaranteed zero overlap on all screen sizes & font scales!
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
            )

            AnimatedVisibility(
                visible = showChrome,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(160))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(colors = bottomDeckGradient))
                        .padding(top = 12.dp, bottom = 10.dp)
                ) {
                    // Video & Audio share the frameless modern scrubber above the media filmstrip
                    if (currentItem.mediaType == MediaType.VIDEO || currentItem.mediaType == MediaType.AUDIO) {
                        ModernVideoControlBar(
                            bridge = videoControlsBridge,
                            isMuted = if (currentItem.mediaType == MediaType.VIDEO) isVideoMuted else false,
                            playbackSpeed = videoPlaybackSpeed,
                            showMuteToggle = currentItem.mediaType == MediaType.VIDEO,
                            onToggleMute = { isVideoMuted = !isVideoMuted },
                            onCycleSpeed = {
                                videoPlaybackSpeed = when {
                                    videoPlaybackSpeed < 1.25f -> 1.5f
                                    videoPlaybackSpeed < 1.75f -> 2.0f
                                    else -> 1.0f
                                }
                            }
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                    }

                    // Centered Filmstrip Thumbnail Scroller (always visible for quick photo/video switching)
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
                                    .size(width = if (isCurrent) 50.dp else 42.dp, height = 46.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .border(
                                        width = when {
                                            isCurrent -> 2.dp
                                            isSameBurst -> 1.2.dp
                                            else -> 0.5.dp
                                        },
                                        color = when {
                                            isCurrent -> CameraOverlayColors.Amber
                                            isSameBurst -> CameraOverlayColors.Amber.copy(alpha = 0.45f)
                                            else -> Color.White.copy(alpha = 0.22f)
                                        },
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                    .clickable {
                                        scope.launch { pagerState.animateScrollToPage(index) }
                                    }
                            ) {
                                if (thumb.mediaType == MediaType.AUDIO) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(CameraOverlayColors.SurfaceElevated),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.GraphicEq,
                                            contentDescription = null,
                                            tint = CameraOverlayColors.Amber,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                } else {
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
                                                .size(16.dp)
                                        )
                                    }
                                }
                                if (thumb.isFavorite) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .padding(3.dp)
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(CameraOverlayColors.Amber)
                                    )
                                }
                                if (thumb.isExported) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(3.dp)
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(CameraOverlayColors.Emerald)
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
                            tint = CameraOverlayColors.Crimson,
                            onClick = { discardCurrentWithUndo(currentItem) }
                        )

                        CullActionButton(
                            icon = if (currentItem.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                            label = if (currentItem.isFavorite) "已标星" else "标星",
                            tint = if (currentItem.isFavorite) CameraOverlayColors.Amber else chromeFg,
                            onClick = {
                                performHaptic(HapticFeedbackType.TextHandleMove)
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
                                        if (currentItem.mediaType == MediaType.AUDIO) {
                                            "已导出至系统录音 (${MediaExporter.audioExportRelativePath()})"
                                        } else {
                                            "已导出至系统相册 (DCIM/Velum)"
                                        }
                                    } else {
                                        "导出失败，请重试"
                                    }
                                    snackbarHostState.showSnackbar(msg)
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (currentItem.isExported) Color.White.copy(alpha = 0.14f) else CameraOverlayColors.Amber,
                                contentColor = if (currentItem.isExported) CameraOverlayColors.Emerald else CameraOverlayColors.Obsidian
                            ),
                            shape = RoundedCornerShape(VelumRadius.Pill),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
                        ) {
                            Icon(
                                imageVector = if (currentItem.isExported) Icons.Rounded.CheckCircle else Icons.Rounded.FileUpload,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = when {
                                    currentItem.isExported -> "再次导出"
                                    currentItem.mediaType == MediaType.AUDIO -> "导出录音"
                                    else -> "导出相册"
                                },
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoPagePreview(filePath: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        AsyncImage(
            model = File(filePath),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize()
        )
        Surface(
            shape = CircleShape,
            color = Color.Black.copy(alpha = 0.50f),
            border = BorderStroke(1.25.dp, Color.White.copy(alpha = 0.34f)),
            modifier = Modifier.size(72.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(38.dp)
                )
            }
        }
    }
}

@Composable
private fun CullActionButton(
    icon: ImageVector,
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
