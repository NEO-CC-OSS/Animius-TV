package com.lanlinju.animius.usecase

import androidx.paging.PagingData
import com.lanlinju.animius.domain.model.Anime
import com.lanlinju.animius.domain.model.AnimeDetail
import com.lanlinju.animius.domain.model.Download
import com.lanlinju.animius.domain.model.DownloadDetail
import com.lanlinju.animius.domain.model.Episode
import com.lanlinju.animius.domain.model.Favourite
import com.lanlinju.animius.domain.model.History
import com.lanlinju.animius.domain.model.WebVideo
import com.lanlinju.animius.domain.repository.AnimeRepository
import com.lanlinju.animius.domain.repository.RoomRepository
import com.lanlinju.animius.domain.usecase.GetAnimeDetailUseCase
import com.lanlinju.animius.util.Resource
import com.lanlinju.animius.util.Result
import com.lanlinju.animius.util.SourceMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2.1.1 / 06 QA 打回修复：从收藏页进入时 detailUrl 是去掉域名的规范路径（`/api.php/...`），
 * 而 `history_table.detail_url` 存的是绝对地址。详情返回带 `resolvedUrl` 后必须用绝对地址
 * 查历史，否则「已看」标记和续播位置丢失。
 */
class GetAnimeDetailUseCaseTest {

    private val relativeUrl = "/api.php/provide/vod/?ac=detail&ids=123"
    private val absoluteUrl = "https://hhzyapi.com/api.php/provide/vod/?ac=detail&ids=123"

    private fun detail(resolvedUrl: String) = AnimeDetail(
        title = "测试番",
        img = "",
        desc = "",
        tags = emptyList(),
        lastPosition = 0,
        episodes = listOf(
            Episode("第01集", "https://cdn/1.m3u8"),
            Episode("第02集", "https://cdn/2.m3u8"),
        ),
        relatedAnimes = emptyList(),
        resolvedUrl = resolvedUrl,
    )

    @Test
    fun `relative favourite url resolved to absolute hits history and keeps last position`() = runBlocking {
        val room = FakeRoomRepository(
            histories = mapOf(
                absoluteUrl to listOf(
                    Episode(
                        name = "第02集",
                        url = "https://cdn/2.m3u8",
                        lastPlayPosition = 12_000L,
                        isPlayed = true,
                    ),
                ),
            ),
        )
        val animeRepo = FakeAnimeRepository(Resource.Success(detail(absoluteUrl)))

        val emissions = GetAnimeDetailUseCase(animeRepo, room)
            .invoke(relativeUrl, SourceMode.Lz)
            .toList()

        val data = emissions.filterIsInstance<Resource.Success<AnimeDetail?>>().last().data!!
        assertEquals("应定位到上次看的第 02 集", 1, data.lastPosition)
        assertTrue("第 02 集应带「已看」标记", data.episodes[1].isPlayed)
        assertEquals(12_000L, data.episodes[1].lastPlayPosition)
        assertFalse("第 01 集未看过", data.episodes[0].isPlayed)
        // 历史查询用的是实际解析到的绝对地址，而不是收藏页传入的相对路径
        assertTrue(room.checkedHistory.contains(absoluteUrl))
        assertFalse(room.checkedHistory.contains(relativeUrl))
    }

    @Test
    fun `absolute entry url still hits history by itself`() = runBlocking {
        val room = FakeRoomRepository(
            histories = mapOf(
                absoluteUrl to listOf(
                    Episode("第01集", "https://cdn/1.m3u8", lastPlayPosition = 5_000L, isPlayed = true),
                ),
            ),
        )
        val animeRepo = FakeAnimeRepository(Resource.Success(detail(absoluteUrl)))

        val emissions = GetAnimeDetailUseCase(animeRepo, room)
            .invoke(absoluteUrl, SourceMode.Lz)
            .toList()

        val data = emissions.filterIsInstance<Resource.Success<AnimeDetail?>>().last().data!!
        assertEquals(0, data.lastPosition)
        assertTrue(data.episodes[0].isPlayed)
        assertTrue(room.checkedHistory.contains(absoluteUrl))
    }

    @Test
    fun `from preloaded also uses resolved url for history`() = runBlocking {
        val room = FakeRoomRepository(
            histories = mapOf(
                absoluteUrl to listOf(
                    Episode("第02集", "https://cdn/2.m3u8", lastPlayPosition = 1_000L, isPlayed = true),
                ),
            ),
        )
        val emissions = GetAnimeDetailUseCase(FakeAnimeRepository(Resource.Error(Exception())), room)
            .fromPreloaded(relativeUrl, detail(absoluteUrl))
            .toList()

        val data = emissions.filterIsInstance<Resource.Success<AnimeDetail?>>().last().data!!
        assertEquals(1, data.lastPosition)
        assertTrue(room.checkedHistory.contains(absoluteUrl))
    }

    @Test
    fun `no resolved url falls back to the given detail url`() = runBlocking {
        val room = FakeRoomRepository(histories = emptyMap())
        val animeRepo = FakeAnimeRepository(Resource.Success(detail("")))

        val emissions = GetAnimeDetailUseCase(animeRepo, room)
            .invoke(absoluteUrl, SourceMode.Lz)
            .toList()

        assertEquals(1, emissions.count { it is Resource.Success })
        assertTrue(room.checkedHistory.contains(absoluteUrl))
    }

    // ------------------------------------------------------------------ fakes

    private class FakeAnimeRepository(private val detail: Resource<AnimeDetail?>) : AnimeRepository {
        override suspend fun getAnimeDetail(detailUrl: String, mode: SourceMode): Resource<AnimeDetail?> =
            detail

        override suspend fun getVideoData(episodeUrl: String, mode: SourceMode): Result<WebVideo> =
            error("unused")

        override suspend fun getSearchData(query: String, mode: SourceMode): Flow<PagingData<Anime>> =
            flowOf(PagingData.empty())
    }

    private class FakeRoomRepository(
        private val histories: Map<String, List<Episode>>,
    ) : RoomRepository {
        val checkedHistory = mutableListOf<String>()

        override suspend fun checkHistory(detailUrl: String): Flow<Boolean> {
            checkedHistory += detailUrl
            return flowOf(histories.containsKey(detailUrl))
        }

        override suspend fun getEpisodes(detailUrl: String): Flow<List<Episode>> =
            flowOf(histories[detailUrl].orEmpty())

        override suspend fun getFavourites(): Flow<List<Favourite>> = flowOf(emptyList())

        override suspend fun addOrRemoveFavourite(favourite: Favourite) = error("unused")

        override suspend fun checkFavourite(canonicalKey: String): Flow<Boolean> = flowOf(false)

        override suspend fun checkFavouriteAny(keys: List<String>): Flow<Boolean> = flowOf(false)

        override suspend fun resolveFavouriteKey(key: String, titles: List<String>): String? = null

        override suspend fun promoteFavouriteKey(oldKey: String, newKey: String, metadataId: Long) = Unit

        override suspend fun removeFavourite(canonicalKey: String) = error("unused")

        override suspend fun updateFavouriteDetailUrl(canonicalKey: String, detailUrl: String) = error("unused")

        override suspend fun addHistory(history: History) = error("unused")

        override suspend fun getHistories(): Flow<List<History>> = flowOf(emptyList())

        override suspend fun deleteHistory(detailUrl: String) = error("unused")

        override suspend fun updateHistoryDate(detailUrl: String) = error("unused")

        override suspend fun deleteAllHistories() = error("unused")

        override suspend fun getEpisode(episodeUrl: String): Flow<Episode?> = flowOf(null)

        override suspend fun addEpisode(episode: Episode) = error("unused")

        override suspend fun getDownloads(): Flow<List<Download>> = flowOf(emptyList())

        override suspend fun addDownload(download: Download) = error("unused")

        override suspend fun deleteDownload(detailUrl: String) = error("unused")

        override suspend fun checkDownload(detailUrl: String): Flow<Boolean> = flowOf(false)

        override suspend fun getDownloadDetails(detailUrl: String): Flow<List<DownloadDetail>> =
            flowOf(emptyList())

        override suspend fun updateDownloadDetail(downloadDetail: DownloadDetail) = error("unused")

        override suspend fun deleteDownloadDetail(downloadUrl: String) = error("unused")
    }
}
