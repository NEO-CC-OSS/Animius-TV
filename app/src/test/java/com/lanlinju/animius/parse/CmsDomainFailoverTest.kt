package com.lanlinju.animius.parse

import com.lanlinju.animius.data.remote.parse.CmsDomainException
import com.lanlinju.animius.data.remote.parse.CmsDomainFailover
import com.lanlinju.animius.data.remote.parse.CmsDomainPolicy
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 采集源域名顺延（2026-10-23 任务 B）。
 *
 * 覆盖：
 * - 任何失败（连接超时 / 连接重置 / DNS 失败 / 非 JSON 挑战页 / 读超时）都换下一个候选；
 * - 总耗时由上层 10 s 预算封顶，连接阶段超时在 CmsSource 收紧到 3 s；
 * - 最多顺延 2 个候选；
 * - 首批全挂后给一次「二次机会」（远程清单），额外候选仍受限；
 * - 全失败抛 [CmsDomainException]，消息带「已尝试哪些域名」，第一句是用户能看懂的文案。
 */
class CmsDomainFailoverTest {

    private val okBody = """{"code":1,"list":[]}"""

    private fun failover() = CmsDomainFailover(modeTag = "Lz", log = {})

    @Test
    fun `fast failure falls back to next candidate`() = runBlocking {
        val calls = mutableListOf<String>()
        val outcome = failover().fetch(
            domains = listOf("https://a.com", "https://b.com", "https://c.com"),
            fetch = { domain ->
                calls += domain
                if (domain == "https://a.com") throw IOException("Connection reset")
                okBody
            },
        )
        assertEquals("https://b.com", outcome.domain)
        assertEquals(listOf("https://a.com", "https://b.com"), calls)
        assertEquals(listOf("https://a.com", "https://b.com"), outcome.tried)
        assertEquals(okBody, outcome.body)
    }

    @Test
    fun `dns failure also falls back`() = runBlocking {
        val outcome = failover().fetch(
            domains = listOf("https://dead.com", "https://alive.com"),
            fetch = { domain ->
                if (domain == "https://dead.com") throw UnknownHostException("dead.com")
                okBody
            },
        )
        assertEquals("https://alive.com", outcome.domain)
    }

    @Test
    fun `non json challenge page counts as fast failure and falls back`() = runBlocking {
        val calls = mutableListOf<String>()
        val outcome = failover().fetch(
            domains = listOf("https://a.com", "https://b.com"),
            fetch = { domain ->
                calls += domain
                if (domain == "https://a.com") "<html>challenge</html>" else okBody
            },
        )
        assertEquals("https://b.com", outcome.domain)
        assertEquals(2, calls.size)
    }

    @Test
    fun `timeout falls back to next candidate`() = runBlocking {
        val calls = mutableListOf<String>()
        val outcome = failover().fetch(
            domains = listOf("https://a.com", "https://b.com"),
            fetch = { domain ->
                calls += domain
                if (domain == "https://a.com") throw SocketTimeoutException("connect timed out")
                okBody
            },
        )
        // 不同设备可连通的域名不同：A 域名超时也必须试 B（2026-12-13 起）
        assertEquals("https://b.com", outcome.domain)
        assertEquals(listOf("https://a.com", "https://b.com"), calls)
    }

    @Test
    fun `fallback stops after two candidates`() {
        val calls = mutableListOf<String>()
        val error = assertThrows(CmsDomainException::class.java) {
            runBlocking {
                failover().fetch(
                    domains = listOf(
                        "https://a.com",
                        "https://b.com",
                        "https://c.com",
                        "https://d.com",
                    ),
                    fetch = { domain ->
                        calls += domain
                        throw IOException("Connection reset")
                    },
                )
            }
        }
        // 首个 + 最多 2 个顺延候选
        assertEquals(listOf("https://a.com", "https://b.com", "https://c.com"), calls)
        assertFalse(error.message!!.contains("d.com"))
    }

    @Test
    fun `remote candidates are tried after first round exhausted`() = runBlocking {
        var exhausted = 0
        val outcome = failover().fetch(
            domains = listOf("https://a.com", "https://b.com", "https://c.com"),
            fetch = { domain ->
                if (domain == "https://remote.com") okBody else throw IOException("reset")
            },
            onExhausted = { tried ->
                exhausted++
                assertEquals(setOf("https://a.com", "https://b.com", "https://c.com"), tried)
                listOf("https://remote.com")
            },
        )
        assertEquals("https://remote.com", outcome.domain)
        assertEquals(1, exhausted)
        assertEquals(4, outcome.tried.size)
    }

    @Test
    fun `cached domain is used on the second chance`() = runBlocking {
        // 场景：内置两个域名全挂，清单缓存里有一个新域名（CmsSource.remoteDomains 的行为）
        val builtIn = listOf("https://bfzyapi.com", "https://app.bfzyapi.com")
        val cached = listOf("https://new.bfzyapi.com")
        val outcome = failover().fetch(
            domains = builtIn,
            fetch = { domain ->
                if (domain in cached) okBody else throw IOException("Connection reset")
            },
            onExhausted = { tried ->
                if (!CmsDomainPolicy.shouldPullRemote(tried, builtIn)) {
                    emptyList()
                } else {
                    cached.filterNot { it in tried }
                }
            },
        )
        assertEquals("https://new.bfzyapi.com", outcome.domain)
        assertEquals(3, outcome.tried.size)
    }

    @Test
    fun `exhausted callback crash does not escape`() {
        val error = assertThrows(CmsDomainException::class.java) {
            runBlocking {
                failover().fetch(
                    domains = listOf("https://a.com"),
                    fetch = { throw IOException("Connection reset") },
                    // 非 Exception 的 Throwable 也不能穿透（拉清单只是增益）
                    onExhausted = { throw AssertionError("boom") },
                )
            }
        }
        assertTrue(error.message!!.contains("播放源域名可能已失效"))
    }

    @Test
    fun `on exhausted is not called when first candidate works`() = runBlocking {
        var exhausted = 0
        val outcome = failover().fetch(
            domains = listOf("https://a.com"),
            fetch = { okBody },
            onExhausted = {
                exhausted++
                emptyList()
            },
        )
        assertEquals("https://a.com", outcome.domain)
        assertEquals(0, exhausted)
    }

    @Test
    fun `error message lists every tried domain`() {
        val error = assertThrows(CmsDomainException::class.java) {
            runBlocking {
                failover().fetch(
                    domains = listOf("https://cj.lziapi.com", "https://backup.example.com"),
                    fetch = { throw IOException("Connection reset") },
                )
            }
        }
        val message = error.message.orEmpty()
        assertTrue(message.startsWith("播放源域名可能已失效，可在设置里修改域名"))
        assertTrue(message.contains("cj.lziapi.com"))
        assertTrue(message.contains("backup.example.com"))
    }
}
