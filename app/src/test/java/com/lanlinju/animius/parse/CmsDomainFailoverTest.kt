package com.lanlinju.animius.parse

import com.lanlinju.animius.data.remote.parse.CmsDomainException
import com.lanlinju.animius.data.remote.parse.CmsDomainFailover
import com.lanlinju.animius.data.remote.parse.CmsDomainPolicy
import com.lanlinju.animius.data.remote.parse.CmsResponseValidator
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Collections
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 采集源域名顺延（2.1.1 / 06 改造）。
 *
 * 覆盖：
 * - 任何失败（连接超时 / 连接重置 / DNS 失败 / 非 JSON / 结构不符 / 读超时）都换下一个候选；
 * - 同一请求内**所有候选**都有机会（不再因 3 次上限漏掉内置域名）；
 * - 首选先发、其余候选稍后并发接上，首选成功时不再发其他请求；
 * - 首批全挂后给一次「二次机会」（远程清单）；
 * - 全失败抛 [CmsDomainException]，消息带「已尝试哪些域名」；
 * - 搜索空 list 合法、详情空 list 视为该域名失败；
 * - 并发请求各自返回自己的实际成功域名，不串域名。
 */
class CmsDomainFailoverTest {

    private val okBody = """{"code":1,"list":[]}"""

    private fun failover(staggerMs: Long = 0L) =
        CmsDomainFailover(modeTag = "Lz", log = {}, secondaryStaggerMs = staggerMs)

    @Test
    fun `fast failure falls back to next candidate`() = runBlocking {
        val calls = mutableListOf<String>()
        val outcome = failover().fetch(
            domains = listOf("https://a.com", "https://b.com"),
            fetch = { domain ->
                synchronized(calls) { calls += domain }
                if (domain == "https://a.com") throw IOException("Connection reset")
                okBody
            },
        )
        assertEquals("https://b.com", outcome.domain)
        assertTrue(calls.containsAll(listOf("https://a.com", "https://b.com")))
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
    fun `non json challenge page counts as failure and falls back`() = runBlocking {
        val outcome = failover().fetch(
            domains = listOf("https://a.com", "https://b.com"),
            fetch = { domain ->
                if (domain == "https://a.com") "<html>challenge</html>" else okBody
            },
        )
        assertEquals("https://b.com", outcome.domain)
    }

    @Test
    fun `timeout falls back to next candidate`() = runBlocking {
        val outcome = failover().fetch(
            domains = listOf("https://a.com", "https://b.com"),
            fetch = { domain ->
                if (domain == "https://a.com") throw SocketTimeoutException("connect timed out")
                okBody
            },
        )
        // 不同设备可连通的域名不同：A 域名超时也必须试 B
        assertEquals("https://b.com", outcome.domain)
    }

    @Test
    fun `all candidates are tried and the last builtin still gets a chance`() = runBlocking {
        val builtIn = listOf(
            "https://hhzyapi.com",
            "https://api.guangsuapi.com",
            "https://cj.lziapi.com",
        )
        val user = "https://mine.example.com"
        // 自定义域名 + 内置 3 个：前三个失败，第 4 个仍会被尝试并成功（旧实现 3 次上限会漏掉）
        val candidates = CmsDomainPolicy.firstRoundCandidates(
            current = user,
            userDomain = user,
            builtIn = builtIn,
        )
        assertEquals(listOf(user) + builtIn, candidates)
        val calls = mutableListOf<String>()
        val outcome = failover().fetch(
            domains = candidates,
            fetch = { domain ->
                synchronized(calls) { calls += domain }
                if (domain == "https://cj.lziapi.com") okBody else throw IOException("reset")
            },
        )
        assertEquals("https://cj.lziapi.com", outcome.domain)
        assertTrue(calls.containsAll(candidates))
        assertTrue(outcome.tried.containsAll(candidates))
    }

    @Test
    fun `preferred candidate succeeds without firing the rest`() = runBlocking {
        val calls = mutableListOf<String>()
        val outcome = failover(staggerMs = 100L).fetch(
            domains = listOf("https://a.com", "https://b.com", "https://c.com"),
            fetch = { domain ->
                synchronized(calls) { calls += domain }
                okBody
            },
        )
        assertEquals("https://a.com", outcome.domain)
        assertEquals(listOf("https://a.com"), calls)
    }

    @Test
    fun `a flaky preferred domain falls back now and is not permanently pinned`() = runBlocking {
        // 第一次：A 挂、B 可用
        val first = failover().fetch(
            domains = listOf("https://a.com", "https://b.com"),
            fetch = { domain ->
                if (domain == "https://a.com") throw IOException("flaky") else okBody
            },
        )
        assertEquals("https://b.com", first.domain)
        // 第二次（A 恢复）：候选仍包含 A，A 能重新成为本次成功域名
        val second = failover().fetch(
            domains = listOf("https://b.com", "https://a.com"),
            fetch = { domain ->
                if (domain == "https://b.com") throw IOException("down now") else okBody
            },
        )
        assertEquals("https://a.com", second.domain)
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
                assertEquals(
                    setOf("https://a.com", "https://b.com", "https://c.com"),
                    tried,
                )
                listOf("https://remote.com")
            },
        )
        assertEquals("https://remote.com", outcome.domain)
        assertEquals(1, exhausted)
        assertTrue(outcome.tried.containsAll(
            listOf("https://a.com", "https://b.com", "https://c.com", "https://remote.com")
        ))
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
        val outcome = failover(staggerMs = 100L).fetch(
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

    @Test
    fun `search empty list is accepted as valid no match`() = runBlocking {
        val outcome = failover().fetch(
            domains = listOf("https://a.com", "https://b.com"),
            fetch = { domain ->
                if (domain == "https://a.com") """{"list":[]}""" else throw IOException("reset")
            },
            accept = CmsResponseValidator::isSearchResponse,
        )
        assertEquals("https://a.com", outcome.domain)
        assertEquals("""{"list":[]}""", outcome.body)
    }

    @Test
    fun `detail empty list is treated as domain failure and next candidate is tried`() = runBlocking {
        val outcome = failover().fetch(
            domains = listOf("https://a.com", "https://b.com"),
            fetch = { domain ->
                if (domain == "https://a.com") {
                    """{"list":[]}"""
                } else {
                    """{"list":[{"vod_id":1,"vod_name":"战车椅子"}]}"""
                }
            },
            accept = CmsResponseValidator::isDetailResponse,
        )
        assertEquals("https://b.com", outcome.domain)
        assertTrue(outcome.body.contains("战车椅子"))
    }

    @Test
    fun `concurrent requests keep their own successful domain`() = runBlocking {
        val shared = failover()
        coroutineScope {
            val search = async {
                shared.fetch(
                    domains = listOf("https://a.com", "https://b.com"),
                    fetch = { domain ->
                        delay(10)
                        if (domain == "https://a.com") {
                            """{"list":[{"vod_id":1,"vod_name":"A结果"}]}"""
                        } else {
                            throw IOException("search path: b down")
                        }
                    },
                    accept = CmsResponseValidator::isSearchResponse,
                )
            }
            val detail = async {
                shared.fetch(
                    domains = listOf("https://a.com", "https://b.com"),
                    fetch = { domain ->
                        delay(10)
                        if (domain == "https://b.com") {
                            """{"list":[{"vod_id":1,"vod_name":"B详情"}]}"""
                        } else {
                            throw IOException("detail path: a down")
                        }
                    },
                    accept = CmsResponseValidator::isDetailResponse,
                )
            }
            val searchOutcome = search.await()
            val detailOutcome = detail.await()
            assertEquals("https://a.com", searchOutcome.domain)
            assertTrue(searchOutcome.body.contains("A结果"))
            assertEquals("https://b.com", detailOutcome.domain)
            assertTrue(detailOutcome.body.contains("B详情"))
        }
    }

    @Test
    fun `onTry records candidates actually started`() = runBlocking {
        val tried = mutableListOf<String>()
        val outcome = failover().fetch(
            domains = listOf("https://a.com", "https://b.com"),
            fetch = { domain ->
                if (domain == "https://a.com") throw IOException("reset") else okBody
            },
            onTry = { domain -> synchronized(tried) { tried += domain } },
        )
        assertEquals("https://b.com", outcome.domain)
        assertTrue(tried.containsAll(listOf("https://a.com", "https://b.com")))
    }

    @Test
    fun `fallback candidates limit only applies to remote second chance`() = runBlocking {
        val calls = mutableListOf<String>()
        val f = CmsDomainFailover(
            modeTag = "Lz",
            maxFallbackCandidates = 1,
            log = {},
            secondaryStaggerMs = 0L,
        )
        assertThrows(CmsDomainException::class.java) {
            runBlocking {
                f.fetch(
                    domains = listOf("https://a.com", "https://b.com", "https://c.com"),
                    fetch = { domain ->
                        synchronized(calls) { calls += domain }
                        throw IOException("reset")
                    },
                    onExhausted = { listOf("https://r1.com", "https://r2.com") },
                )
            }
        }
        // 首轮 3 个全部尝试；二次机会受 maxFallbackCandidates 限制只试 1 个
        assertTrue(calls.containsAll(listOf("https://a.com", "https://b.com", "https://c.com")))
        assertTrue(calls.contains("https://r1.com"))
        assertFalse(calls.contains("https://r2.com"))
    }

    // ---------------------------------------------------------------- 2.1.1 / 07 主要错误与风控标志

    @Test
    fun `primary error keeps the 403 risk even when later candidates time out or return garbage`() {
        val error = assertThrows(CmsDomainException::class.java) {
            runBlocking {
                failover().fetch(
                    domains = listOf("https://a.com", "https://b.com", "https://c.com"),
                    fetch = { domain ->
                        when (domain) {
                            "https://a.com" ->
                                throw IllegalStateException("Lz：HTTP 403（疑似人机验证/限流）")

                            "https://b.com" -> throw SocketTimeoutException("connect timed out")
                            else -> "<html>garbage</html>"
                        }
                    },
                )
            }
        }
        val message = error.message.orEmpty()
        assertTrue("应写「主要错误」而不是「最后错误」：$message", message.contains("主要错误"))
        assertFalse(message.contains("最后错误"))
        assertTrue("403 不应被后面的超时/结构错误覆盖：$message", message.contains("403"))
        assertTrue("同源全失败且含风控信号 → 结构化风控标志", error.riskControl)
    }

    @Test
    fun `all candidates failing without risk yields a non risk exception`() {
        val error = assertThrows(CmsDomainException::class.java) {
            runBlocking {
                failover().fetch(
                    domains = listOf("https://a.com", "https://b.com"),
                    fetch = { throw IOException("Connection reset") },
                )
            }
        }
        assertFalse(error.riskControl)
    }

    @Test
    fun `one address risk with another success reports only the bad address`() = runBlocking {
        val failed = Collections.synchronizedList(mutableListOf<Pair<String, Boolean>>())
        val outcome = failover(staggerMs = 0L).fetch(
            domains = listOf("https://a.com", "https://b.com"),
            fetch = { domain ->
                if (domain == "https://a.com") {
                    throw IllegalStateException("Lz：HTTP 403（疑似人机验证/限流）")
                }
                delay(30)
                okBody
            },
            onDomainFailure = { domain, _, risk -> failed += domain to risk },
        )
        assertEquals("https://b.com", outcome.domain)
        // 只回调失败的地址（且是风控）；成功地址/整个源都不算失败
        assertEquals(listOf("https://a.com" to true), failed.toList())
    }

    @Test
    fun `onDomainFailure marks non risk failures without risk flag`() = runBlocking {
        val failed = Collections.synchronizedList(mutableListOf<Pair<String, Boolean>>())
        val outcome = failover(staggerMs = 0L).fetch(
            domains = listOf("https://a.com", "https://b.com"),
            fetch = { domain ->
                if (domain == "https://a.com") {
                    throw SocketTimeoutException("connect timed out")
                }
                delay(30)
                okBody
            },
            onDomainFailure = { domain, _, risk -> failed += domain to risk },
        )
        assertEquals("https://b.com", outcome.domain)
        assertEquals(listOf("https://a.com" to false), failed.toList())
    }

    @Test
    fun `delayFor delays a cooled address while the first candidate starts immediately`() = runBlocking {
        val startedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
        val outcome = failover(staggerMs = 0L).fetch(
            domains = listOf("https://a.com", "https://b.com"),
            fetch = { domain ->
                startedAt[domain] = System.currentTimeMillis()
                if (domain == "https://a.com") throw IOException("reset") else okBody
            },
            delayFor = { _, domain -> if (domain == "https://b.com") 80L else 0L },
        )
        assertEquals("https://b.com", outcome.domain)
        val gap = startedAt.getValue("https://b.com") - startedAt.getValue("https://a.com")
        assertTrue("冷却地址应晚启动，实际 ${gap}ms", gap >= 60)
    }

    @Test
    fun `accept failure text no longer says 403 or captcha`() = runBlocking {
        val error = assertThrows(CmsDomainException::class.java) {
            runBlocking {
                failover(staggerMs = 0L).fetch(
                    domains = listOf("https://a.com"),
                    fetch = { "<html>garbage</html>" },
                    accept = CmsResponseValidator::isDetailResponse,
                )
            }
        }
        val message = error.message.orEmpty()
        assertTrue(message.contains("结构不符"))
        assertFalse("结构不符不应被写成 403/验证码（会误记风控）：$message", message.contains("403"))
        assertFalse(message.contains("验证码"))
        assertFalse(error.riskControl)
    }

    // ------------------------------------------------------------ 2.1.1 / 11：额外批次不能 index=0 无条件 0 延迟

    @Test
    fun `extra batch candidates start from index one so cooldown delay applies`() = runBlocking {
        val seen = Collections.synchronizedList(mutableListOf<Pair<Int, String>>())
        val outcome = failover(staggerMs = 0L).fetch(
            domains = listOf("https://a.com"),
            fetch = { domain ->
                if (domain == "https://a.com") throw IOException("fail") else okBody
            },
            accept = CmsResponseValidator::isSearchResponse,
            onExhausted = { listOf("https://extra.com") },
            delayFor = { index, domain ->
                seen += index to domain
                // 模拟 CmsSource 的 delayFor：index==0 → 0，其余给冷却延迟
                if (index == 0) 0L else 1_500L
            },
        )
        assertEquals("https://extra.com", outcome.domain)
        assertEquals("首轮首个候选仍是 index 0", 0, seen.first { it.second == "https://a.com" }.first)
        assertEquals(
            "额外批次的第一个候选不能是 index 0（否则刚冷却的白名单域名会被立刻再试）",
            1,
            seen.first { it.second == "https://extra.com" }.first,
        )
    }
}
