package com.lanlinju.animius.domain.model

import com.lanlinju.animius.data.local.entity.FavouriteEntity
import com.lanlinju.animius.util.FavouriteIdentity
import com.lanlinju.animius.util.SourceMode

/**
 * 收藏（2.1.1 / 09）：身份 = 源 + 作品锚点，不再依赖域名/vod_id。
 *
 * @param metadataId Bangumi id（0 = 拿不到元数据，身份走标题锚）；收藏页点开时用它走元数据入口
 * @param canonicalKey 规范身份 `<MODE>|<m:id|t:标题锚|u:兜底>`，默认由源 + 元数据 id + 标题推导
 * @param aliasTitles 仅用于「按标题锚互相认」的候选标题（元数据标题、原名、别名、源站标题）——
 *   不写库，只在查重/心形匹配时用
 */
data class Favourite(
    val title: String,
    val detailUrl: String,
    val imgUrl: String,
    val sourceMode: SourceMode,
    val metadataId: Long = 0,
    val canonicalKey: String = FavouriteIdentity.canonicalKey(sourceMode, metadataId, title),
    val aliasTitles: List<String> = emptyList(),
) {
    fun toFavouriteEntity(): FavouriteEntity {
        return FavouriteEntity(
            title = title,
            detailUrl = detailUrl,
            imgUrl = imgUrl,
            source = sourceMode.name,
            canonicalKey = canonicalKey.ifBlank {
                FavouriteIdentity.canonicalKey(sourceMode, metadataId, title)
            },
            metadataId = metadataId,
        )
    }
}
