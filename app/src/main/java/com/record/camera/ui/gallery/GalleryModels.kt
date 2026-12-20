package com.record.camera.ui.gallery

import com.record.camera.data.MediaItemEntity
import com.record.camera.data.MediaType
import com.record.camera.util.Formatters

enum class GalleryFilter(val label: String) {
    ALL("全部"),
    UNEXPORTED("未导出"),
    FAVORITES("已标星"),
    BURSTS("连拍"),
    VIDEOS("视频"),
    AUDIO("录音");

    fun matches(item: MediaItemEntity, burstCounts: Map<String, Int>): Boolean = when (this) {
        ALL -> true
        UNEXPORTED -> !item.isExported
        FAVORITES -> item.isFavorite
        BURSTS -> {
            val gid = item.burstGroupId
            gid != null && (burstCounts[gid] ?: 0) >= 2
        }
        VIDEOS -> item.mediaType == MediaType.VIDEO
        AUDIO -> item.mediaType == MediaType.AUDIO
    }

    fun filter(
        items: List<MediaItemEntity>,
        burstCounts: Map<String, Int>,
        alwaysIncludeId: Long? = null
    ): List<MediaItemEntity> {
        if (this == ALL) return items
        return items.filter { item ->
            matches(item, burstCounts) || (alwaysIncludeId != null && item.id == alwaysIncludeId)
        }
    }

    fun countMatching(
        items: List<MediaItemEntity>,
        burstCounts: Map<String, Int>
    ): Int {
        if (this == ALL) return items.size
        return items.count { matches(it, burstCounts) }
    }
}

fun computeBurstCounts(items: List<MediaItemEntity>): Map<String, Int> =
    items.mapNotNull { it.burstGroupId }.groupingBy { it }.eachCount()

internal data class GalleryGridEntry(
    val key: String,
    val cover: MediaItemEntity,
    val items: List<MediaItemEntity>,
    val burstGroupId: String?
) {
    val isStack: Boolean get() = burstGroupId != null && items.size >= 2
    val ids: Set<Long> get() = items.mapTo(LinkedHashSet()) { it.id }
}

/**
 * Groups media items by formatted date header and collapses multi-shot burst groups into
 * stack entries unless [isExpandedBurstView] is true.
 */
internal fun buildGroupedGalleryEntries(
    items: List<MediaItemEntity>,
    isExpandedBurstView: Boolean
): Map<String, List<GalleryGridEntry>> {
    return items.groupBy { Formatters.formatDateHeader(it.createdAt) }.mapValues { (_, dayItems) ->
        if (isExpandedBurstView) {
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
