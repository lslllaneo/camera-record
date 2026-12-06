package com.record.camera.ui.gallery

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BurstMode
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.record.camera.VelumApplication
import com.record.camera.data.MediaItemEntity
import com.record.camera.data.MediaRepository
import com.record.camera.data.MediaType
import com.record.camera.ui.components.VelumConfirmSheet
import com.record.camera.ui.theme.VelumMotion
import com.record.camera.ui.theme.VelumRadius
import com.record.camera.ui.theme.VelumThemeTokens
import com.record.camera.util.Formatters
import com.record.camera.util.MediaShareHelper
import kotlinx.coroutines.launch
import java.io.File

enum class GalleryFilter(val label: String) {
    ALL("全部"),
    UNEXPORTED("未导出"),
    FAVORITES("已标星"),
    BURSTS("连拍"),
    VIDEOS("视频")
}

private data class GalleryGridEntry(
    val key: String,
    val cover: MediaItemEntity,
    val items: List<MediaItemEntity>,
    val burstGroupId: String?
) {
    val isStack: Boolean get() = burstGroupId != null && items.size >= 2
    val ids: Set<Long> get() = items.mapTo(LinkedHashSet()) { it.id }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen(
    repository: MediaRepository,
    onBack: () -> Unit,
    onOpenViewer: (Long, GalleryFilter) -> Unit
) {
    val allItems by repository.observeAll().collectAsStateWithLifecycle(initialValue = emptyList())
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val hapticsEnabled = remember(context) {
        (context.applicationContext as? VelumApplication)?.appSettings
    }?.state?.collectAsStateWithLifecycle()?.value?.hapticsEnabled == true

    fun performHaptic(type: HapticFeedbackType) {
        if (hapticsEnabled) haptic.performHapticFeedback(type)
    }

    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val colors = MaterialTheme.colorScheme
    val extra = VelumThemeTokens.extra

    var activeFilter by rememberSaveable { mutableStateOf(GalleryFilter.ALL) }
    var activeBurstGroupId by rememberSaveable { mutableStateOf<String?>(null) }
    var gridColumns by rememberSaveable { mutableIntStateOf(3) }
    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(emptySet<Long>()) }
    var showOverflowMenu by remember { mutableStateOf(false) }

    var exportTargets by remember { mutableStateOf<List<MediaItemEntity>?>(null) }
    var deleteAfterExport by remember { mutableStateOf(false) }
    var isExporting by remember { mutableStateOf(false) }
    var exportCompleted by remember { mutableIntStateOf(0) }
    var exportTotal by remember { mutableIntStateOf(0) }

    var showDeleteSheet by remember { mutableStateOf(false) }
    var showClearExportedSheet by remember { mutableStateOf(false) }

    fun exitSelectionMode() {
        isSelectionMode = false
        selectedIds = emptySet()
    }

    // Intercept system back cleanly: exit selection mode first, then burst stack, then gallery
    BackHandler(enabled = isSelectionMode || activeBurstGroupId != null) {
        when {
            isSelectionMode -> exitSelectionMode()
            activeBurstGroupId != null -> activeBurstGroupId = null
        }
    }

    val burstCounts = remember(allItems) {
        allItems.mapNotNull { it.burstGroupId }.groupingBy { it }.eachCount()
    }

    val filteredItems = remember(allItems, activeFilter, activeBurstGroupId, burstCounts) {
        val groupFilter = activeBurstGroupId
        if (groupFilter != null) {
            allItems.filter { it.burstGroupId == groupFilter }
        } else {
            when (activeFilter) {
                GalleryFilter.ALL -> allItems
                GalleryFilter.UNEXPORTED -> allItems.filter { !it.isExported }
                GalleryFilter.FAVORITES -> allItems.filter { it.isFavorite }
                GalleryFilter.BURSTS -> allItems.filter {
                    val gid = it.burstGroupId
                    gid != null && (burstCounts[gid] ?: 0) >= 2
                }
                GalleryFilter.VIDEOS -> allItems.filter { it.mediaType == MediaType.VIDEO }
            }
        }
    }

    // Auto-exit burst group detail if all items inside it were deleted
    LaunchedEffect(activeBurstGroupId, filteredItems.size) {
        if (activeBurstGroupId != null && filteredItems.isEmpty()) {
            activeBurstGroupId = null
        }
    }

    // Build date-grouped entries with automatic Burst Stacking (unless already drilled into a burst group)
    val groupedEntriesByDate = remember(filteredItems, activeBurstGroupId) {
        val groupedByDate = filteredItems.groupBy { Formatters.formatDateHeader(it.createdAt) }
        groupedByDate.mapValues { (_, dayItems) ->
            if (activeBurstGroupId != null) {
                dayItems.map { item ->
                    GalleryGridEntry(
                        key = "item_${item.id}",
                        cover = item,
                        items = listOf(item),
                        burstGroupId = null
                    )
                }
            } else {
                val seenBurstGroups = HashSet<String>()
                val dayBursts = dayItems.mapNotNull { it.burstGroupId }.groupBy { it }
                val entries = mutableListOf<GalleryGridEntry>()
                for (item in dayItems) {
                    val gid = item.burstGroupId
                    if (gid != null && (dayBursts[gid]?.size ?: 0) >= 2) {
                        if (seenBurstGroups.add(gid)) {
                            val groupMembers = dayItems.filter { it.burstGroupId == gid }
                            val cover = groupMembers.firstOrNull { it.isFavorite } ?: groupMembers.first()
                            entries.add(
                                GalleryGridEntry(
                                    key = "stack_$gid",
                                    cover = cover,
                                    items = groupMembers,
                                    burstGroupId = gid
                                )
                            )
                        }
                    } else {
                        entries.add(
                            GalleryGridEntry(
                                key = "item_${item.id}",
                                cover = item,
                                items = listOf(item),
                                burstGroupId = null
                            )
                        )
                    }
                }
                entries
            }
        }
    }

    // Flat ordered list of visible entries for smooth range drag-selection
    val flatEntries = remember(groupedEntriesByDate) {
        groupedEntriesByDate.values.flatten()
    }
    val entryIndexByKey = remember(flatEntries) {
        flatEntries.mapIndexed { idx, entry -> entry.key to idx }.toMap()
    }

    val totalBytes = remember(allItems) { allItems.sumOf { it.fileSizeBytes } }
    val exportedCount = remember(allItems) { allItems.count { it.isExported } }
    val unexportedFavorites = remember(allItems) { allItems.filter { it.isFavorite && !it.isExported } }

    fun toggleEntrySelection(entry: GalleryGridEntry) {
        val entryIds = entry.ids
        val allSelected = selectedIds.containsAll(entryIds)
        selectedIds = if (allSelected) {
            val remaining = selectedIds - entryIds
            if (remaining.isEmpty()) isSelectionMode = false
            remaining
        } else {
            isSelectionMode = true
            selectedIds + entryIds
        }
    }

    fun toggleDaySelection(entries: List<GalleryGridEntry>) {
        val dayIds = entries.flatMap { it.items }.mapTo(LinkedHashSet()) { it.id }
        isSelectionMode = true
        selectedIds = if (selectedIds.containsAll(dayIds)) {
            val remaining = selectedIds - dayIds
            if (remaining.isEmpty()) isSelectionMode = false
            remaining
        } else {
            selectedIds + dayIds
        }
    }

    val gridState = rememberLazyGridState()
    val flatEntriesRef by rememberUpdatedState(flatEntries)
    val entryIndexMapRef by rememberUpdatedState(entryIndexByKey)
    val selectedIdsRef by rememberUpdatedState(selectedIds)
    val isSelectionModeRef by rememberUpdatedState(isSelectionMode)

    Scaffold(
        containerColor = colors.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.background,
                    titleContentColor = colors.onBackground
                ),
                navigationIcon = {
                    IconButton(onClick = {
                        when {
                            isSelectionMode -> exitSelectionMode()
                            activeBurstGroupId != null -> activeBurstGroupId = null
                            else -> onBack()
                        }
                    }) {
                        Icon(
                            imageVector = if (isSelectionMode) Icons.Rounded.Close else Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "返回",
                            tint = colors.onBackground
                        )
                    }
                },
                title = {
                    when {
                        isSelectionMode -> {
                            Text(
                                text = "已选 ${selectedIds.size} 项",
                                style = MaterialTheme.typography.titleLarge
                            )
                        }

                        activeBurstGroupId != null -> {
                            Column {
                                Text(
                                    text = "连拍组",
                                    style = MaterialTheme.typography.titleLarge
                                )
                                Text(
                                    text = "${filteredItems.size} 张 · 长按拖动可批量勾选",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant
                                )
                            }
                        }

                        else -> {
                            Column {
                                Text(
                                    text = "私有暗房",
                                    style = MaterialTheme.typography.titleLarge
                                )
                                Text(
                                    text = "${allItems.size} 项 · ${Formatters.formatFileSize(totalBytes)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant
                                )
                            }
                        }
                    }
                },
                actions = {
                    if (isSelectionMode) {
                        val visibleIds = remember(filteredItems) { filteredItems.mapTo(LinkedHashSet()) { it.id } }
                        val allVisibleSelected = visibleIds.isNotEmpty() && selectedIds.containsAll(visibleIds)
                        TextButton(onClick = {
                            selectedIds = if (allVisibleSelected) emptySet() else visibleIds
                        }) {
                            Text(
                                text = if (allVisibleSelected) "取消全选" else "全选",
                                color = colors.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    } else {
                        if (filteredItems.isNotEmpty()) {
                            TextButton(onClick = { isSelectionMode = true }) {
                                Text("多选", color = colors.primary, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        Box {
                            IconButton(onClick = { showOverflowMenu = true }) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = "更多操作",
                                    tint = colors.onSurfaceVariant
                                )
                            }
                            DropdownMenu(
                                expanded = showOverflowMenu,
                                onDismissRequest = { showOverflowMenu = false },
                                containerColor = colors.surface
                            ) {
                                DropdownMenuItem(
                                    leadingIcon = {
                                        Icon(
                                            Icons.Rounded.GridView,
                                            contentDescription = null,
                                            tint = colors.onSurfaceVariant
                                        )
                                    },
                                    text = {
                                        Text(
                                            text = "切换列数（当前 ${gridColumns} 列）",
                                            color = colors.onSurface
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        gridColumns = when (gridColumns) {
                                            2 -> 3
                                            3 -> 4
                                            else -> 2
                                        }
                                    }
                                )
                                if (unexportedFavorites.isNotEmpty()) {
                                    DropdownMenuItem(
                                        leadingIcon = {
                                            Icon(
                                                Icons.Rounded.Star,
                                                contentDescription = null,
                                                tint = extra.accent
                                            )
                                        },
                                        text = {
                                            Text(
                                                text = "导出未导出标星 (${unexportedFavorites.size})",
                                                color = colors.onSurface
                                            )
                                        },
                                        onClick = {
                                            showOverflowMenu = false
                                            exportTargets = unexportedFavorites
                                        }
                                    )
                                }
                                if (exportedCount > 0) {
                                    DropdownMenuItem(
                                        leadingIcon = {
                                            Icon(
                                                Icons.Rounded.CleaningServices,
                                                contentDescription = null,
                                                tint = extra.crimson
                                            )
                                        },
                                        text = {
                                            Text(
                                                text = "清理已导出原片 ($exportedCount)",
                                                color = colors.onSurface
                                            )
                                        },
                                        onClick = {
                                            showOverflowMenu = false
                                            showClearExportedSheet = true
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Filter Chips Bar (hidden when inside an expanded Burst Group)
                if (activeBurstGroupId == null) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        items(GalleryFilter.entries) { filter ->
                            val selected = activeFilter == filter
                            val count = when (filter) {
                                GalleryFilter.ALL -> allItems.size
                                GalleryFilter.UNEXPORTED -> allItems.count { !it.isExported }
                                GalleryFilter.FAVORITES -> allItems.count { it.isFavorite }
                                GalleryFilter.BURSTS -> allItems.count {
                                    val gid = it.burstGroupId
                                    gid != null && (burstCounts[gid] ?: 0) >= 2
                                }
                                GalleryFilter.VIDEOS -> allItems.count { it.mediaType == MediaType.VIDEO }
                            }
                            FilterChip(
                                selected = selected,
                                onClick = { activeFilter = filter },
                                shape = RoundedCornerShape(VelumRadius.Chip),
                                label = {
                                    Text(
                                        text = if (count > 0 && filter != GalleryFilter.ALL) {
                                            "${filter.label} $count"
                                        } else {
                                            filter.label
                                        },
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = colors.surface,
                                    labelColor = colors.onSurfaceVariant,
                                    selectedContainerColor = extra.accentSoft,
                                    selectedLabelColor = extra.accent
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = extra.borderSubtle,
                                    selectedBorderColor = extra.accent
                                )
                            )
                        }

                        // Compact inline shortcut pill for unexported starred photos (replaces bulky banner)
                        if (unexportedFavorites.isNotEmpty() && !isSelectionMode) {
                            item(key = "quick_export_starred") {
                                Surface(
                                    onClick = { exportTargets = unexportedFavorites },
                                    shape = RoundedCornerShape(VelumRadius.Chip),
                                    color = extra.accentSoft,
                                    border = BorderStroke(1.dp, extra.accent.copy(alpha = 0.45f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Star,
                                            contentDescription = null,
                                            tint = extra.accent,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = "导出标星 ${unexportedFavorites.size}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = extra.accent,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (flatEntries.isEmpty()) {
                    EmptyVaultPlaceholder(
                        filter = activeFilter,
                        onBackToCamera = {
                            if (activeBurstGroupId != null) {
                                activeBurstGroupId = null
                            } else {
                                onBack()
                            }
                        }
                    )
                } else {
                    // Pinch-to-resize columns + Long-press drag-to-select across tiles
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Fixed(gridColumns),
                        contentPadding = PaddingValues(
                            start = 8.dp,
                            end = 8.dp,
                            top = 4.dp,
                            bottom = if (isSelectionMode) 116.dp else 28.dp
                        ),
                        horizontalArrangement = Arrangement.spacedBy(if (gridColumns == 2) 6.dp else 4.dp),
                        verticalArrangement = Arrangement.spacedBy(if (gridColumns == 2) 6.dp else 4.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            // Two-finger pinch changes grid density (2 <-> 3 <-> 4 columns)
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false)
                                    var zoomAccum = 1f
                                    var handledPinch = false
                                    do {
                                        val event = awaitPointerEvent()
                                        if (event.changes.count { it.pressed } >= 2) {
                                            val z = event.calculateZoom()
                                            zoomAccum *= z
                                            if (!handledPinch) {
                                                if (zoomAccum > 1.24f && gridColumns > 2) {
                                                    gridColumns = (gridColumns - 1).coerceAtLeast(2)
                                                    performHaptic(HapticFeedbackType.TextHandleMove)
                                                    handledPinch = true
                                                } else if (zoomAccum < 0.78f && gridColumns < 4) {
                                                    gridColumns = (gridColumns + 1).coerceAtMost(4)
                                                    performHaptic(HapticFeedbackType.TextHandleMove)
                                                    handledPinch = true
                                                }
                                            }
                                            event.changes.forEach { it.consume() }
                                        }
                                    } while (event.changes.any { it.pressed })
                                }
                            }
                            // Long-press and drag across grid tiles to range-select smoothly
                            .pointerInput(Unit) {
                                var anchorIndex = -1
                                var baseSelection = emptySet<Long>()
                                var targetSelect = true

                                fun findEntryIndexAt(x: Float, y: Float): Int {
                                    val hit = gridState.layoutInfo.visibleItemsInfo.firstOrNull { info ->
                                        val left = info.offset.x.toFloat()
                                        val top = info.offset.y.toFloat()
                                        val right = left + info.size.width
                                        val bottom = top + info.size.height
                                        x in left..right && y in top..bottom
                                    } ?: return -1
                                    return entryIndexMapRef[hit.key.toString()] ?: -1
                                }

                                detectDragGesturesAfterLongPress(
                                    onDragStart = { offset ->
                                        val idx = findEntryIndexAt(offset.x, offset.y)
                                        if (idx >= 0) {
                                            val entry = flatEntriesRef.getOrNull(idx) ?: return@detectDragGesturesAfterLongPress
                                            anchorIndex = idx
                                            baseSelection = if (isSelectionModeRef) selectedIdsRef else emptySet()
                                            targetSelect = !baseSelection.containsAll(entry.ids)
                                            isSelectionMode = true
                                            selectedIds = if (targetSelect) {
                                                baseSelection + entry.ids
                                            } else {
                                                baseSelection - entry.ids
                                            }
                                            performHaptic(HapticFeedbackType.LongPress)
                                        }
                                    },
                                    onDrag = { change, _ ->
                                        if (anchorIndex < 0) return@detectDragGesturesAfterLongPress
                                        change.consume()
                                        val idx = findEntryIndexAt(change.position.x, change.position.y)
                                        if (idx >= 0) {
                                            val lo = minOf(anchorIndex, idx)
                                            val hi = maxOf(anchorIndex, idx)
                                            val rangeIds = flatEntriesRef
                                                .subList(lo, (hi + 1).coerceAtMost(flatEntriesRef.size))
                                                .flatMap { it.items }
                                                .mapTo(LinkedHashSet()) { it.id }
                                            selectedIds = if (targetSelect) {
                                                baseSelection + rangeIds
                                            } else {
                                                baseSelection - rangeIds
                                            }
                                        }
                                    },
                                    onDragEnd = {
                                        anchorIndex = -1
                                        if (selectedIds.isEmpty()) isSelectionMode = false
                                    },
                                    onDragCancel = {
                                        anchorIndex = -1
                                        if (selectedIds.isEmpty()) isSelectionMode = false
                                    }
                                )
                            }
                    ) {
                        groupedEntriesByDate.forEach { (dateLabel, entries) ->
                            val dayItemCount = entries.sumOf { it.items.size }
                            val allDaySelected = isSelectionMode &&
                                entries.all { entry -> selectedIds.containsAll(entry.ids) }

                            item(span = { GridItemSpan(gridColumns) }, key = "header_$dateLabel") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 8.dp, end = 4.dp, top = 12.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "$dateLabel · ${dayItemCount}项",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = colors.onBackground
                                    )
                                    if (isSelectionMode) {
                                        TextButton(
                                            onClick = { toggleDaySelection(entries) },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = if (allDaySelected) "取消当天" else "选择当天",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = if (allDaySelected) colors.onSurfaceVariant else colors.primary
                                            )
                                        }
                                    }
                                }
                            }

                            items(items = entries, key = { it.key }) { entry ->
                                val isSelected = selectedIds.containsAll(entry.ids)
                                val anyFavorited = entry.items.any { it.isFavorite }
                                val allExported = entry.items.all { it.isExported }

                                MediaGridTile(
                                    entry = entry,
                                    anyFavorited = anyFavorited,
                                    allExported = allExported,
                                    isSelectionMode = isSelectionMode,
                                    isSelected = isSelected,
                                    onClick = {
                                        if (isSelectionMode) {
                                            toggleEntrySelection(entry)
                                        } else if (entry.isStack) {
                                            activeBurstGroupId = entry.burstGroupId
                                        } else {
                                            onOpenViewer(entry.cover.id, activeFilter)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // Floating Capsule Action Bar for Multi-Selection (Delete | Favorite | Share | Export)
            AnimatedVisibility(
                visible = isSelectionMode && selectedIds.isNotEmpty(),
                enter = slideInVertically(VelumMotion.snappySpring()) { it },
                exit = slideOutVertically(VelumMotion.snappySpring()) { it },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                val selectedItems = remember(allItems, selectedIds) {
                    allItems.filter { it.id in selectedIds }
                }
                val allSelectedFavorited = selectedItems.isNotEmpty() && selectedItems.all { it.isFavorite }

                Surface(
                    shape = RoundedCornerShape(VelumRadius.Sheet),
                    color = colors.surface,
                    shadowElevation = 14.dp,
                    border = BorderStroke(0.75.dp, extra.borderSubtle)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { showDeleteSheet = true },
                                enabled = !isExporting
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "删除选中项",
                                    tint = extra.crimson
                                )
                            }
                            IconButton(
                                onClick = {
                                    val ids = selectedIds.toList()
                                    val targetFav = !allSelectedFavorited
                                    scope.launch {
                                        repository.setFavorites(ids, targetFav)
                                        snackbarHostState.showSnackbar(
                                            if (targetFav) "已标星 ${ids.size} 项" else "已取消 ${ids.size} 项标星"
                                        )
                                    }
                                },
                                enabled = !isExporting
                            ) {
                                Icon(
                                    imageVector = if (allSelectedFavorited) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                                    contentDescription = "批量标星",
                                    tint = extra.accent
                                )
                            }
                            IconButton(
                                onClick = { MediaShareHelper.shareItems(context, selectedItems) },
                                enabled = !isExporting
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Share,
                                    contentDescription = "批量分享",
                                    tint = colors.onSurface
                                )
                            }
                        }

                        Button(
                            onClick = { exportTargets = selectedItems },
                            enabled = !isExporting,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.primary,
                                contentColor = colors.onPrimary
                            ),
                            shape = RoundedCornerShape(VelumRadius.Pill),
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FileUpload,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "导出 (${selectedIds.size})",
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }

    // Export BottomSheet with Live Progress Bar
    val pendingExport = exportTargets
    if (pendingExport != null) {
        VelumConfirmSheet(
            title = if (isExporting) "正在导出到相册" else "导出到系统相册",
            description = "将 ${pendingExport.size} 项作品导出至系统相册（DCIM/Velum），导出后系统相册即可识别。",
            confirmLabel = "确认导出 (${pendingExport.size})",
            icon = Icons.Rounded.FileUpload,
            checkboxLabel = "导出后从私有暗房删除原片",
            checkboxChecked = deleteAfterExport,
            onCheckboxChange = { deleteAfterExport = it },
            isBusy = isExporting,
            progressText = if (exportTotal > 0) "已完成 $exportCompleted / $exportTotal" else null,
            progressFraction = if (exportTotal > 0) exportCompleted.toFloat() / exportTotal.toFloat() else null,
            onDismiss = { if (!isExporting) exportTargets = null },
            onConfirm = {
                isExporting = true
                exportCompleted = 0
                exportTotal = pendingExport.size
                scope.launch {
                    val result = repository.exportItems(
                        items = pendingExport,
                        deleteAfterExport = deleteAfterExport,
                        onProgress = { done, total ->
                            exportCompleted = done
                            exportTotal = total
                        }
                    )
                    isExporting = false
                    exportTargets = null
                    exitSelectionMode()
                    val msg = if (result.failed == 0) {
                        "已成功导出 ${result.succeeded} 项至系统相册"
                    } else {
                        "成功 ${result.succeeded} 项，失败 ${result.failed} 项"
                    }
                    snackbarHostState.showSnackbar(msg)
                }
            }
        )
    }

    // Delete Confirmation Sheet
    if (showDeleteSheet) {
        VelumConfirmSheet(
            title = "永久删除 ${selectedIds.size} 项？",
            description = "将从私有暗房永久删除这些原片，已导出到系统相册的副本不受影响。",
            confirmLabel = "确认删除",
            icon = Icons.Rounded.DeleteOutline,
            isDestructive = true,
            onDismiss = { showDeleteSheet = false },
            onConfirm = {
                val targets = allItems.filter { it.id in selectedIds }
                showDeleteSheet = false
                scope.launch {
                    val count = repository.deleteItems(targets)
                    exitSelectionMode()
                    snackbarHostState.showSnackbar("已删除 $count 项")
                }
            }
        )
    }

    // Clear All Exported Sheet
    if (showClearExportedSheet) {
        VelumConfirmSheet(
            title = "清理已导出的原片？",
            description = "将从私有暗房移除 $exportedCount 项已导出作品以释放存储空间，系统相册中的导出文件会被保留。",
            confirmLabel = "确认清理",
            icon = Icons.Rounded.CleaningServices,
            onDismiss = { showClearExportedSheet = false },
            onConfirm = {
                showClearExportedSheet = false
                scope.launch {
                    val removed = repository.clearExportedItems()
                    snackbarHostState.showSnackbar("已清理 $removed 项已导出原片")
                }
            }
        )
    }
}

@Composable
private fun MediaGridTile(
    entry: GalleryGridEntry,
    anyFavorited: Boolean,
    allExported: Boolean,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val extra = VelumThemeTokens.extra
    val item = entry.cover

    val imageScale by animateFloatAsState(
        targetValue = if (isSelected) 0.89f else 1f,
        animationSpec = VelumMotion.snappySpring(),
        label = "tileScale"
    )

    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(VelumRadius.Thumb))
            .background(colors.surfaceVariant)
            .clickable(onClick = onClick)
    ) {
        AsyncImage(
            model = File(item.filePath),
            contentDescription = item.fileName,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .scale(imageScale)
                .clip(RoundedCornerShape(VelumRadius.Thumb))
        )

        if (isSelected) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .border(2.dp, extra.accent, RoundedCornerShape(VelumRadius.Thumb))
                    .background(extra.accent.copy(alpha = 0.14f))
            )
        }

        // Top-left: crisp minimal favorite star (only when starred)
        if (anyFavorited) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.52f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Star,
                    contentDescription = "已标星",
                    tint = Color(0xFFF59E0B),
                    modifier = Modifier.size(12.dp)
                )
            }
        }

        // Top-right: selection check circle OR subtle exported dot
        if (isSelectionMode) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(if (isSelected) extra.accent else Color.Black.copy(alpha = 0.42f))
                    .border(1.5.dp, if (isSelected) extra.accent else Color.White, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = "已选中",
                        tint = colors.onPrimary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        } else if (allExported) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(7.dp)
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(extra.emerald)
                    .border(1.dp, Color.Black.copy(alpha = 0.45f), CircleShape)
            )
        }

        // Bottom-right: single concise metadata pill (Burst Stack count OR Video Duration)
        when {
            entry.isStack -> {
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp),
                    shape = RoundedCornerShape(6.dp),
                    color = Color.Black.copy(alpha = 0.68f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BurstMode,
                            contentDescription = "连拍组",
                            tint = Color.White,
                            modifier = Modifier.size(11.dp)
                        )
                        Text(
                            text = entry.items.size.toString(),
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            item.mediaType == MediaType.VIDEO -> {
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp),
                    shape = RoundedCornerShape(6.dp),
                    color = Color.Black.copy(alpha = 0.68f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(11.dp)
                        )
                        Text(
                            text = Formatters.formatDuration(item.durationMs),
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyVaultPlaceholder(
    filter: GalleryFilter,
    onBackToCamera: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.PhotoLibrary,
                contentDescription = null,
                tint = colors.onSurfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier.size(52.dp)
            )
            Text(
                text = when (filter) {
                    GalleryFilter.ALL -> "私有暗房空空如也"
                    GalleryFilter.UNEXPORTED -> "没有未导出的作品"
                    GalleryFilter.FAVORITES -> "还没有标星的精选作品"
                    GalleryFilter.BURSTS -> "还没有连拍作品"
                    GalleryFilter.VIDEOS -> "还没有录制的视频"
                },
                style = MaterialTheme.typography.titleMedium,
                color = colors.onBackground
            )
            if (filter == GalleryFilter.ALL || filter == GalleryFilter.BURSTS) {
                Text(
                    text = if (filter == GalleryFilter.BURSTS) {
                        "在拍照模式下长按快门即可高速连拍，连拍的照片会自动堆叠归类。"
                    } else {
                        "拍完的照片和视频会先安静地躺在这里，挑出最满意的再导出到系统相册。"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                Button(
                    onClick = onBackToCamera,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary,
                        contentColor = colors.onPrimary
                    ),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text("去拍摄", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
