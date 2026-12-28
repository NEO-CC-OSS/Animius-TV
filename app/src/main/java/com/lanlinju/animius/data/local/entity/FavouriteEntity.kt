package com.lanlinju.animius.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.lanlinju.animius.domain.model.Favourite
import com.lanlinju.animius.util.FAVOURITE_TABLE
import com.lanlinju.animius.util.FavouriteIdentity
import com.lanlinju.animius.util.SourceMode

/**
 * 收藏记录。
 *
 * `canonical_key` 是收藏的规范身份（2.1.1 / 09：源 + 作品锚点，**不含域名 / vod_id**），
 * 判重 / 心形 / 删除都按它；`detail_url` 只当「上次可用地址 / 展示链接」，不参与身份判定；
 * `metadata_id` 是 Bangumi id（0 = 拿不到元数据，身份走标题锚）——收藏页点开时若有它就走元数据入口，
 * 跨域名/换站点都能再解析到。
 */
@Entity(
    tableName = FAVOURITE_TABLE,
    indices = [Index("canonical_key", unique = true)]
)
data class FavouriteEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "favourite_id") val favouriteId: Long = 0,
    @ColumnInfo(name = "title") val title: String,
    @ColumnInfo(name = "detail_url") val detailUrl: String,
    @ColumnInfo(name = "img_url") val imgUrl: String,
    @ColumnInfo(name = "source") val source: String, /* SourceMode  用于确定域名 */
    @ColumnInfo(name = "created_at") val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "metadata_id") val metadataId: Long = 0,
    @ColumnInfo(name = "canonical_key") val canonicalKey: String =
        runCatching {
            FavouriteIdentity.canonicalKey(SourceMode.valueOf(source), metadataId, title)
        }.getOrDefault(""),
) {
    init {
        // 唯一索引下空串只允许一条：宁可在这里直接失败，也不让第二条空串在写库时静默冲突。
        // 所有写入入口（AnimeDetailViewModel.favourite / RoomRepositoryImpl）都已挡掉空 key。
        require(canonicalKey.isNotBlank()) { "FavouriteEntity.canonicalKey 不能为空" }
    }

    fun toFavourite(): Favourite {
        return Favourite(
            title = title,
            detailUrl = detailUrl,
            imgUrl = imgUrl,
            sourceMode = SourceMode.valueOf(source),
            metadataId = metadataId,
            canonicalKey = canonicalKey,
        )
    }
}
