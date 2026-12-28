package com.lanlinju.animius.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 收藏规范身份（2.1.1 / 09「元数据锚点」）：
 * key = 源 + 作品锚点（元数据 id 优先 `m:<id>`，否则归一化标题 `t:<标题锚>`），不含域名 / vod_id。
 */
class FavouriteIdentityTest {

    // ------------------------------------------------------------ 实测事实：同番不同域名 vod_id 不同

    @Test
    fun `same work on different cms domains is one identity when the metadata id is known`() {
        // 战车椅子：hhzyapi 180183 / guangsuapi 220269 / apibdzy 51454（2026-12-28 实测）
        val key = FavouriteIdentity.canonicalKey(SourceMode.Lz, 180183, "战车椅子")
        assertEquals("Lz|m:180183", key)
        // 同一部番在另一个域名（不同 vod_id）下，元数据 id 相同 → 同一个 key
        assertEquals(key, FavouriteIdentity.canonicalKey(SourceMode.Lz, 180183, "战车椅子"))
        // key 里没有 vod_id / 域名
        assertFalse(key.contains("ids"))
        assertFalse(key.contains("http"))
    }

    @Test
    fun `metadata entry and source entry of the same work get the same key`() {
        // 元数据入口：路由带 metadataId；源站入口：详情加载后按标题反查元数据得同一个 id
        val metadataEntry = FavouriteIdentity.canonicalKey(SourceMode.Lz, 390200, "葬送的芙莉莲 第二季")
        val sourceEntry = FavouriteIdentity.canonicalKey(SourceMode.Lz, 390200, "葬送的芙莉莲 第二季")
        assertEquals("Lz|m:390200", metadataEntry)
        assertEquals(metadataEntry, sourceEntry)
    }

    @Test
    fun `different sources stay separate even for the same metadata id`() {
        assertNotEquals(
            FavouriteIdentity.canonicalKey(SourceMode.Lz, 390200, "葬送的芙莉莲"),
            FavouriteIdentity.canonicalKey(SourceMode.Bf, 390200, "葬送的芙莉莲"),
        )
    }

    // ------------------------------------------------------------ 标题锚（没有元数据时）

    @Test
    fun `title anchor normalizes spaces punctuation full width and case`() {
        val base = FavouriteIdentity.titleAnchor("葬送的芙莉莲")
        assertEquals("t:葬送的芙莉莲|s1", base) // 无季标 = 第一季
        assertEquals(base, FavouriteIdentity.titleAnchor("  葬送的芙莉莲 "))
        assertEquals(base, FavouriteIdentity.titleAnchor("葬送的芙莉莲！"))
        assertEquals(base, FavouriteIdentity.titleAnchor("葬送的芙莉莲 S1"))
    }

    @Test
    fun `title anchor strips episode range and noise suffixes from cms titles`() {
        val base = FavouriteIdentity.titleAnchor("葬送的芙莉莲")
        assertEquals(base, FavouriteIdentity.titleAnchor("葬送的芙莉莲 第一季 01-12 全集"))
        assertEquals(base, FavouriteIdentity.titleAnchor("葬送的芙莉莲 无修版"))
        assertEquals(base, FavouriteIdentity.titleAnchor("葬送的芙莉莲 第一季 全集 无修 高清"))
    }

    @Test
    fun `year range is not mistaken for an episode range`() {
        // 数字边界：2024-2025 是年份范围，不能像 01-12 那样被剥掉
        assertEquals("t:某番20242025|s1", FavouriteIdentity.titleAnchor("某番 2024-2025"))
        assertEquals("t:某番|s1", FavouriteIdentity.titleAnchor("某番 01-12"))
    }

    @Test
    fun `same name with a different year ova or remake is not merged`() {
        val base = FavouriteIdentity.titleAnchor("某番")
        assertNotEquals(base, FavouriteIdentity.titleAnchor("某番(2023)"))
        assertEquals("t:某番|s1|y2023", FavouriteIdentity.titleAnchor("某番(2023)"))
        assertNotEquals(base, FavouriteIdentity.titleAnchor("某番 OVA"))
        assertNotEquals(base, FavouriteIdentity.titleAnchor("某番 重制版"))
    }

    @Test
    fun `title anchor keeps the season apart so different seasons never merge`() {
        val s1 = FavouriteIdentity.titleAnchor("葬送的芙莉莲 第一季")
        val s2 = FavouriteIdentity.titleAnchor("葬送的芙莉莲 第二季")
        val s2Alt = FavouriteIdentity.titleAnchor("葬送的芙莉莲 Season 2")
        val s2Short = FavouriteIdentity.titleAnchor("葬送的芙莉莲 S2")
        val plain = FavouriteIdentity.titleAnchor("葬送的芙莉莲")
        assertEquals("t:葬送的芙莉莲|s1", s1)
        assertEquals("t:葬送的芙莉莲|s2", s2)
        assertEquals(s2, s2Alt)
        assertEquals(s2, s2Short)
        assertEquals("没写季标 = 第一季（与 TitleMatcher.seasonCompatible 同口径）", s1, plain)
        assertNotEquals(s1, s2)
        assertNotEquals(plain, s2)
    }

    @Test
    fun `title anchor marks movies and the final season`() {
        assertEquals("t:某番剧场版|movie", FavouriteIdentity.titleAnchor("某番 剧场版"))
        assertEquals("t:某番|final", FavouriteIdentity.titleAnchor("某番 最终季"))
    }

    @Test
    fun `title anchor is null when nothing is left after normalization`() {
        assertNull(FavouriteIdentity.titleAnchor(""))
        assertNull(FavouriteIdentity.titleAnchor("   "))
        assertNull(FavouriteIdentity.titleAnchor("！！！"))
    }

    @Test
    fun `key falls back to the title anchor when metadata id is unknown`() {
        assertEquals(
            "Lz|t:葬送的芙莉莲|s2",
            FavouriteIdentity.canonicalKey(SourceMode.Lz, 0, "葬送的芙莉莲 第二季"),
        )
    }

    @Test
    fun `no title and no metadata id means no identity`() {
        assertEquals("", FavouriteIdentity.canonicalKey(SourceMode.Lz, 0, "   "))
        assertEquals("", FavouriteIdentity.canonicalKey(SourceMode.Silisili, 0, ""))
    }

    @Test
    fun `works that merely share a title stay apart when their metadata ids differ`() {
        assertNotEquals(
            FavouriteIdentity.canonicalKey(SourceMode.Lz, 111, "同名番"),
            FavouriteIdentity.canonicalKey(SourceMode.Lz, 222, "同名番"),
        )
    }

    @Test
    fun `unknown fallback key is non blank and unique per row`() {
        assertEquals("Lz|u:7", FavouriteIdentity.unknownKey(SourceMode.Lz, 7))
        assertNotEquals(
            FavouriteIdentity.unknownKey(SourceMode.Lz, 7),
            FavouriteIdentity.unknownKey(SourceMode.Lz, 8),
        )
        assertTrue(FavouriteIdentity.isAnchoredKey(FavouriteIdentity.unknownKey(SourceMode.Lz, 7)))
    }

    @Test
    fun `candidate keys contain the metadata anchor and the title anchor`() {
        val keys = FavouriteIdentity.candidateKeys(SourceMode.Lz, 180183, "战车椅子")
        assertEquals(listOf("Lz|m:180183", "Lz|t:战车椅子|s1"), keys)
        // 没有元数据 id 就只有标题锚键
        assertEquals(
            listOf("Lz|t:战车椅子|s1"),
            FavouriteIdentity.candidateKeys(SourceMode.Lz, 0, "战车椅子"),
        )
        // 算不出标题时只剩元数据键；都算不出为空
        assertEquals(
            listOf("Lz|m:180183"),
            FavouriteIdentity.candidateKeys(SourceMode.Lz, 180183, "   "),
        )
        assertTrue(FavouriteIdentity.candidateKeys(SourceMode.Lz, 0, "   ").isEmpty())
    }
    // ------------------------------------------------------------ 解析

    @Test
    fun `key parsing helpers read back mode anchor and metadata id`() {
        val meta = "Lz|m:390200"
        assertEquals(SourceMode.Lz, FavouriteIdentity.modeOf(meta))
        assertEquals("m:390200", FavouriteIdentity.anchorOf(meta))
        assertEquals(390200L, FavouriteIdentity.metadataIdOf(meta))
        assertTrue(FavouriteIdentity.isAnchoredKey(meta))
        assertFalse(FavouriteIdentity.isLegacyKey(meta))

        val title = "Lz|t:葬送的芙莉莲|s2"
        assertEquals(SourceMode.Lz, FavouriteIdentity.modeOf(title))
        assertNull(FavouriteIdentity.metadataIdOf(title))
        assertTrue(FavouriteIdentity.isAnchoredKey(title))

        assertNull(FavouriteIdentity.modeOf("garbage"))
        assertEquals("", FavouriteIdentity.anchorOf("garbage"))
        assertNull(FavouriteIdentity.metadataIdOf("Lz|t:葬送的芙莉莲"))
    }

    // ------------------------------------------------------------ 06 旧格式（只给迁移 / 旧 key 兼容）

    @Test
    fun `legacy cms key keeps the old source plus vod id shape`() {
        assertEquals(
            "Lz:ids:123",
            FavouriteIdentity.legacyKey(
                SourceMode.Lz,
                "https://a.example.com/api.php/provide/vod/?ac=detail&ids=123",
            ),
        )
        assertEquals("123", FavouriteIdentity.legacyCmsVodId("/api.php/provide/vod/?ac=detail&ids=123"))
        assertNull(
            FavouriteIdentity.legacyCmsVodId("https://a.example.com/api.php/provide/vod/?ac=detail&ids=abc"),
        )
    }

    @Test
    fun `legacy key for non cms sources is the normalized path without domain`() {
        assertEquals(
            "Silisili:path:/voddetail/123.html",
            FavouriteIdentity.legacyKey(SourceMode.Silisili, "https://www.silisili.link/voddetail/123.html"),
        )
        assertEquals(
            "/voddetail/123.html",
            FavouriteIdentity.normalizedPath("voddetail/123.html"),
        )
    }

    @Test
    fun `old keys are recognized as legacy and not as anchored keys`() {
        assertTrue(FavouriteIdentity.isLegacyKey("Lz:ids:123"))
        assertTrue(FavouriteIdentity.isLegacyKey("Silisili:path:/voddetail/123.html"))
        assertFalse(FavouriteIdentity.isLegacyKey("Lz|m:123"))
        assertFalse(FavouriteIdentity.isAnchoredKey("Lz:ids:123"))
    }

    /**
     * 在用源的分类期望被钉死：当前 CmsSource 子类只有 Lz/Bf/Md（其余 selectable 只有 Silisili）。
     */
    @Test
    fun `selectable sources have explicit identity classification`() {
        val selectable = SourceMode.entries.filter { it.selectable }.toSet()
        assertEquals(
            setOf(SourceMode.Lz, SourceMode.Bf, SourceMode.Md),
            selectable.filter { FavouriteIdentity.isCms(it) }.toSet(),
        )
        assertEquals(
            setOf(SourceMode.Silisili),
            selectable.filterNot { FavouriteIdentity.isCms(it) }.toSet(),
        )
    }
}
