package com.lanlinju.animius.database_test

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lanlinju.animius.data.local.database.AnimeDatabase
import com.lanlinju.animius.data.repository.RoomRepositoryImpl
import com.lanlinju.animius.domain.model.Favourite
import com.lanlinju.animius.util.FavouriteIdentity
import com.lanlinju.animius.util.SourceMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 2.1.1 / 09 收藏身份（元数据锚点）在 Repository 层的「互相认 + 升级」：
 * - 纯源站入口（没有元数据）存的标题锚 `Lz|t:战车椅子|s1`，之后从元数据入口（`Lz|m:180183`）进来要认作同一条；
 * - 认出来后把这条升级成元数据锚（`canonical_key` 与 `metadata_id` 一起改），之后两套 key 不并存；
 * - 反过来：元数据锚的收藏，从源站入口（只有标题）进来也认得出；
 * - 不同源各自一条。
 */
@RunWith(AndroidJUnit4::class)
class FavouriteAnchorRepositoryTest {

    private lateinit var database: AnimeDatabase
    private lateinit var repository: RoomRepositoryImpl

    @Before
    fun createDb() {
        val context: Context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, AnimeDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = RoomRepositoryImpl(database)
    }

    @After
    fun closeDb() {
        database.close()
    }

    @Test
    fun titleAnchorSavedFromSourceEntryIsRecognizedFromMetadataEntryAndPromoted() = runBlocking {
        // 源站入口（纯源站，没有元数据）：标题锚
        val fromSourceEntry = Favourite(
            title = "战车椅子",
            detailUrl = "https://hhzyapi.com/api.php/provide/vod/?ac=detail&ids=180183",
            imgUrl = "",
            sourceMode = SourceMode.Lz,
        )
        assertEquals("Lz|t:战车椅子|s1", fromSourceEntry.canonicalKey)
        repository.addOrRemoveFavourite(fromSourceEntry)

        // 元数据入口：带 metadataId
        val metadataKey = FavouriteIdentity.canonicalKey(SourceMode.Lz, 180183, "战车椅子")
        assertEquals("Lz|m:180183", metadataKey)
        assertEquals("标题锚应被认出来", "Lz|t:战车椅子|s1", repository.resolveFavouriteKey(metadataKey, listOf("战车椅子")))

        // 升级：改成元数据锚 + 写回 metadata_id
        repository.promoteFavouriteKey("Lz|t:战车椅子|s1", metadataKey, 180183)
        val all = repository.getFavourites().first()
        assertEquals(1, all.size) // 还是一条，没有并存两条
        assertEquals(metadataKey, all.single().canonicalKey)
        assertEquals(180183L, all.single().metadataId)
        assertNotNull(database.favouriteDao().checkFavouriteByCanonicalKey(metadataKey).first())
    }

    @Test
    fun metadataAnchorFavouriteIsRecognizedFromTitleOnlyEntry() = runBlocking {
        repository.addOrRemoveFavourite(
            Favourite(
                title = "战车椅子",
                detailUrl = "https://hhzyapi.com/api.php/provide/vod/?ac=detail&ids=180183",
                imgUrl = "",
                sourceMode = SourceMode.Lz,
                metadataId = 180183,
            )
        )
        val titleKey = FavouriteIdentity.canonicalKey(SourceMode.Lz, 0, "战车椅子")
        // 源站入口只知道标题：应命中那条元数据锚的收藏
        assertEquals("Lz|m:180183", repository.resolveFavouriteKey(titleKey, listOf("战车椅子")))
        // 认不出时返回 null，不会瞎配
        assertNull(repository.resolveFavouriteKey(titleKey, listOf("完全另一部")))
    }

    @Test
    fun togglingFromTitleEntryRemovesTheMetadataAnchoredRowInsteadOfAddingADuplicate() = runBlocking {
        repository.addOrRemoveFavourite(
            Favourite(
                title = "战车椅子",
                detailUrl = "https://hhzyapi.com/api.php/provide/vod/?ac=detail&ids=180183",
                imgUrl = "",
                sourceMode = SourceMode.Lz,
                metadataId = 180183,
            )
        )
        // 从纯源站入口再点一次心形：应删除原来那条（按标题认出来），而不是新增一条
        repository.addOrRemoveFavourite(
            Favourite(
                title = "战车椅子",
                detailUrl = "https://guangsuapi.com/api.php/provide/vod/?ac=detail&ids=220269",
                imgUrl = "",
                sourceMode = SourceMode.Lz,
            )
        )
        assertTrue("同一作品只应有一条，取消后应为空", repository.getFavourites().first().isEmpty())
    }

    @Test
    fun differentSourcesStaySeparate() = runBlocking {
        repository.addOrRemoveFavourite(
            Favourite(
                title = "战车椅子",
                detailUrl = "https://hhzyapi.com/api.php/provide/vod/?ac=detail&ids=180183",
                imgUrl = "",
                sourceMode = SourceMode.Lz,
            )
        )
        // Bf 的同名作品：标题一样，但源不同 → 不能认成 Lz 那条
        val bfKey = FavouriteIdentity.canonicalKey(SourceMode.Bf, 0, "战车椅子")
        assertNull(repository.resolveFavouriteKey(bfKey, listOf("战车椅子")))
        repository.addOrRemoveFavourite(
            Favourite(
                title = "战车椅子",
                detailUrl = "https://api.guangsuapi.com/api.php/provide/vod/?ac=detail&ids=220269",
                imgUrl = "",
                sourceMode = SourceMode.Bf,
            )
        )
        assertEquals(2, repository.getFavourites().first().size)
        assertTrue(repository.checkFavourite("Lz|t:战车椅子|s1").first())
        assertTrue(repository.checkFavourite("Bf|t:战车椅子|s1").first())
    }

    @Test
    fun favouriteOpenedFromItsOwnSourceStaysInThatSourceAndHeartIsLit() = runBlocking {
        // Bf 收藏（元数据锚 180183）；设备默认源是 Lz —— 收藏页打开时 restrictSource = Bf
        repository.addOrRemoveFavourite(
            Favourite(
                title = "战车椅子",
                detailUrl = "https://api.guangsuapi.com/api.php/provide/vod/?ac=detail&ids=220269",
                imgUrl = "",
                sourceMode = SourceMode.Bf,
                metadataId = 180183,
            )
        )
        assertEquals(1, repository.getFavourites().first().size)

        // 心形观察只用 Bf 的候选键（元数据锚 + 标题锚）→ 命中（心形亮）
        val bfKeys = FavouriteIdentity.candidateKeys(SourceMode.Bf, 180183, "战车椅子")
        assertTrue(repository.checkFavouriteAny(bfKeys).first())
        // 不会按 Lz 去认这条（不同源各自一条、不跨源合并）
        assertFalse(
            repository.checkFavouriteAny(
                FavouriteIdentity.candidateKeys(SourceMode.Lz, 180183, "战车椅子")
            ).first()
        )

        // 再点心形（Bf 键）→ 取消原条，不会多写一条
        repository.addOrRemoveFavourite(
            Favourite(
                title = "战车椅子",
                detailUrl = "https://hhzyapi.com/api.php/provide/vod/?ac=detail&ids=180183",
                imgUrl = "",
                sourceMode = SourceMode.Bf,
                metadataId = 180183,
            )
        )
        assertTrue("取消后应 0 条（不是新增一条）", repository.getFavourites().first().isEmpty())
    }
}
