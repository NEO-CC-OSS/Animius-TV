package com.lanlinju.animius.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 收藏规范身份（2.1.1 / 06）：只认「源 + 番剧编号」，域名不进身份。
 */
class FavouriteIdentityTest {

    private val cmsA = "https://a.example.com/api.php/provide/vod/?ac=detail&ids=123"
    private val cmsB = "https://b.example.com/api.php/provide/vod/?ac=detail&ids=123"

    @Test
    fun `cms same ids on different domains is the same identity`() {
        assertEquals(
            FavouriteIdentity.canonicalKey(SourceMode.Lz, cmsA),
            FavouriteIdentity.canonicalKey(SourceMode.Lz, cmsB),
        )
        assertEquals("Lz:ids:123", FavouriteIdentity.canonicalKey(SourceMode.Lz, cmsA))
    }

    @Test
    fun `cms relative canonical url also resolves the same identity`() {
        val relative = "/api.php/provide/vod/?ac=detail&ids=123"
        assertEquals(
            "Lz:ids:123",
            FavouriteIdentity.canonicalKey(SourceMode.Lz, relative),
        )
        assertEquals("123", FavouriteIdentity.cmsVodId(relative))
    }

    @Test
    fun `cms different ids or different source are different identities`() {
        assertNotEquals(
            FavouriteIdentity.canonicalKey(SourceMode.Lz, cmsA),
            FavouriteIdentity.canonicalKey(SourceMode.Lz, cmsB.replace("ids=123", "ids=456")),
        )
        assertNotEquals(
            FavouriteIdentity.canonicalKey(SourceMode.Lz, cmsA),
            FavouriteIdentity.canonicalKey(SourceMode.Bf, cmsA),
        )
    }

    @Test
    fun `cms query parameter order and extra params do not change identity`() {
        val reordered = "https://a.example.com/api.php/provide/vod/?ids=123&ac=detail&pg=2"
        assertEquals("Lz:ids:123", FavouriteIdentity.canonicalKey(SourceMode.Lz, reordered))
    }

    @Test
    fun `cms without ids falls back to domainless path with query and does not merge different queries`() {
        val one = FavouriteIdentity.canonicalKey(
            SourceMode.Lz,
            "https://a.example.com/api.php/provide/vod/?ac=detail&wd=foo",
        )
        val sameOtherDomain = FavouriteIdentity.canonicalKey(
            SourceMode.Lz,
            "https://b.example.com/api.php/provide/vod/?ac=detail&wd=foo",
        )
        val other = FavouriteIdentity.canonicalKey(
            SourceMode.Lz,
            "https://a.example.com/api.php/provide/vod/?ac=detail&wd=bar",
        )
        assertEquals(one, sameOtherDomain)
        assertNotEquals(one, other)
        assertTrue(one.startsWith("Lz:path:/api.php/provide/vod?"))
    }

    @Test
    fun `silisili same path with or without domain is the same identity`() {
        val absolute = "https://www.silisili.link/voddetail/123.html"
        val relative = "voddetail/123.html"
        val leadingSlash = "/voddetail/123.html/"
        val doubleSlash = "https://www.silisili.link//voddetail//123.html"
        val expected = "Silisili:path:/voddetail/123.html"
        assertEquals(expected, FavouriteIdentity.canonicalKey(SourceMode.Silisili, absolute))
        assertEquals(expected, FavouriteIdentity.canonicalKey(SourceMode.Silisili, relative))
        assertEquals(expected, FavouriteIdentity.canonicalKey(SourceMode.Silisili, leadingSlash))
        assertEquals(expected, FavouriteIdentity.canonicalKey(SourceMode.Silisili, doubleSlash))
    }

    @Test
    fun `silisili different path is a different identity`() {
        assertNotEquals(
            FavouriteIdentity.canonicalKey(SourceMode.Silisili, "/voddetail/123.html"),
            FavouriteIdentity.canonicalKey(SourceMode.Silisili, "/voddetail/456.html"),
        )
    }

    @Test
    fun `empty detail url gives empty identity`() {
        assertEquals("", FavouriteIdentity.canonicalKey(SourceMode.Lz, ""))
        assertEquals("", FavouriteIdentity.canonicalKey(SourceMode.Silisili, "   "))
    }

    @Test
    fun `request target for cms is built from source and vod id without domain`() {
        assertEquals(
            "/api.php/provide/vod/?ac=detail&ids=123",
            FavouriteIdentity.requestTarget(SourceMode.Lz, "Lz:ids:123", cmsA),
        )
        // key 丢失时仍能从旧地址里抽出编号
        assertEquals(
            "/api.php/provide/vod/?ac=detail&ids=123",
            FavouriteIdentity.requestTarget(SourceMode.Lz, "", cmsA),
        )
    }

    @Test
    fun `request target for silisili is the normalized path without domain`() {
        assertEquals(
            "/voddetail/123.html",
            FavouriteIdentity.requestTarget(
                SourceMode.Silisili,
                "Silisili:path:/voddetail/123.html",
                "https://www.silisili.link/voddetail/123.html",
            ),
        )
    }

    @Test
    fun `cms vod id rejects non numeric ids`() {
        assertNull(
            FavouriteIdentity.cmsVodId("https://a.example.com/api.php/provide/vod/?ac=detail&ids=abc"),
        )
    }
}
