package com.record.camera.ui.gallery

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BurstMode
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.ViewComfy
import androidx.compose.material.icons.rounded.ViewModule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.record.camera.data.MediaItemEntity
import com.record.camera.data.MediaRepository
import com.record.camera.data.MediaType
import com.record.camera.ui.theme.VelumThemeTokens
import com.record.camera.util.Formatters
import kotlinx.coroutines.launch
import java.io.File

enum class GalleryFilter(val label: String) {
    ALL("全部"),
    UNEXPORTED("未导出"),
    FAVORITES("已标星"),
    BURSTS("连拍"),
    VIDEOS("视频")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen(
    repository: MediaRepository,
    onBack: () -> Unit,
    onOpenViewer: (Long, GalleryFilter) -> Unit
) {
    val allItems by repository.observeAll().collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val colors = MaterialTheme.colorScheme
    val extra = VelumThemeTokens.extra

    var activeFilter by rememberSaveable { mutableStateOf(GalleryFilter.ALL) }
    var gridColumns by rememberSaveable { mutableIntStateOf(3) }
    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(emptySet<Long>()) }

    var exportTargets by remember { mutableStateOf<List<MediaItemEntity>?>(null) }
    var deleteAfterExport by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showClearExportedDialog by remember { mutableStateOf(false) }
    var isWorking by remember { mutableStateOf(false) }

    val burstCounts = remember(allItems) {
        allItems.mapNotNull { it.burstGroupId }.groupingBy { it }.eachCount()
    }

    val filteredItems = remember(allItems, activeFilter, burstCounts) {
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

    val groupedByDate = remember(filteredItems) {
        filteredItems.groupBy { Formatters.formatDateHeader(it.createdAt) }
    }

    val totalBytes = remember(allItems) { allItems.sumOf { it.fileSizeBytes } }
    val exportedCount = remember(allItems) { allItems.count { it.isExported } }
    val unexportedFavorites = remember(allItems) { allItems.filter { it.isFavorite && !it.isExported } }

    fun exitSelectionMode() {
        isSelectionMode = false
        selectedIds = emptySet()
    }

    fun toggleSelect(id: Long) {
        selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
        if (selectedIds.isEmpty()) isSelectionMode = false
    }

    fun toggleGroupSelection(groupItems: List<MediaItemEntity>) {
        val groupIds = groupItems.map { it.id }.toSet()
        isSelectionMode = true
        selectedIds = if (selectedIds.containsAll(groupIds)) {
            val remaining = selectedIds - groupIds
            if (remaining.isEmpty()) isSelectionMode = false
            remaining
        } else {
            selectedIds + groupIds
        }
    }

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
                        if (isSelectionMode) exitSelectionMode() else onBack()
                    }) {
                        Icon(
                            imageVector = if (isSelectionMode) Icons.Rounded.Close else Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "返回",
                            tint = colors.onBackground
                        )
                    }
                },
                title = {
                    if (isSelectionMode) {
                        Text(
                            text = "已选 ${selectedIds.size} 项",
                            style = MaterialTheme.typography.titleLarge
                        )
                    } else {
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
                },
                actions = {
                    if (isSelectionMode) {
                        IconButton(onClick = {
                            val visibleIds = filteredItems.map { it.id }.toSet()
                            selectedIds = if (selectedIds.containsAll(visibleIds) && visibleIds.isNotEmpty()) {
                                emptySet()
                            } else {
                                visibleIds
                            }
                        }) {
                            Icon(
                                imageVector = Icons.Rounded.SelectAll,
                                contentDescription = "全选",
                                tint = colors.primary
                            )
                        }
                    } else {
                        // Column density switcher: 2 (large) -> 3 (standard) -> 4 (compact)
                        IconButton(onClick = {
                            gridColumns = when (gridColumns) {
                                2 -> 3
                                3 -> 4
                                else -> 2
                            }
                        }) {
                            Icon(
                                imageVector = when (gridColumns) {
                                    2 -> Icons.Rounded.GridView
                                    3 -> Icons.Rounded.ViewModule
                                    else -> Icons.Rounded.ViewComfy
                                },
                                contentDescription = "切换视图列数",
                                tint = colors.onSurfaceVariant
                            )
                        }
                        if (exportedCount > 0) {
                            IconButton(onClick = { showClearExportedDialog = true }) {
                                Icon(
                                    imageVector = Icons.Rounded.CleaningServices,
                                    contentDescription = "清理已导出",
                                    tint = colors.onSurfaceVariant
                                )
                            }
                        }
                        if (filteredItems.isNotEmpty()) {
                            TextButton(onClick = { isSelectionMode = true }) {
                                Text("多选", color = colors.primary, fontWeight = FontWeight.SemiBold)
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
                // Filter Chips Bar with live counts
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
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
                            label = {
                                Text(
                                    text = if (count > 0 && filter != GalleryFilter.ALL) "${filter.label} $count" else filter.label,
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
                }

                // Quick shortcut banner: One-tap export all starred but unexported shots!
                AnimatedVisibility(visible = unexportedFavorites.isNotEmpty() && !isSelectionMode) {
                    Surface(
                        onClick = { exportTargets = unexportedFavorites },
                        shape = RoundedCornerShape(14.dp),
                        color = extra.accentSoft,
                        border = androidx.compose.foundation.BorderStroke(1.dp, extra.accent.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Star,
                                    contentDescription = null,
                                    tint = extra.accent,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "有 ${unexportedFavorites.size} 张标星精选尚未导出",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = colors.onSurface
                                )
                            }
                            Text(
                                text = "一键导出 →",
                                style = MaterialTheme.typography.labelLarge,
                                color = extra.accent,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                if (filteredItems.isEmpty()) {
                    EmptyVaultPlaceholder(
                        filter = activeFilter,
                        onBackToCamera = onBack
                    )
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(gridColumns),
                        contentPadding = PaddingValues(
                            start = 8.dp,
                            end = 8.dp,
                            top = 4.dp,
                            bottom = if (isSelectionMode) 116.dp else 24.dp
                        ),
                        horizontalArrangement = Arrangement.spacedBy(if (gridColumns == 2) 6.dp else 4.dp),
                        verticalArrangement = Arrangement.spacedBy(if (gridColumns == 2) 6.dp else 4.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        groupedByDate.forEach { (dateLabel, groupItems) ->
                            val allGroupSelected = isSelectionMode &&
                                groupItems.all { it.id in selectedIds }

                            item(span = { GridItemSpan(gridColumns) }, key = "header_$dateLabel") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 8.dp, end = 4.dp, top = 12.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "$dateLabel · ${groupItems.size}项",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = colors.onBackground
                                    )
                                    TextButton(
                                        onClick = { toggleGroupSelection(groupItems) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = if (allGroupSelected) "取消当天" else "选择当天",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (allGroupSelected) colors.onSurfaceVariant else colors.primary
                                        )
                                    }
                                }
                            }

                            items(items = groupItems, key = { it.id }) { media ->
                                val isSelected = media.id in selectedIds
                                val isBurstMember = media.burstGroupId != null &&
                                    (burstCounts[media.burstGroupId] ?: 0) >= 2
                                MediaGridTile(
                                    item = media,
                                    isBurstMember = isBurstMember,
                                    isSelectionMode = isSelectionMode,
                                    isSelected = isSelected,
                                    onClick = {
                                        if (isSelectionMode) {
                                            toggleSelect(media.id)
                                        } else {
                                            onOpenViewer(media.id, activeFilter)
                                        }
                                    },
                                    onLongClick = {
                                        if (!isSelectionMode) {
                                            isSelectionMode = true
                                            selectedIds = setOf(media.id)
                                        } else {
                                            toggleSelect(media.id)
                                        }
                                    },
                                    onPeekClick = {
                                        onOpenViewer(media.id, activeFilter)
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // Floating Capsule Action Bar for Multi-Selection
            AnimatedVisibility(
                visible = isSelectionMode && selectedIds.isNotEmpty(),
                enter = slideInVertically { it },
                exit = slideOutVertically { it },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 16.dp)
            ) {
                val selectedItems = allItems.filter { it.id in selectedIds }
                val allSelectedFavorited = selectedItems.isNotEmpty() && selectedItems.all { it.isFavorite }

                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = colors.surface,
                    shadowElevation = 12.dp,
                    border = androidx.compose.foundation.BorderStroke(1.dp, extra.borderSubtle)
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
                                onClick = { showDeleteDialog = true },
                                enabled = !isWorking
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
                                enabled = !isWorking
                            ) {
                                Icon(
                                    imageVector = if (allSelectedFavorited) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                                    contentDescription = "批量标星",
                                    tint = extra.accent
                                )
                            }
                        }

                        Button(
                            onClick = { exportTargets = selectedItems },
                            enabled = !isWorking,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.primary,
                                contentColor = colors.onPrimary
                            ),
                            shape = RoundedCornerShape(22.dp),
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)
                        ) {
                            if (isWorking) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = colors.onPrimary
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.FileUpload,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "导出到相册 (${selectedIds.size})",
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }

    // Export Confirmation Dialog (shared by multi-select & one-tap starred export)
    val pendingExport = exportTargets
    if (pendingExport != null) {
        AlertDialog(
            onDismissRequest = { if (!isWorking) exportTargets = null },
            containerColor = colors.surface,
            titleContentColor = colors.onSurface,
            textContentColor = colors.onSurfaceVariant,
            title = { Text("导出到系统相册") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("将 ${pendingExport.size} 项作品导出至系统相册（DCIM/Velum），导出后系统相册即可识别。")
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { deleteAfterExport = !deleteAfterExport }
                    ) {
                        Checkbox(
                            checked = deleteAfterExport,
                            onCheckedChange = { deleteAfterExport = it },
                            colors = CheckboxDefaults.colors(
                                checkedColor = colors.primary,
                                checkmarkColor = colors.onPrimary
                            )
                        )
                        Text(
                            text = "导出后从私有暗房删除原片",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurface
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        exportTargets = null
                        isWorking = true
                        scope.launch {
                            val result = repository.exportItems(pendingExport, deleteAfterExport)
                            isWorking = false
                            exitSelectionMode()
                            val msg = if (result.failed == 0) {
                                "已成功导出 ${result.succeeded} 项至系统相册"
                            } else {
                                "成功 ${result.succeeded} 项，失败 ${result.failed} 项"
                            }
                            snackbarHostState.showSnackbar(msg)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary,
                        contentColor = colors.onPrimary
                    )
                ) {
                    Text("确认导出", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { exportTargets = null }) {
                    Text("取消", color = colors.onSurfaceVariant)
                }
            }
        )
    }

    // Delete Confirmation Dialog
    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            containerColor = colors.surface,
            titleContentColor = colors.onSurface,
            textContentColor = colors.onSurfaceVariant,
            title = { Text("删除 ${selectedIds.size} 项？") },
            text = { Text("将从私有暗房永久删除这些原片，已导出到系统相册的副本不受影响。") },
            confirmButton = {
                Button(
                    onClick = {
                        val targets = allItems.filter { it.id in selectedIds }
                        showDeleteDialog = false
                        scope.launch {
                            val count = repository.deleteItems(targets)
                            exitSelectionMode()
                            snackbarHostState.showSnackbar("已删除 $count 项")
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = extra.crimson,
                        contentColor = Color.White
                    )
                ) {
                    Text("删除")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text("取消", color = colors.onSurfaceVariant)
                }
            }
        )
    }

    // Clear All Exported Confirmation Dialog
    if (showClearExportedDialog) {
        AlertDialog(
            onDismissRequest = { showClearExportedDialog = false },
            containerColor = colors.surface,
            titleContentColor = colors.onSurface,
            textContentColor = colors.onSurfaceVariant,
            title = { Text("清理已导出的原片？") },
            text = { Text("将从私有暗房移除 $exportedCount 项已导出作品以释放存储空间，系统相册中的导出文件会被保留。") },
            confirmButton = {
                Button(
                    onClick = {
                        showClearExportedDialog = false
                        scope.launch {
                            val removed = repository.clearExportedItems()
                            snackbarHostState.showSnackbar("已清理 $removed 项已导出原片")
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary,
                        contentColor = colors.onPrimary
                    )
                ) {
                    Text("确认清理", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearExportedDialog = false }) {
                    Text("取消", color = colors.onSurfaceVariant)
                }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MediaGridTile(
    item: MediaItemEntity,
    isBurstMember: Boolean,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onPeekClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val extra = VelumThemeTokens.extra

    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.surfaceVariant)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        AsyncImage(
            model = File(item.filePath),
            contentDescription = item.fileName,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .padding(if (isSelected) 5.dp else 0.dp)
                .clip(RoundedCornerShape(8.dp))
        )

        if (isSelected) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .border(2.dp, extra.accent, RoundedCornerShape(8.dp))
                    .background(extra.accent.copy(alpha = 0.14f))
            )
        }

        // Favorite star badge (top-left)
        if (item.isFavorite) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Star,
                    contentDescription = "已标星",
                    tint = Color(0xFFF59E0B),
                    modifier = Modifier.size(13.dp)
                )
            }
        }

        // Exported badge or Selection circle (top-right)
        if (isSelectionMode) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(7.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(if (isSelected) extra.accent else Color.Black.copy(alpha = 0.45f))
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
        } else if (item.isExported) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(2.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "已导出",
                    tint = Color(0xFF10B981),
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        // In multi-select mode: quick peek button in bottom-left so user can inspect full photo without losing selection!
        if (isSelectionMode) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.62f))
                    .clickable(onClick = onPeekClick),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.OpenInFull,
                    contentDescription = "查看大图",
                    tint = Color.White,
                    modifier = Modifier.size(13.dp)
                )
            }
        } else if (isBurstMember) {
            // Burst indicator badge (bottom-left)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(Color.Black.copy(alpha = 0.62f))
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.BurstMode,
                    contentDescription = "连拍",
                    tint = Color.White,
                    modifier = Modifier.size(12.dp)
                )
            }
        }

        // Video duration pill (bottom-right)
        if (item.mediaType == MediaType.VIDEO) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp),
                shape = RoundedCornerShape(6.dp),
                color = Color.Black.copy(alpha = 0.65f)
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
                        modifier = Modifier.size(12.dp)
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
                        "在拍照模式下长按快门即可高速连拍，连拍的照片会在这里自动汇总。"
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
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("去拍摄", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
