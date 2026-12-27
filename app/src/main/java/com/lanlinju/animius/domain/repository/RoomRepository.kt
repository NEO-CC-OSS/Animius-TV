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

    /** 按规范身份（源 + 番剧编号）查是否已收藏；detailUrl 不参与判定 */
    suspend fun checkFavourite(canonicalKey: String): Flow<Boolean>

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