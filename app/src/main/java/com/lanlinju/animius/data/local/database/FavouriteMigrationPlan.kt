package com.lanlinju.animius.data.local.database

import com.lanlinju.animius.util.FavouriteIdentity
import com.lanlinju.animius.util.SourceMode

/**
 * 收藏表迁移的纯逻辑（便于 JVM 单测）。
 *
 * - `merge`：Room 3→4（2.1.1 / 06）——从旧 detail_url 回填「源 + ids」身份，同一身份的多条合并为一条；
 * - `migrateToAnchors`：Room 4→5（2.1.1 / 09）——身份从「源 + vod_id」改成「源 + 作品锚点」
 *   （元数据锚 `m:<id>` 优先；旧数据没有元数据 id 一律落标题锚 `t:<归一化标题>`），同源同标题的多条合并为一条。
 *
 * 合并规则（两次迁移一致）：
 * - 保留最早收藏时间（created_at = 组内最小）；
 * - 标题 / 封面 / 可用地址取最新一条（created_at 最大，时间相同取 favourite_id 最大）；
 * - favourite_id 保留最早那条的 id（无外部引用，只是让结果稳定）。
 */
object FavouriteMigrationPlan {

    data class LegacyFavourite(
        val favouriteId: Long,
        val title: String,
        val detailUrl: String,
        val imgUrl: String,
        val source: String,
        val createdAt: Long,
    )

    data class MergedFavourite(
        val favouriteId: Long,
        val title: String,
        val detailUrl: String,
        val imgUrl: String,
        val source: String,
        val createdAt: Long,
        val canonicalKey: String,
        val metadataId: Long = 0,
    )

    /** 3→4 用：06 的「源 + vod_id」身份（只给 3→4 迁移，不再写进新收藏） */
    fun canonicalKeyFor(source: String, detailUrl: String): String {
        val mode = runCatching { SourceMode.valueOf(source) }.getOrNull()
        if (mode != null) {
            val key = FavouriteIdentity.legacyKey(mode, detailUrl)
            if (key.isNotBlank()) return key
        }
        return "${source}:path:${FavouriteIdentity.normalizedPath(detailUrl)}"
    }

    /** 3→4 迁移（06）：按旧「源 + ids」身份合并 */
    fun merge(rows: List<LegacyFavourite>): List<MergedFavourite> {
        return mergeBy(rows) { canonicalKeyFor(it.source, it.detailUrl) }
    }

    /**
     * 4→5 用（09）：身份 = 源 + 标题锚（旧数据没有 metadataId，只能落标题锚）。
     * 标题归一化后为空（纯符号）时用 `u:<favouriteId>` 兜底，保证非空且互不合并。
     */
    fun anchorKeyFor(source: String, title: String, favouriteId: Long): String {
        val mode = runCatching { SourceMode.valueOf(source) }.getOrNull()
        if (mode != null) {
            val key = FavouriteIdentity.canonicalKey(mode, 0, title)
            if (key.isNotBlank()) return key
            return FavouriteIdentity.unknownKey(mode, favouriteId)
        }
        val anchor = FavouriteIdentity.titleAnchor(title) ?: "u:$favouriteId"
        return "$source|$anchor"
    }

    /** 4→5 迁移（09）：同源同标题锚的多条旧收藏（如不同域名下的同一部番）合并为一条 */
    fun migrateToAnchors(rows: List<LegacyFavourite>): List<MergedFavourite> {
        return mergeBy(rows) { anchorKeyFor(it.source, it.title, it.favouriteId) }
    }

    private fun mergeBy(
        rows: List<LegacyFavourite>,
        keyOf: (LegacyFavourite) -> String,
    ): List<MergedFavourite> {
        return rows.groupBy(keyOf).map { (key, group) ->
            val ordered = group.sortedWith(
                compareBy<LegacyFavourite> { it.createdAt }.thenBy { it.favouriteId }
            )
            val earliest = ordered.first()
            val latest = ordered.last()
            MergedFavourite(
                favouriteId = earliest.favouriteId,
                title = latest.title,
                detailUrl = latest.detailUrl,
                imgUrl = latest.imgUrl,
                source = latest.source,
                createdAt = earliest.createdAt,
                canonicalKey = key,
                metadataId = 0,
            )
        }
    }
}
