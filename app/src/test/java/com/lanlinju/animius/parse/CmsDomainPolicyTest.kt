package com.lanlinju.animius.parse

import com.lanlinju.animius.data.remote.parse.CmsDomainPolicy
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 采集源域名策略（纯函数，2026-10-23 任务 B / C②）。
 *
 * 覆盖：候选顺序与去重、域名合法性校验、JSON 判定、绝对地址 → 请求路径。
 */
class CmsDomainPolicyTest {

    @Test
    fun `candidate order is user then cache then builtin`() {
        val ordered = CmsDomainPolicy.orderedDomains(
            userDomain = "https://my.example.com/",
            cached = listOf("https://cached.example.com"),
            builtIn = listOf("https://cj.lziapi.com/", "https://cached.example.com/"),
        )
        assertEquals(
            listOf(
                "https://my.example.com",
                "https://cached.example.com",
                "https://cj.lziapi.com",
            ),
            ordered,
        )
    }

    @Test
    fun `blank user domain is ignored`() {
        val ordered = CmsDomainPolicy.orderedDomains(
            userDomain = "   ",
            cached = emptyList(),
            builtIn = listOf("https://cj.lziapi.com/"),
        )
        assertEquals(listOf("https://cj.lziapi.com"), ordered)
    }

    @Test
    fun `first round keeps current user and builtin and never the cache`() {
        // 2026-10-23 审查 must-fix：清单缓存不得进首轮，否则会吃光预算、内置永远试不到
        val round = CmsDomainPolicy.firstRoundCandidates(
            current = "https://last-ok.example.com/",
            userDomain = "https://mine.example.com/",
            builtIn = listOf("https://cj.lziapi.com/"),
        )
        assertEquals(
            listOf(
                "https://last-ok.example.com",
                "https://mine.example.com",
                "https://cj.lziapi.com",
            ),
            round,
        )
    }

    @Test
    fun `remote list is pulled when builtin tried or budget exhausted`() {
        val builtIn = listOf("https://bfzyapi.com/", "https://app.bfzyapi.com/")
        // 内置没试完、预算也没耗尽 → 不拉
        assertFalse(CmsDomainPolicy.shouldPullRemote(setOf("https://x.com"), builtIn))
        // 内置试完 → 拉
        assertTrue(
            CmsDomainPolicy.shouldPullRemote(
                setOf("https://bfzyapi.com", "https://app.bfzyapi.com"),
                builtIn,
            ),
        )
        // 预算耗尽（当前 + 自定义 + 1 个内置 = 3 次）→ 拉（即使内置没试完）
        assertTrue(
            CmsDomainPolicy.shouldPullRemote(
                setOf("https://current.com", "https://mine.com", "https://bfzyapi.com"),
                builtIn,
            ),
        )
    }

    @Test
    fun `valid domains are accepted`() {
        assertEquals(
            "https://cj.lziapi.com",
            CmsDomainPolicy.normalizeDomain("https://cj.lziapi.com/"),
        )
        assertEquals(
            "https://sub.example.co",
            CmsDomainPolicy.normalizeDomain("  https://SUB.example.co/  "),
        )
        assertEquals("https://1.2.3.4", CmsDomainPolicy.normalizeDomain("https://1.2.3.4/"))
    }

    @Test
    fun `invalid domains are rejected`() {
        val invalid = listOf(
            null,
            "",
            "http://plain-http.com/",
            "https://",
            "https://bad_host.com/",
            "https://a.com/api/",
            "https://a.com:8080/",
            "https://999.1.1.1/",
            "https://localhost/",
            "https:// user@example.com/",
        )
        invalid.forEach { raw ->
            assertNull("应当拒绝：$raw", CmsDomainPolicy.normalizeDomain(raw))
        }
    }

    @Test
    fun `json detection skips bom and whitespace`() {
        assertTrue(CmsDomainPolicy.looksLikeJsonObject("""{"list":[]}"""))
        assertTrue(CmsDomainPolicy.looksLikeJsonObject("\uFEFF \n{\"list\":[]}"))
        assertFalse(CmsDomainPolicy.looksLikeJsonObject("<html>challenge</html>"))
        assertFalse(CmsDomainPolicy.looksLikeJsonObject("404: Not Found"))
    }

    @Test
    fun `request target keeps path and query`() {
        assertEquals(
            "/api.php/provide/vod/?ac=detail&ids=123",
            CmsDomainPolicy.requestTarget(
                "https://cj.lziapi.com/api.php/provide/vod/?ac=detail&ids=123",
            ),
        )
        assertEquals(
            "/api.php/provide/vod/",
            CmsDomainPolicy.requestTarget("https://cj.lziapi.com/api.php/provide/vod/"),
        )
        assertNull(CmsDomainPolicy.requestTarget("not a url"))
    }

    // ------------------------------------------------------------ 2.1.1 / 09 P1：详情编号是域名私有的

    @Test
    fun `originOf returns scheme and host for absolute urls and null for relative ones`() {
        assertEquals(
            "https://hhzyapi.com",
            CmsDomainPolicy.originOf("https://hhzyapi.com/api.php/provide/vod/?ac=detail&ids=180183"),
        )
        assertEquals("http://a.example.com", CmsDomainPolicy.originOf("http://A.Example.com/x?id=1"))
        assertNull(CmsDomainPolicy.originOf("/api.php/provide/vod/?ac=detail&ids=180183"))
        assertNull(CmsDomainPolicy.originOf(""))
    }

    @Test
    fun `idsOf extracts the cms vod id and rejects non numeric values`() {
        assertEquals(
            "180183",
            CmsDomainPolicy.idsOf("https://hhzyapi.com/api.php/provide/vod/?ac=detail&ids=180183"),
        )
        assertEquals(
            "220269",
            CmsDomainPolicy.idsOf("/api.php/provide/vod/?ids=220269&ac=detail"),
        )
        assertNull(CmsDomainPolicy.idsOf("https://hhzyapi.com/api.php/provide/vod/?ac=detail&ids=abc"))
        assertNull(CmsDomainPolicy.idsOf("https://hhzyapi.com/api.php/provide/vod/?ac=detail"))
    }
}
