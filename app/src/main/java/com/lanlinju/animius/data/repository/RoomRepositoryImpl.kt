package com.lanlinju.animius.data.repository

import com.lanlinju.animius.data.local.database.AnimeDatabase
import com.lanlinju.animius.data.local.entity.EpisodeEntity
import com.lanlinju.animius.domain.model.Download
import com.lanlinju.animius.domain.model.DownloadDetail
import com.lanlinju.animius.domain.model.Episode
import com.lanlinju.animius.domain.model.Favourite
import com.lanlinju.animius.domain.model.History
import com.lanlinju.animius.domain.repository.RoomRepository
import com.lanlinju.animius.util.FavouriteIdentity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RoomRepositoryImpl @Inject constructor(
    private val database: AnimeDatabase
) : RoomRepository {
    private val favouriteDao = database.favouriteDao()
    private val historyDao = database.historyDao()
    private val episodeDao = database.episodeDao()
    private val downloadDao = database.downLoadDao()
    private val downloadDetailDao = database.downloadDetailDao()

    override suspend fun getFavourites(): Flow<List<Favourite>> {
        return favouriteDao.getAllFavourites()
            .map { it.map { favouriteEntity -> favouriteEntity.toFavourite() } }
    }

    override suspend fun addOrRemoveFavourite(favourite: Favourite) {
        val key = favourite.canonicalKey.ifBlank {
            FavouriteIdentity.canonicalKey(
                favourite.sourceMode,
                favourite.metadataId,
                favourite.title,
            )
        }
        if (key.isBlank()) return
        // 2.1.1 / 09：可能是同一个作品的另一种锚点（标题锚 ↔ 元数据锚），按标题互相认后再决定加/删
        val hitKey = resolveFavouriteKey(key, favourite.aliasTitles + favourite.title) ?: key
        val hasFavourite = favouriteDao.checkFavouriteByCanonicalKey(hitKey).first()
        if (hasFavourite != null) {
            favouriteDao.deleteFavouriteByCanonicalKey(hitKey)
        } else {
            favouriteDao.insertFavourite(favourite.copy(canonicalKey = key).toFavouriteEntity())
        }
    }

    override suspend fun resolveFavouriteKey(key: String, titles: List<String>): String? {
        if (key.isBlank()) return null
        favouriteDao.getFavouriteByCanonicalKey(key).first()?.let { return it.canonicalKey }
        val mode = FavouriteIdentity.modeOf(key) ?: return null
        val anchors = titles.mapNotNull { FavouriteIdentity.titleAnchor(it) }.toSet()
        if (anchors.isEmpty()) return null
        return favouriteDao.getFavouritesBySource(mode.name)
            .firstOrNull { row ->
                val anchor = FavouriteIdentity.titleAnchor(row.title)
                anchor != null && anchor in anchors
            }
            ?.canonicalKey
    }

    override suspend fun promoteFavouriteKey(oldKey: String, newKey: String, metadataId: Long) {
        if (oldKey.isBlank() || newKey.isBlank() || oldKey == newKey) return
        // 已经有「元数据锚」那条（同一作品两种锚点都存过）：合并重复——删掉标题锚那条、保留元数据锚那条，
        // 不新增行、不留两套 key（2.1.1 / 09 QA must-fix 1）。
        if (favouriteDao.getFavouriteByCanonicalKey(newKey).first() != null) {
            favouriteDao.deleteFavouriteByCanonicalKey(oldKey)
            return
        }
        favouriteDao.promoteCanonicalKey(oldKey, newKey, metadataId)
    }

    override suspend fun checkFavourite(canonicalKey: String): Flow<Boolean> {
        return flow {
            if (canonicalKey.isBlank()) {
                emit(value = false)
                return@flow
            }
            favouriteDao.checkFavouriteByCanonicalKey(canonicalKey).collect {
                emit(value = it != null)
            }
        }
    }

    override suspend fun checkFavouriteAny(keys: List<String>): Flow<Boolean> {
        val clean = keys.filter { it.isNotBlank() }.distinct()
        return flow {
            if (clean.isEmpty()) {
                emit(value = false)
                return@flow
            }
            favouriteDao.getFavouritesByCanonicalKeys(clean).collect {
                emit(value = it.isNotEmpty())
            }
        }
    }

    override suspend fun removeFavourite(canonicalKey: String) {
        if (canonicalKey.isBlank()) return
        favouriteDao.deleteFavouriteByCanonicalKey(canonicalKey)
    }

    override suspend fun updateFavouriteDetailUrl(canonicalKey: String, detailUrl: String) {
        if (canonicalKey.isBlank() || detailUrl.isBlank()) return
        favouriteDao.updateDetailUrlByCanonicalKey(canonicalKey, detailUrl)
    }

    override suspend fun addHistory(history: History) {
        val isStoredHistory = checkHistory(history.detailUrl).first()
        with(history.episodes.first()) {
            var historyId: Long
            if (!isStoredHistory) {
                historyId = historyDao.insertHistory(history.toHistoryEntity())
            } else {
                historyId = historyDao.getHistory(history.detailUrl).first().historyId
                historyDao.updateHistoryDate(history.detailUrl)
            }
            val episodeEntity =
                EpisodeEntity(historyId = historyId, name = name, episodeUrl = url)

            if (episodeDao.checkEpisode(episodeUrl = url).first() == null) {
                episodeDao.insertEpisode(episodeEntity)
            }
        }
    }

    override suspend fun checkHistory(detailUrl: String): Flow<Boolean> {
        return flow {
            historyDao.checkHistory(detailUrl).collect {
                emit(value = it != null)
            }
        }
    }

    override suspend fun getHistories(): Flow<List<History>> {
        return historyDao.getHistoryWithEpisodes().map {
            it.map { it.toHistory() }
        }
    }

    override suspend fun deleteHistory(detailUrl: String) {
        historyDao.deleteHistory(detailUrl)
    }

    override suspend fun updateHistoryDate(detailUrl: String) {
        historyDao.updateHistoryDate(detailUrl)
    }

    override suspend fun deleteAllHistories() {
        historyDao.deleteAll()
    }

    override suspend fun getEpisodes(detailUrl: String): Flow<List<Episode>> {
        val history = historyDao.getHistory(detailUrl).first()
        return episodeDao.getEpisodes(history.historyId).map {
            it.map { it.toEpisode() }
        }
    }

    override suspend fun getEpisode(episodeUrl: String): Flow<Episode?> {
        return episodeDao.getEpisode(episodeUrl).map { it?.toEpisode() }
    }

    override suspend fun addEpisode(episode: Episode) {
        episodeDao.insertEpisode(episode.toEpisodeEntity())
    }

    override suspend fun getDownloads(): Flow<List<Download>> {
        return downloadDao.getDownloads().map {
            it.map { it.toDownload() }
        }
    }

    override suspend fun addDownload(download: Download) {
        val downloadDetail = download.downloadDetails.first()

        val isStoredDownload = checkDownload(download.detailUrl).first()

        var downloadId: Long
        if (!isStoredDownload) {
            downloadId = downloadDao.insertDownload(download.toDownloadEntity())
        } else {
            downloadId = downloadDao.getDownload(download.detailUrl).first().downloadId
        }
        downloadDetailDao.insertDownloadDetail(downloadDetail.toDownloadDetailEntity(downloadId))
    }

    override suspend fun deleteDownload(detailUrl: String) {
        downloadDao.deleteDownload(detailUrl)
    }

    override suspend fun getDownloadDetails(detailUrl: String): Flow<List<DownloadDetail>> {
        val download = downloadDao.getDownload(detailUrl).first()
        return downloadDetailDao.getDownloadDetails(download.downloadId).map {
            it.map { it.toDownloadDetail() }
        }
    }

    override suspend fun updateDownloadDetail(downloadDetail: DownloadDetail) {
        val entity = downloadDetailDao.getDownloadDetail(downloadDetail.downloadUrl).first()
        downloadDetailDao.updateDownloadDetail(
            entity.copy(
                downloadSize = downloadDetail.downloadSize,
                totalSize = downloadDetail.totalSize,
                fileSize = downloadDetail.fileSize
            )
        )
    }

    override suspend fun deleteDownloadDetail(downloadUrl: String) {
        downloadDetailDao.deleteDownloadDetail(downloadUrl)
    }

    override suspend fun checkDownload(detailUrl: String): Flow<Boolean> {
        return flow {
            downloadDao.checkDownload(detailUrl).collect {
                emit(value = it != null)
            }
        }
    }
}
