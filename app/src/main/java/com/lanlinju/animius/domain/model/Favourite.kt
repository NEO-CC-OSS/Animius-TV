package com.lanlinju.animius.domain.model

import com.lanlinju.animius.data.local.entity.FavouriteEntity
import com.lanlinju.animius.util.FavouriteIdentity
import com.lanlinju.animius.util.SourceMode

data class Favourite(
    val title: String,
    val detailUrl: String,
    val imgUrl: String,
    val sourceMode: SourceMode,
    /** 规范身份（源 + 番剧编号），默认由源 + detailUrl 推导 */
    val canonicalKey: String = FavouriteIdentity.canonicalKey(sourceMode, detailUrl),
) {
    fun toFavouriteEntity(): FavouriteEntity {
        return FavouriteEntity(
            title = title,
            detailUrl = detailUrl,
            imgUrl = imgUrl,
            source = sourceMode.name,
            canonicalKey = canonicalKey.ifBlank {
                FavouriteIdentity.canonicalKey(sourceMode, detailUrl)
            },
        )
    }
}
