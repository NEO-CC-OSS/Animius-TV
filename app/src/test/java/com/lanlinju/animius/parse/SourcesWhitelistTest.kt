package com.lanlinju.animius.parse

import com.lanlinju.animius.data.remote.parse.CmsDomainPolicy
import com.lanlinju.animius.data.remote.parse.CmsDomainFailover
import com.lanlinju.animius.data.remote.parse.CmsSourcesCache
import com.lanlinju.animius.data.remote.parse.CmsSourcesLoader
import com.lanlinju.animius.data.remote.parse.CmsSourcesManifest
import java.io.IOException
import java.time.Instant
import java.util.Collections
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2.1.1 / 11：`sources.json` 可选顶层 `whitelist`（TVBox type=1 源池体检后的镜像域名）。
 *
 * 覆盖：单值 `source`、未知/数组/非法域名丢弃、每源上限 2、`verified_at` 30 天时效、
 * 旧清单兼容、`sources` 为空但只有 whitelist 不丢整份、schema≠1 仍整体丢弃、
 * 加载器 6 h 白名单 TTL 后台刷新、离线沿用旧清单、load 合并白名单、
 * 旧版解析器（冻结快照）忽略未知顶层字段。
 */
class SourcesWhitelistTest {

    private val now: Long = Instant.parse("2026-12-29T00:00:00Z").toEpochMilli()
    private val fresh = "2026-12-28T00:00:00Z"

    private fun manifestJson(
        sources: String = """{"Lz":{"domains":["https://hhzyapi.com/"]}}""",
        whitelist: String,
    ): String = """{"schema":1,"updated_at":"2026-12-29T00:00:00Z","sources":$sources,"whitelist":$whitelist}"""

    private fun entry(domain: String, source: String, verifiedAt: String = fresh): String =
        """{"domain":"$domain","source":"$source","verified_at":"$verifiedAt","config":"cfg"}"""

    private class FakeCache : CmsSourcesCache {
        var raw: String? = null
        var fetchedAt: Long = 0L
        var writes: Int = 0
        var missingWrites: Int = 0
        override fun readRaw(): String? = raw
        override fun readFetchedAtMs(): Long = fetchedAt
        override fun write(raw: String, fetchedAtMs: Long) {
            this.raw = raw
            this.fetchedAt = fetchedAtMs
            writes++
        }
        override fun writeMissing(fetchedAtMs: Long) {
            this.fetchedAt = fetchedAtMs
            missingWrites++
        }
    }

    // ---------------------------------------------------------------- 解析

    @Test
    fun `valid whitelist entries are parsed and filtered by single source`() {
        val raw = manifestJson(
            whitelist = "[" + listOf(
                entry("https://m1.example.com/", "Lz"),
                entry("https://b1.example.com/", "Bf"),
                entry("https://d1.example.com/", "Md"),
            ).joinToString(",") + "]",
        )
        val m = requireNotNull(CmsSourcesManifest.parse(raw))
        assertEquals(listOf("https://m1.example.com"), m.whitelistDomainsOf("Lz", now))
        assertEquals(listOf("https://b1.example.com"), m.whitelistDomainsOf("Bf", now))
        assertEquals(listOf("https://d1.example.com"), m.whitelistDomainsOf("Md", now))
        assertTrue(m.whitelistDomainsOf("Silisili", now).isEmpty())
        // 原有 sources 照旧
        assertEquals(listOf("https://hhzyapi.com"), m.domainsOf("Lz"))
    }

    @Test
    fun `whitelist cap is two per source`() {
        val raw = manifestJson(
            whitelist = "[" + listOf(
                entry("https://m1.example.com/", "Lz"),
                entry("https://m2.example.com/", "Lz"),
                entry("https://m3.example.com/", "Lz"),
            ).joinToString(",") + "]",
        )
        val m = requireNotNull(CmsSourcesManifest.parse(raw))
        assertEquals(
            listOf("https://m1.example.com", "https://m2.example.com"),
            m.whitelistDomainsOf("Lz", now),
        )
    }

    @Test
    fun `invalid whitelist entries are dropped`() {
        val raw = manifestJson(
            whitelist = "[" + listOf(
                entry("http://plain.example.com/", "Lz"),
                entry("https://path.example.com/api/", "Lz"),
                entry("https://a.example.com:8080/", "Lz"),
                """{"domain":"https://arr.example.com/","source":["Lz","Bf"],"verified_at":"$fresh","config":"cfg"}""",
                """{"domain":"https://unknown.example.com/","source":"Xx","verified_at":"$fresh"}""",
                """{"domain":"https://nosrc.example.com/","verified_at":"$fresh"}""",
                """{"domain":"https://badtime.example.com/","source":"Lz","verified_at":"not-a-date"}""",
                """{"domain":"https://notime.example.com/","source":"Lz"}""",
                entry("https://good.example.com/", "Lz"),
            ).joinToString(",") + "]",
        )
        val m = requireNotNull(CmsSourcesManifest.parse(raw))
        assertEquals(listOf("https://good.example.com"), m.whitelistDomainsOf("Lz", now))
    }

    @Test
    fun `entries older than thirty days or far in the future are dropped`() {
        val raw = manifestJson(
            whitelist = "[" + listOf(
                entry("https://expired.example.com/", "Lz", "2026-10-01T00:00:00Z"),
                entry("https://future.example.com/", "Lz", "2027-01-01T00:00:00Z"),
                entry("https://soon.example.com/", "Lz", "2026-12-29T12:00:00Z"),
                entry("https://edge.example.com/", "Lz", "2026-11-29T00:00:00Z"),
            ).joinToString(",") + "]",
        )
        val m = requireNotNull(CmsSourcesManifest.parse(raw))
        val domains = m.whitelistDomainsOf("Lz", now)
        assertFalse("超过 30 天的条目丢弃", "https://expired.example.com" in domains)
        assertFalse("超过 1 天的未来时间丢弃", "https://future.example.com" in domains)
        assertTrue("1 天内的时钟回拨容差按有效处理", "https://soon.example.com" in domains)
        assertTrue("恰好 30 天算有效", "https://edge.example.com" in domains)
    }

    @Test
    fun `duplicate whitelist domains are deduped keeping order`() {
        val raw = manifestJson(
            whitelist = "[" + listOf(
                entry("https://m1.example.com/", "Lz"),
                entry("https://m1.example.com", "Lz"),
                entry("https://m2.example.com/", "Lz"),
            ).joinToString(",") + "]",
        )
        val m = requireNotNull(CmsSourcesManifest.parse(raw))
        assertEquals(
            listOf("https://m1.example.com", "https://m2.example.com"),
            m.whitelistDomainsOf("Lz", now),
        )
    }

    @Test
    fun `old manifest without whitelist still parses and yields empty whitelist`() {
        val raw = """{"schema":1,"updated_at":"x","sources":{"Lz":{"domains":["https://hhzyapi.com/"]}}}"""
        val m = requireNotNull(CmsSourcesManifest.parse(raw))
        assertEquals(listOf("https://hhzyapi.com"), m.domainsOf("Lz"))
        assertTrue(m.whitelistDomainsOf("Lz", now).isEmpty())
    }

    @Test
    fun `sources empty but whitelist present keeps the manifest`() {
        val raw = manifestJson(
            sources = "{}",
            whitelist = "[" + entry("https://m1.example.com/", "Lz") + "]",
        )
        val m = requireNotNull(CmsSourcesManifest.parse(raw))
        assertTrue(m.domainsOf("Lz").isEmpty())
        assertEquals(listOf("https://m1.example.com"), m.whitelistDomainsOf("Lz", now))
    }

    @Test
    fun `sources empty and no valid whitelist still drops the manifest`() {
        assertNull(CmsSourcesManifest.parse("""{"schema":1,"sources":{}}"""))
        assertNull(CmsSourcesManifest.parse(manifestJson(sources = "{}", whitelist = "[]")))
        assertNull(
            CmsSourcesManifest.parse(
                manifestJson(
                    sources = "{}",
                    whitelist = "[" + entry("http://bad.example.com/", "Lz") + "]",
                ),
            ),
        )
        // 未知 schema 仍整体丢弃
        assertNull(CmsSourcesManifest.parse(manifestJson(whitelist = "[]").replace("\"schema\":1", "\"schema\":2")))
    }

    @Test
    fun `non array whitelist field is ignored while sources stay usable`() {
        val raw = """{"schema":1,"sources":{"Lz":{"domains":["https://hhzyapi.com/"]}},"whitelist":{"Lz":["https://m1.example.com/"]}}"""
        val m = requireNotNull(CmsSourcesManifest.parse(raw))
        assertEquals(listOf("https://hhzyapi.com"), m.domainsOf("Lz"))
        assertTrue(m.whitelistDomainsOf("Lz", now).isEmpty())
    }

    // ---------------------------------------------------------------- 旧版解析器快照

    /**
     * 冻结的旧版解析器（2.1.1 / 10 及之前的 `CmsSourcesManifest.parse` 逻辑）：
     * 只读 `schema` / `sources` / `updated_at`，要求 `sources` 非空，未知顶层字段（whitelist）忽略。
     */
    private fun legacyParseSources(raw: String): Map<String, List<String>>? {
        val root = kotlinx.serialization.json.Json.parseToJsonElement(raw) as? kotlinx.serialization.json.JsonObject
            ?: return null
        val schema = (root["schema"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.trim()?.toIntOrNull()
            ?: return null
        if (schema != 1) return null
        val sourcesNode = root["sources"] as? kotlinx.serialization.json.JsonObject ?: return null
        val out = LinkedHashMap<String, List<String>>()
        sourcesNode.forEach { (mode, value) ->
            val domains = (value as? kotlinx.serialization.json.JsonObject)
                ?.get("domains") as? kotlinx.serialization.json.JsonArray ?: return@forEach
            val valid = domains.mapNotNull { el ->
                CmsDomainPolicy.normalizeDomain((el as? kotlinx.serialization.json.JsonPrimitive)?.content)
            }.distinct()
            if (valid.isNotEmpty()) out[mode] = valid
        }
        return if (out.isEmpty()) null else out
    }

    @Test
    fun `legacy parser ignores unknown top level whitelist field and still reads sources`() {
        val raw = manifestJson(
            whitelist = "[" + entry("https://m1.example.com/", "Lz") + "]",
        )
        val legacy = legacyParseSources(raw)
        assertEquals(setOf("Lz"), legacy?.keys)
        assertEquals(listOf("https://hhzyapi.com"), legacy?.get("Lz"))
        // 新版解析器也照旧能读 sources + whitelist
        val current = requireNotNull(CmsSourcesManifest.parse(raw))
        assertEquals(listOf("https://hhzyapi.com"), current.domainsOf("Lz"))
        assertEquals(listOf("https://m1.example.com"), current.whitelistDomainsOf("Lz", now))
    }

    // ---------------------------------------------------------------- 加载器：白名单 TTL / 后台刷新 / load 合并

    private fun loader(
        cache: FakeCache,
        scope: CoroutineScope = CoroutineScope(Dispatchers.Unconfined),
        fetch: suspend (String) -> String,
    ) = CmsSourcesLoader(cache = cache, fetch = fetch, scope = scope, now = { now }, log = {})

    private fun manifestWithWhitelist(domain: String): String = manifestJson(
        whitelist = "[" + entry(domain, "Lz") + "]",
    )

    @Test
    fun `cached whitelist is read without network when fresh`() {
        val cache = FakeCache().apply {
            raw = manifestWithWhitelist("https://m1.example.com/")
            fetchedAt = now - 60_000L
        }
        var fetches = 0
        val domains = loader(cache) { fetches++; manifestWithWhitelist("https://new.example.com/") }
            .cachedWhitelistDomains("Lz")
        assertEquals(0, fetches)
        assertEquals(listOf("https://m1.example.com"), domains)
    }

    @Test
    fun `stale whitelist ttl six hours triggers one background refresh`() {
        val cache = FakeCache().apply {
            raw = manifestWithWhitelist("https://old.example.com/")
            fetchedAt = now - 7 * 60 * 60 * 1000L // sources 24h 内仍新鲜，但白名单 6h 已过期
        }
        var fetches = 0
        val subject = loader(cache) { fetches++; manifestWithWhitelist("https://new.example.com/") }
        val domains = subject.cachedWhitelistDomains("Lz")
        assertEquals("白名单过期应触发一次后台刷新", 1, fetches)
        assertEquals(listOf("https://new.example.com"), domains)
        // 刷新后已新鲜：再读不重复拉
        subject.cachedWhitelistDomains("Lz")
        assertEquals(1, fetches)
    }

    @Test
    fun `offline or failed refresh keeps the old whitelist`() {
        val cache = FakeCache().apply {
            raw = manifestWithWhitelist("https://old.example.com/")
            fetchedAt = now - 7 * 60 * 60 * 1000L
        }
        var fetches = 0
        val subject = loader(cache) { fetches++; throw IOException("offline") }
        val domains = subject.cachedWhitelistDomains("Lz")
        assertEquals("三条镜像通道都试过", 3, fetches)
        assertEquals("离线沿用旧清单", listOf("https://old.example.com"), domains)
        assertEquals(manifestWithWhitelist("https://old.example.com/"), cache.raw)
    }

    @Test
    fun `load merges remote domains and whitelist`() = runBlocking {
        val cache = FakeCache()
        val domains = loader(cache) {
            """{"schema":1,"sources":{"Lz":{"domains":["https://remote.example.com/"]}},
                "whitelist":[${entry("https://m1.example.com/", "Lz")}]}"""
        }.load("Lz", graceMs = 5_000)
        assertEquals(
            listOf("https://remote.example.com", "https://m1.example.com"),
            domains,
        )
    }

    @Test
    fun `load works when manifest has only whitelist`() = runBlocking {
        val cache = FakeCache()
        val domains = loader(cache) {
            """{"schema":1,"sources":{},"whitelist":[${entry("https://m1.example.com/", "Lz")}]}"""
        }.load("Lz", graceMs = 5_000)
        assertEquals(listOf("https://m1.example.com"), domains)
    }

    @Test
    fun `load reuses an in flight background refresh instead of pulling twice`() = runBlocking {
        val cache = FakeCache().apply {
            raw = manifestWithWhitelist("https://old.example.com/")
            fetchedAt = now - 25 * 60 * 60 * 1000L // sources 24h 与白名单 6h 都过期
        }
        val gate = CompletableDeferred<Unit>()
        var fetches = 0
        val subject = loader(cache) {
            fetches++
            gate.await()
            manifestWithWhitelist("https://new.example.com/")
        }
        // 读白名单触发后台刷新；fetch 卡在 gate 上（后台拉取进行中）
        subject.cachedWhitelistDomains("Lz")
        assertEquals("后台刷新已发起一次", 1, fetches)
        val loadResult = async { subject.load("Lz", graceMs = 5_000) }
        delay(50)
        assertEquals("后台刷新进行中调用 load() 不发起第二轮拉取", 1, fetches)
        gate.complete(Unit)
        assertEquals(
            "load 等到了后台刷新写入的新清单",
            listOf("https://hhzyapi.com", "https://new.example.com"),
            loadResult.await(),
        )
        assertEquals(1, fetches)
    }

    // ---------------------------------------------------------------- 候选顺序 / 允许集合

    @Test
    fun `first round candidate order is current then user then builtin then whitelist`() {
        val ordered = CmsDomainPolicy.firstRoundCandidates(
            current = "https://c1.example.com",
            userDomain = "https://u1.example.com",
            builtIn = listOf("https://hhzyapi.com/", "https://api.guangsuapi.com/") +
                listOf("https://mirror.example.com/"),
        )
        assertEquals(
            listOf(
                "https://c1.example.com",
                "https://u1.example.com",
                "https://hhzyapi.com",
                "https://api.guangsuapi.com",
                "https://mirror.example.com",
            ),
            ordered,
        )
    }

    @Test
    fun `origin allowed check covers builtin user remote and whitelist`() {
        val allowed = listOf(
            "https://hhzyapi.com/",
            "https://my.example.com",      // 用户自定义
            "https://remote.example.com/", // 远程 sources
            "https://m1.example.com/",     // 当前白名单
        )
        assertTrue(CmsDomainPolicy.isOriginAllowed("https://hhzyapi.com", allowed))
        assertTrue("用户自定义域名不能被误清", CmsDomainPolicy.isOriginAllowed("https://my.example.com", allowed))
        assertTrue(CmsDomainPolicy.isOriginAllowed("https://remote.example.com", allowed))
        assertTrue(CmsDomainPolicy.isOriginAllowed("https://m1.example.com", allowed))
        assertFalse("白名单被撤后不在允许集合", CmsDomainPolicy.isOriginAllowed("https://revoked.example.com", allowed))
    }

    // ---------------------------------------------------------------- 首轮并发 / 取消（2.1.1 / 11 §8.2）

    private fun whitelistFailover() =
        CmsDomainFailover(modeTag = "Lz", log = {}, secondaryStaggerMs = 500L)

    @Test
    fun `whitelist candidate is requested around 500ms while the builtin is still slow`() = runBlocking {
        val startedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
        val outcome = whitelistFailover().fetch(
            domains = listOf("https://hhzyapi.com", "https://mirror.example.com"),
            fetch = { domain ->
                startedAt[domain] = System.currentTimeMillis()
                if (domain == "https://mirror.example.com") {
                    throw IOException("mirror down")
                }
                delay(2_000)
                """{"list":[]}"""
            },
            delayFor = { index, _ -> CmsDomainPolicy.staggerDelayMs(index, 0L) },
        )
        assertEquals("https://hhzyapi.com", outcome.domain)
        val gap = startedAt.getValue("https://mirror.example.com") - startedAt.getValue("https://hhzyapi.com")
        assertTrue("白名单不能 500ms 前发出、应在 500ms 左右被并发请求，实际 ${gap}ms", gap in 400..1_500)
    }

    @Test
    fun `fast builtin success never sends the whitelist candidate`() = runBlocking {
        val calls = Collections.synchronizedList(mutableListOf<String>())
        val outcome = whitelistFailover().fetch(
            domains = listOf("https://hhzyapi.com", "https://mirror.example.com"),
            fetch = { domain ->
                calls += domain
                delay(200)
                """{"list":[]}"""
            },
            delayFor = { index, _ -> CmsDomainPolicy.staggerDelayMs(index, 0L) },
        )
        assertEquals("https://hhzyapi.com", outcome.domain)
        assertEquals("内置 0.2s 成功时白名单请求数为 0", listOf("https://hhzyapi.com"), calls.toList())
    }

    @Test
    fun `builtin success cancels a whitelist candidate scheduled after cooldown`() = runBlocking {
        val calls = Collections.synchronizedList(mutableListOf<String>())
        val outcome = whitelistFailover().fetch(
            domains = listOf("https://hhzyapi.com", "https://mirror.example.com"),
            fetch = { domain ->
                calls += domain
                delay(800)
                """{"list":[]}"""
            },
            delayFor = { index, domain ->
                CmsDomainPolicy.staggerDelayMs(
                    index,
                    if (domain == "https://mirror.example.com") 1_500L else 0L,
                )
            },
        )
        assertEquals("https://hhzyapi.com", outcome.domain)
        assertEquals("冷却中的白名单在发出前被取消", listOf("https://hhzyapi.com"), calls.toList())
    }
}
