package com.lanlinju.animius.domain.repository

import com.lanlinju.animius.domain.model.Download
import com.lanlinju.animius.domain.model.DownloadDetail
import com.lanlinju.animius.domain.model.Episode
import com.lanlinju.animius.domain.model.Favourite
import com.lanlinju.animius.domain.model.History
import kotlinx.coroutines.flow.Flow

interface RoomRepository {
    suspend fun getFavourites(): Flow<List<Favourite>>

    suspend fun addOrRemoveFavourite(favourite: Favourite)

    /** 按规范身份（源 + 作品锚点，2.1.1 / 09）查是否已收藏；detailUrl 不参与判定 */
    suspend fun checkFavourite(canonicalKey: String): Flow<Boolean>

    /** 多键观察心形（2.1.1 / 09「读时双查」：元数据锚键 + 标题锚键任一命中即已收藏） */
    suspend fun checkFavouriteAny(keys: List<String>): Flow<Boolean>

    /**
     * 解析收藏的真实 key（2.1.1 / 09）：先按 [key] 精确查；没命中时按「同源 + 标题锚」找一条
     * （纯源站入口存的标题锚 ↔ 元数据入口算出的元数据锚互相认）。找不到返回 null。
     */
    suspend fun resolveFavouriteKey(key: String, titles: List<String>): String?

    /** 锚点升级：把标题锚那行改成更稳的元数据锚（`<MODE>|m:<id>`）并写回 metadata_id */
    suspend fun promoteFavouriteKey(oldKey: String, newKey: String, metadataId: Long)

    /** 按规范身份删除收藏 */
    suspend fun removeFavourite(canonicalKey: String)

    /** 顺延成功后回写收藏记录里保存的可用地址（不改变身份；无此收藏时无操作） */
    suspend fun updateFavouriteDetailUrl(canonicalKey: String, detailUrl: String)

    suspend fun addHistory(history: History)

    suspend fun checkHistory(detailUrl: String): Flow<Boolean>

    suspend fun getHistories(): Flow<List<History>>

    suspend fun deleteHistory(detailUrl: String)

    suspend fun updateHistoryDate(detailUrl: String)

    suspend fun deleteAllHistories()

    suspend fun getEpisodes(detailUrl: String): Flow<List<Episode>>

    suspend fun getEpisode(episodeUrl: String): Flow<Episode?>

    suspend fun addEpisode(episode: Episode)

    suspend fun getDownloads(): Flow<List<Download>>

    suspend fun addDownload(download: Download)

    suspend fun deleteDownload(detailUrl: String)

    suspend fun checkDownload(detailUrl: String): Flow<Boolean>

    suspend fun getDownloadDetails(detailUrl: String): Flow<List<DownloadDetail>>

    suspend fun updateDownloadDetail(downloadDetail: DownloadDetail)

    suspend fun deleteDownloadDetail(downloadUrl: String)
}
