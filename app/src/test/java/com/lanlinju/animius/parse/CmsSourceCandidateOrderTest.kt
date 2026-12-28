package com.lanlinju.animius.parse

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 采集源候选域名顺序（2.1.1 / 10 候选重排）。
 *
 * 为什么读源码文本而不是直接 `MdSource.CANDIDATE_DOMAINS`：`*Source` 是 Kotlin `object`，
 * 初始化时会读 Android 偏好（`getDefaultDomain()`），JVM 单测里会 `ExceptionInInitializerError`。
 * 这里按 `source_watch.py` 同一套正则读 `CANDIDATE_DOMAINS = listOf(...)`，口径一致。
 *
 * 顺序只影响首包快慢（07：首选先发，其余 500 ms / 冷却延迟并发接上），不改成功率。
 */
class CmsSourceCandidateOrderTest {

    private fun domainsOf(appFile: String): List<String> {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        var file: File? = null
        while (dir != null) {
            val f = File(dir, "src/main/java/com/lanlinju/animius/data/remote/parse/$appFile")
            if (f.isFile) {
                file = f
                break
            }
            dir = dir.parentFile
        }
        val text = requireNotNull(file) {
            "找不到 $appFile（user.dir=${System.getProperty("user.dir")}）"
        }.readText()
        val m = Regex("CANDIDATE_DOMAINS\\s*(?::\\s*List<String>)?\\s*=\\s*listOf\\s*\\((.*?)\\)", RegexOption.DOT_MATCHES_ALL)
            .find(text) ?: error("$appFile 里没有 CANDIDATE_DOMAINS = listOf(...)")
        return Regex("\"(https?://[^\"]+)\"").findAll(m.groupValues[1]).map { it.groupValues[1] }.toList()
    }

    private fun norm(list: List<String>) = list.map { it.trim().trimEnd('/').lowercase() }

    @Test
    fun `md puts hhzyapi first and guangsuapi second with the flaky domains last`() {
        val d = norm(domainsOf("MdSource.kt"))
        assertEquals("https://hhzyapi.com", d[0])
        assertEquals("https://api.guangsuapi.com", d[1])
        assertTrue("apibdzy 仍保留（末位，可能恢复）", "https://api.apibdzy.com" in d)
        assertTrue("mdzyapi 老域名仍保留（末位）", "https://www.mdzyapi.com" in d)
        assertEquals("https://api.apibdzy.com", d[d.size - 2])
        assertEquals("https://www.mdzyapi.com", d[d.size - 1])
    }

    @Test
    fun `bf puts guangsuapi first and hhzyapi second so it has two working candidates`() {
        val d = norm(domainsOf("BfSource.kt"))
        assertEquals("https://api.guangsuapi.com", d[0])
        assertEquals("https://hhzyapi.com", d[1])
        assertTrue("apibdzy 仍保留（末位）", "https://api.apibdzy.com" in d)
        assertTrue("bfzyapi 老域名仍保留（末位）", "https://bfzyapi.com" in d)
        assertEquals("https://api.apibdzy.com", d[d.size - 2])
        assertEquals("https://bfzyapi.com", d[d.size - 1])
    }

    @Test
    fun `lz order is unchanged`() {
        assertEquals(
            listOf(
                "https://hhzyapi.com",
                "https://api.guangsuapi.com",
                "https://cj.lziapi.com",
            ),
            norm(domainsOf("LzSource.kt")),
        )
    }

    @Test
    fun `candidate lists have no duplicates and no blank entries`() {
        listOf("LzSource.kt", "BfSource.kt", "MdSource.kt").forEach { f ->
            val d = domainsOf(f)
            assertEquals("$f 候选不能有重复", d.size, d.distinct().size)
            assertTrue("$f 候选不能有空项", d.all { it.isNotBlank() })
        }
    }
}
