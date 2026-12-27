package com.lanlinju.animius.data.local.database

import com.lanlinju.animius.util.SourceMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 收藏表 3→4 迁移的合并规则（纯函数，JVM 单测）：
 * 从旧 detail_url 回填规范身份；同一身份多条合并为一条，保留最早时间、最新展示字段。
 */
class FavouriteMigrationPlanTest {

    private fun row(
        id: Long,
        detailUrl: String,
        createdAt: Long,
        title: String = "标题$id",
        img: String = "img$id",
        source: SourceMode = SourceMode.Lz,
    ) = FavouriteMigrationPlan.LegacyFavourite(
        favouriteId = id,
        title = title,
        detailUrl = detailUrl,
        imgUrl = img,
        source = source.name,
        createdAt = createdAt,
    )

    @Test
    fun `same cms ids on different domains merge into one keeping earliest time and latest fields`() {
        val a = row(
            id = 1,
            detailUrl = "https://a.example.com/api.php/provide/vod/?ac=detail&ids=123",
            createdAt = 100,
            title = "旧标题",
            img = "old-img",
        )
        val b = row(
            id = 2,
            detailUrl = "https://b.example.com/api.php/provide/vod/?ac=detail&ids=123",
            createdAt = 200,
            title = "新标题",
            img = "new-img",
        )
        val merged = FavouriteMigrationPlan.merge(listOf(b, a))
        assertEquals(1, merged.size)
        val item = merged.single()
        assertEquals("Lz:ids:123", item.canonicalKey)
        assertEquals(100, item.createdAt)
        assertEquals("新标题", item.title)
        assertEquals("new-img", item.imgUrl)
        assertEquals(b.detailUrl, item.detailUrl)
        assertEquals(1, item.favouriteId)
    }

    @Test
    fun `different ids are not merged`() {
        val merged = FavouriteMigrationPlan.merge(
            listOf(
                row(1, "https://a.example.com/api.php/provide/vod/?ac=detail&ids=123", 100),
                row(2, "https://a.example.com/api.php/provide/vod/?ac=detail&ids=456", 200),
            )
        )
        assertEquals(2, merged.size)
        assertEquals(setOf("Lz:ids:123", "Lz:ids:456"), merged.map { it.canonicalKey }.toSet())
    }

    @Test
    fun `same url under different sources is not merged`() {
        val url = "https://a.example.com/api.php/provide/vod/?ac=detail&ids=123"
        val merged = FavouriteMigrationPlan.merge(
            listOf(
                row(1, url, 100, source = SourceMode.Lz),
                row(2, url, 200, source = SourceMode.Bf),
            )
        )
        assertEquals(2, merged.size)
    }

    @Test
    fun `silisili same path on different domains is merged`() {
        val merged = FavouriteMigrationPlan.merge(
            listOf(
                row(
                    1,
                    "https://a.silisili.link/voddetail/123.html",
                    100,
                    source = SourceMode.Silisili,
                ),
                row(
                    2,
                    "https://b.silisili.link/voddetail/123.html",
                    200,
                    source = SourceMode.Silisili,
                ),
            )
        )
        assertEquals(1, merged.size)
        assertEquals("Silisili:path:/voddetail/123.html", merged.single().canonicalKey)
        assertEquals(100, merged.single().createdAt)
        assertEquals(1, merged.single().favouriteId)
        assertEquals("标题2", merged.single().title) // 展示字段取最新一条
        assertTrue(merged.single().detailUrl.contains("b.silisili.link"))
    }

    @Test
    fun `single row is preserved`() {
        val only = row(5, "https://a.example.com/api.php/provide/vod/?ac=detail&ids=7", 50)
        val merged = FavouriteMigrationPlan.merge(listOf(only))
        assertEquals(1, merged.size)
        val item = merged.single()
        assertEquals(5, item.favouriteId)
        assertEquals(50, item.createdAt)
        assertEquals(only.title, item.title)
        assertEquals(only.detailUrl, item.detailUrl)
        assertEquals("Lz:ids:7", item.canonicalKey)
    }

    @Test
    fun `same created time uses larger id as newest fields and smallest id as kept row`() {
        val first = row(3, "https://a.example.com/api.php/provide/vod/?ac=detail&ids=1", 100, title = "A")
        val second = row(9, "https://b.example.com/api.php/provide/vod/?ac=detail&ids=1", 100, title = "B")
        val item = FavouriteMigrationPlan.merge(listOf(second, first)).single()
        assertEquals(3, item.favouriteId)
        assertEquals(100, item.createdAt)
        assertEquals("B", item.title)
        assertEquals(second.detailUrl, item.detailUrl)
    }

    @Test
    fun `empty detail url still yields non empty identity`() {
        val merged = FavouriteMigrationPlan.merge(
            listOf(
                row(1, "", 100),
                row(2, "", 200, source = SourceMode.Bf),
            )
        )
        assertEquals(2, merged.size)
        assertTrue(merged.all { it.canonicalKey.isNotBlank() })
    }
}
