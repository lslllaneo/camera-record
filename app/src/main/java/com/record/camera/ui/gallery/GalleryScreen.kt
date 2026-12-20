package com.record.camera.ui.gallery

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.record.camera.data.MediaExporter
import com.record.camera.data.MediaItemEntity
import com.record.camera.data.MediaRepository
import com.record.camera.ui.components.VelumConfirmSheet
import com.record.camera.ui.components.rememberVelumHaptic
import com.record.camera.ui.theme.VelumThemeTokens
import com.record.camera.util.Formatters
import com.record.camera.util.MediaShareHelper
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen(
    repository: MediaRepository,
    onBack: () -> Unit,
    onOpenViewer: (Long, GalleryFilter) -> Unit
) {
    val allItems by repository.observeAll().collectAsStateWithLifecycle(initialValue = emptyList())
    val context = LocalContext.current
    val performHaptic = rememberVelumHaptic()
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

    BackHandler(enabled = isSelectionMode || activeBurstGroupId != null) {
        when {
            isSelectionMode -> exitSelectionMode()
            activeBurstGroupId != null -> activeBurstGroupId = null
        }
    }

    val burstCounts = remember(allItems) { computeBurstCounts(allItems) }

    val filteredItems = remember(allItems, activeFilter, activeBurstGroupId, burstCounts) {
        val groupFilter = activeBurstGroupId
        if (groupFilter != null) {
            allItems.filter { it.burstGroupId == groupFilter }
        } else {
            activeFilter.filter(allItems, burstCounts)
        }
    }

    LaunchedEffect(activeBurstGroupId, filteredItems.size) {
        if (activeBurstGroupId != null && filteredItems.isEmpty()) {
            activeBurstGroupId = null
        }
    }

    val groupedEntriesByDate = remember(filteredItems, activeBurstGroupId) {
        buildGroupedGalleryEntries(filteredItems, isExpandedBurstView = activeBurstGroupId != null)
    }

    val flatEntries = remember(groupedEntriesByDate) { groupedEntriesByDate.values.flatten() }
    val entryIndexByKey = remember(flatEntries) {
        flatEntries.mapIndexed { idx, entry -> entry.key to idx }.toMap()
    }

    val totalBytes = remember(allItems) { allItems.sumOf { it.fileSizeBytes } }
    val exportedCount = remember(allItems) { allItems.count { it.isExported } }
    val unexportedFavorites = remember(allItems) { allItems.filter { it.isFavorite && !it.isExported } }

    fun toggleEntrySelection(entry: GalleryGridEntry) {
        val entryIds = entry.ids
        selectedIds = if (selectedIds.containsAll(entryIds)) {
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
                        isSelectionMode -> Text(
                            text = "已选 ${selectedIds.size} 项",
                            style = MaterialTheme.typography.titleLarge
                        )

                        activeBurstGroupId != null -> Column {
                            Text(text = "连拍组", style = MaterialTheme.typography.titleLarge)
                            Text(
                                text = "${filteredItems.size} 张 · 长按拖动可批量勾选",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant
                            )
                        }

                        else -> Column {
                            Text(text = "私有暗房", style = MaterialTheme.typography.titleLarge)
                            Text(
                                text = "${allItems.size} 项 · ${Formatters.formatFileSize(totalBytes)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant
                            )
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
                                        Icon(Icons.Rounded.GridView, contentDescription = null, tint = colors.onSurfaceVariant)
                                    },
                                    text = { Text("切换列数（当前 ${gridColumns} 列）", color = colors.onSurface) },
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
                                            Icon(Icons.Rounded.Star, contentDescription = null, tint = extra.accent)
                                        },
                                        text = { Text("导出未导出标星 (${unexportedFavorites.size})", color = colors.onSurface) },
                                        onClick = {
                                            showOverflowMenu = false
                                            exportTargets = unexportedFavorites
                                        }
                                    )
                                }
                                if (exportedCount > 0) {
                                    DropdownMenuItem(
                                        leadingIcon = {
                                            Icon(Icons.Rounded.CleaningServices, contentDescription = null, tint = extra.crimson)
                                        },
                                        text = { Text("清理已导出原片 ($exportedCount)", color = colors.onSurface) },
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
                if (activeBurstGroupId == null) {
                    GalleryFilterBar(
                        allItems = allItems,
                        burstCounts = burstCounts,
                        activeFilter = activeFilter,
                        unexportedFavoritesCount = unexportedFavorites.size,
                        isSelectionMode = isSelectionMode,
                        onSelectFilter = { activeFilter = it },
                        onQuickExportFavorites = { exportTargets = unexportedFavorites }
                    )
                }

                if (flatEntries.isEmpty()) {
                    EmptyVaultPlaceholder(
                        filter = activeFilter,
                        onBackToCamera = {
                            if (activeBurstGroupId != null) activeBurstGroupId = null else onBack()
                        }
                    )
                } else {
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
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false)
                                    var zoomAccum = 1f
                                    var handledPinch = false
                                    do {
                                        val event = awaitPointerEvent()
                                        if (event.changes.count { it.pressed } >= 2) {
                                            zoomAccum *= event.calculateZoom()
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
                            .pointerInput(Unit) {
                                var anchorIndex = -1
                                var baseSelection = emptySet<Long>()
                                var targetSelect = true

                                fun findEntryIndexAt(x: Float, y: Float): Int {
                                    val hit = gridState.layoutInfo.visibleItemsInfo.firstOrNull { info ->
                                        val left = info.offset.x.toFloat()
                                        val top = info.offset.y.toFloat()
                                        x in left..(left + info.size.width) && y in top..(top + info.size.height)
                                    } ?: return -1
                                    return entryIndexMapRef[hit.key.toString()] ?: -1
                                }

                                detectDragGesturesAfterLongPress(
                                    onDragStart = { offset ->
                                        val idx = findEntryIndexAt(offset.x, offset.y)
                                        val entry = flatEntriesRef.getOrNull(idx) ?: return@detectDragGesturesAfterLongPress
                                        anchorIndex = idx
                                        baseSelection = if (isSelectionModeRef) selectedIdsRef else emptySet()
                                        targetSelect = !baseSelection.containsAll(entry.ids)
                                        isSelectionMode = true
                                        selectedIds = if (targetSelect) baseSelection + entry.ids else baseSelection - entry.ids
                                        performHaptic(HapticFeedbackType.LongPress)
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
                                            selectedIds = if (targetSelect) baseSelection + rangeIds else baseSelection - rangeIds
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
                                MediaGridTile(
                                    entry = entry,
                                    anyFavorited = entry.items.any { it.isFavorite },
                                    allExported = entry.items.all { it.isExported },
                                    isSelectionMode = isSelectionMode,
                                    isSelected = selectedIds.containsAll(entry.ids),
                                    onClick = {
                                        when {
                                            isSelectionMode -> toggleEntrySelection(entry)
                                            entry.isStack -> activeBurstGroupId = entry.burstGroupId
                                            else -> onOpenViewer(entry.cover.id, activeFilter)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }

            val selectedItems = remember(allItems, selectedIds) { allItems.filter { it.id in selectedIds } }
            val allSelectedFavorited = selectedItems.isNotEmpty() && selectedItems.all { it.isFavorite }

            GallerySelectionActionBar(
                visible = isSelectionMode && selectedIds.isNotEmpty(),
                selectedCount = selectedIds.size,
                allSelectedFavorited = allSelectedFavorited,
                isExporting = isExporting,
                onDelete = { showDeleteSheet = true },
                onToggleFavorite = {
                    val ids = selectedIds.toList()
                    val targetFav = !allSelectedFavorited
                    scope.launch {
                        repository.setFavorites(ids, targetFav)
                        snackbarHostState.showSnackbar(
                            if (targetFav) "已标星 ${ids.size} 项" else "已取消 ${ids.size} 项标星"
                        )
                    }
                },
                onShare = { MediaShareHelper.shareItems(context, selectedItems) },
                onExport = { exportTargets = selectedItems },
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }

    val pendingExport = exportTargets
    if (pendingExport != null) {
        val destinationLabel = remember(pendingExport) {
            MediaExporter.exportDestinationLabel(pendingExport)
        }
        VelumConfirmSheet(
            title = if (isExporting) "正在导出" else "导出到系统媒体库",
            description = "将 ${pendingExport.size} 项作品导出至$destinationLabel，导出后系统即可识别。",
            confirmLabel = "确认导出 (${pendingExport.size})",
            icon = Icons.Rounded.FileUpload,
            checkboxLabel = "导出后从私有暗房删除原文件",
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
                        "已成功导出 ${result.succeeded} 项"
                    } else {
                        "成功 ${result.succeeded} 项，失败 ${result.failed} 项"
                    }
                    snackbarHostState.showSnackbar(msg)
                }
            }
        )
    }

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
