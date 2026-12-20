package com.record.camera.ui.gallery

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BurstMode
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.record.camera.data.MediaItemEntity
import com.record.camera.data.MediaType
import com.record.camera.ui.theme.CameraOverlayColors
import com.record.camera.ui.theme.VelumMotion
import com.record.camera.ui.theme.VelumRadius
import com.record.camera.ui.theme.VelumThemeTokens
import com.record.camera.util.Formatters
import java.io.File

@Composable
internal fun GalleryFilterBar(
    allItems: List<MediaItemEntity>,
    burstCounts: Map<String, Int>,
    activeFilter: GalleryFilter,
    unexportedFavoritesCount: Int,
    isSelectionMode: Boolean,
    onSelectFilter: (GalleryFilter) -> Unit,
    onQuickExportFavorites: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val extra = VelumThemeTokens.extra

    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items(GalleryFilter.entries) { filter ->
            val selected = activeFilter == filter
            val count = filter.countMatching(allItems, burstCounts)
            FilterChip(
                selected = selected,
                onClick = { onSelectFilter(filter) },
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

        if (unexportedFavoritesCount > 0 && !isSelectionMode) {
            item(key = "quick_export_starred") {
                Surface(
                    onClick = onQuickExportFavorites,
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
                            text = "导出标星 $unexportedFavoritesCount",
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

@Composable
internal fun GallerySelectionActionBar(
    visible: Boolean,
    selectedCount: Int,
    allSelectedFavorited: Boolean,
    isExporting: Boolean,
    onDelete: () -> Unit,
    onToggleFavorite: () -> Unit,
    onShare: () -> Unit,
    onExport: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val extra = VelumThemeTokens.extra

    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(VelumMotion.snappySpring()) { it },
        exit = slideOutVertically(VelumMotion.snappySpring()) { it },
        modifier = modifier
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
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
                    IconButton(onClick = onDelete, enabled = !isExporting) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "删除选中项",
                            tint = extra.crimson
                        )
                    }
                    IconButton(onClick = onToggleFavorite, enabled = !isExporting) {
                        Icon(
                            imageVector = if (allSelectedFavorited) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                            contentDescription = "批量标星",
                            tint = extra.accent
                        )
                    }
                    IconButton(onClick = onShare, enabled = !isExporting) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = "批量分享",
                            tint = colors.onSurface
                        )
                    }
                }

                Button(
                    onClick = onExport,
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
                        text = "导出 ($selectedCount)",
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
internal fun MediaGridTile(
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
        if (item.mediaType == MediaType.AUDIO) {
            AudioGridTileArtwork(
                modifier = Modifier
                    .fillMaxSize()
                    .scale(imageScale)
                    .clip(RoundedCornerShape(VelumRadius.Thumb))
            )
        } else {
            AsyncImage(
                model = File(item.filePath),
                contentDescription = item.fileName,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .scale(imageScale)
                    .clip(RoundedCornerShape(VelumRadius.Thumb))
            )
        }

        if (isSelected) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .border(2.dp, extra.accent, RoundedCornerShape(VelumRadius.Thumb))
                    .background(extra.accent.copy(alpha = 0.14f))
            )
        }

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
                    tint = CameraOverlayColors.Amber,
                    modifier = Modifier.size(12.dp)
                )
            }
        }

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

        when {
            entry.isStack -> TileBadgePill(
                icon = Icons.Rounded.BurstMode,
                text = entry.items.size.toString(),
                contentDescription = "连拍组",
                modifier = Modifier.align(Alignment.BottomEnd)
            )

            item.mediaType == MediaType.VIDEO -> TileBadgePill(
                icon = Icons.Rounded.PlayArrow,
                text = Formatters.formatDuration(item.durationMs),
                contentDescription = null,
                modifier = Modifier.align(Alignment.BottomEnd)
            )

            item.mediaType == MediaType.AUDIO -> TileBadgePill(
                icon = Icons.Rounded.GraphicEq,
                text = Formatters.formatDuration(item.durationMs),
                contentDescription = null,
                modifier = Modifier.align(Alignment.BottomEnd)
            )
        }
    }
}

@Composable
private fun AudioGridTileArtwork(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val extra = VelumThemeTokens.extra

    Box(
        modifier = modifier
            .background(extra.cardElevated)
            .border(0.5.dp, extra.borderSubtle, RoundedCornerShape(VelumRadius.Thumb)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = extra.accentSoft,
                border = BorderStroke(0.75.dp, extra.accent.copy(alpha = 0.35f)),
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = "录音",
                        tint = extra.accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(6.dp, 12.dp, 18.dp, 10.dp, 15.dp, 8.dp).forEach { h ->
                    Box(
                        modifier = Modifier
                            .width(2.5.dp)
                            .height(h)
                            .clip(CircleShape)
                            .background(colors.onSurfaceVariant.copy(alpha = 0.38f))
                    )
                }
            }
        }
    }
}

@Composable
private fun TileBadgePill(
    icon: ImageVector,
    text: String,
    contentDescription: String?,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.padding(6.dp),
        shape = RoundedCornerShape(6.dp),
        color = Color.Black.copy(alpha = 0.68f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = Color.White,
                modifier = Modifier.size(11.dp)
            )
            Text(
                text = text,
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
internal fun EmptyVaultPlaceholder(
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
                    GalleryFilter.AUDIO -> "还没有录制的音频"
                },
                style = MaterialTheme.typography.titleMedium,
                color = colors.onBackground
            )
            if (filter == GalleryFilter.ALL || filter == GalleryFilter.BURSTS) {
                Text(
                    text = if (filter == GalleryFilter.BURSTS) {
                        "在拍照模式下长按快门即可高速连拍，连拍的照片会自动堆叠归类。"
                    } else {
                        "拍完的照片、视频与录音会先安静地保存在这里，挑选后再导出到系统目录。"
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
