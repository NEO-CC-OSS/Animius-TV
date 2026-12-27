package com.lanlinju.animius.data.local.database

import com.lanlinju.animius.util.FavouriteIdentity
import com.lanlinju.animius.util.SourceMode

/**
 * 收藏表 3→4 迁移的纯逻辑（便于 JVM 单测）：从旧 detail_url 回填规范身份，
 * 同一身份的多条旧收藏合并为一条。
 *
 * 合并规则（任务卡 2.1.1 / 06）：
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
    )

    fun canonicalKeyFor(source: String, detailUrl: String): String {
        val mode = runCatching { SourceMode.valueOf(source) }.getOrNull()
        if (mode != null) {
            val key = FavouriteIdentity.canonicalKey(mode, detailUrl)
            if (key.isNotBlank()) return key
        }
        return "${source}:path:${FavouriteIdentity.normalizedPath(detailUrl)}"
    }

    fun merge(rows: List<LegacyFavourite>): List<MergedFavourite> {
        return rows.groupBy { canonicalKeyFor(it.source, it.detailUrl) }.map { (key, group) ->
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
            )
        }
    }
}
