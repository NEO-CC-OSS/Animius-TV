package com.lanlinju.animius.repository

import com.lanlinju.animius.data.remote.api.AnimeApi
import com.lanlinju.animius.data.remote.dto.AnimeBean
import com.lanlinju.animius.data.remote.dto.AnimeDetailBean
import com.lanlinju.animius.data.remote.dto.EpisodeBean
import com.lanlinju.animius.data.remote.dto.VideoBean
import com.lanlinju.animius.data.repository.EpisodeResolveResult
import com.lanlinju.animius.data.repository.SourceMatch
import com.lanlinju.animius.data.repository.SourceMatchStore
import com.lanlinju.animius.data.repository.SourceResolveResult
import com.lanlinju.animius.data.repository.SourceResolver
import com.lanlinju.animius.util.SourceHealth
import com.lanlinju.animius.util.SourceHealthOrder
import com.lanlinju.animius.util.FavouriteOpenScope
import com.lanlinju.animius.util.SourceHealthStore
import com.lanlinju.animius.util.SourceMode
import com.lanlinju.animius.util.SourceSchedule
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 详情选源调度（2.1.1 / 07 最终版 B）：
 * 缓存快速路径（5 s 窗口、慢但可用缓存源仍成功、被抢先取消且记快速路径失败）、
 * 冷却错峰（普通 1.5 s / 风控 3 s、全不健康最轻 t=0、当前源 403 不立即再撞）、
 * 取消不算失败、成功记录已返回的失败、业务失败不冷却、换集不受新延迟影响。
 *
 * 时间参数用缩短后的 [SourceSchedule]（真值 5 s / 1.5 s / 3 s 见 `SourceHealthStoreTest`）。
 */
class SourceResolverSchedulingTest {

    private val now: Instant = Instant.parse("2026-10-21T00:00:00Z")

    private val schedule = SourceSchedule(
        cacheFastPathWaitMs = 120L,
        normalDelayMs = 80L,
        riskDelayMs = 200L,
    )

    private fun detailBean(title: String, vararg episodes: Pair<String, String>) = AnimeDetailBean(
        title = title,
        imgUrl = "",
        desc = "",
        relatedAnimes = emptyList(),
        episodes = episodes.map { EpisodeBean(it.first, it.second) },
    )

    private fun deadline() = System.currentTimeMillis() + 15_000

    // ------------------------------------------------------------------ 缓存快速路径

    @Test
    fun `slow but usable cache source still succeeds after the wait window`() = runBlocking {
        val health = SourceHealthStore(schedule)
        val store = FakeStore().apply { cache(SourceMode.Silisili, "https://cached/1") }
        val api = FakeApi(
            search = { _, _ -> emptyList() },
            detail = { _, url ->
                if (url == "https://cached/1") {
                    delay(300) // 比快速路径等待 120ms 慢，但仍能在 12s 预算内成功
                    detailBean("测试番", "第01集" to "ep1")
                } else {
                    throw IllegalStateException("unexpected detail $url")
                }
            },
        )

        val result = SourceResolver(api, store, health).resolveConcurrent(
            title = "测试番",
            metadataId = 42,
            currentMode = SourceMode.Lz,
            now = now,
            deadlineMillis = deadline(),
        )

        assertTrue(result is SourceResolveResult.Success)
        result as SourceResolveResult.Success
        assertEquals(SourceMode.Silisili, result.source.mode)
        assertTrue("缓存源慢但可用，不能被 5 s 窗口丢掉", result.fromCache)
        // 等待窗口过后其余源确实被启动过（缓存源没有取消）
        assertTrue(api.searchCalls.isNotEmpty())
        // 成功后缓存源健康记忆被清
        assertEquals(SourceHealth.HEALTHY, health.health(SourceMode.Silisili))
        assertFalse(health.isFastPathSkipped(SourceMode.Silisili))
    }

    @Test
    fun `another source winning after the wait cancels the cache source and skips its fast path`() =
        runBlocking {
            val health = SourceHealthStore(schedule)
            val store = FakeStore().apply { cache(SourceMode.Silisili, "https://cached/1") }
            val cacheCancelled = AtomicBoolean(false)
            val api = FakeApi(
                search = { mode, _ ->
                    if (mode == SourceMode.Bf) listOf(AnimeBean("测试番", "", "https://bf/1"))
                    else emptyList()
                },
                detail = { _, url ->
                    when (url) {
                        "https://cached/1" -> {
                            try {
                                delay(2_000)
                            } catch (e: CancellationException) {
                                cacheCancelled.set(true)
                                throw e
                            }
                            detailBean("测试番", "第01集" to "ep1")
                        }

                        "https://bf/1" -> detailBean("测试番", "第01集" to "ep1")
                        else -> throw IllegalStateException("unexpected detail $url")
                    }
                },
            )

            val result = SourceResolver(api, store, health).resolveConcurrent(
                title = "测试番",
                metadataId = 42,
                currentMode = SourceMode.Lz,
                now = now,
                deadlineMillis = deadline(),
            )

            assertTrue(result is SourceResolveResult.Success)
            result as SourceResolveResult.Success
            assertEquals(SourceMode.Bf, result.source.mode)
            assertFalse(result.fromCache)
            assertTrue("缓存源还在飞，应被取消", cacheCancelled.get())
            // 快速路径失败：10 分钟内不再 0 s 单独先试，同时源级普通冷却
            assertTrue(health.isFastPathSkipped(SourceMode.Silisili))
            assertEquals(SourceHealth.NORMAL_COOLDOWN, health.health(SourceMode.Silisili))
            // 成功源记忆清掉、缓存写到新源
            assertEquals(SourceHealth.HEALTHY, health.health(SourceMode.Bf))
            assertEquals(SourceMode.Bf, store.get("id:42", now)?.mode)
        }

    @Test
    fun `fast path skip stops the zero second cache attempt until it succeeds again`() = runBlocking {
        val health = SourceHealthStore(schedule)
        health.markFastPathFailure(SourceMode.Silisili)
        health.markNormalFailure(SourceMode.Silisili)
        val store = FakeStore().apply { cache(SourceMode.Silisili, "https://cached/1") }
        // 只有 Silisili 能成功；其余源业务失败
        val api = FakeApi(
            search = { mode, _ ->
                if (mode == SourceMode.Silisili) listOf(AnimeBean("测试番", "", "https://silisili/1"))
                else emptyList()
            },
            detail = { _, url ->
                if (url == "https://silisili/1") detailBean("测试番", "第01集" to "ep1")
                else throw IllegalStateException("unexpected detail $url")
            },
        )

        val result = SourceResolver(api, store, health).resolveConcurrent(
            title = "测试番",
            metadataId = 42,
            currentMode = SourceMode.Lz,
            now = now,
            deadlineMillis = deadline(),
        )

        assertTrue(result is SourceResolveResult.Success)
        result as SourceResolveResult.Success
        assertEquals(SourceMode.Silisili, result.source.mode)
        // 快速路径被跳过：缓存详情没有被单独 0 s 预热（改走搜索），t=0 就有健康源启动
        assertTrue(api.detailCalls.none { it.first == "https://cached/1" })
        // 重新成功后恢复：记忆清空、快速路径跳过解除
        assertEquals(SourceHealth.HEALTHY, health.health(SourceMode.Silisili))
        assertFalse(health.isFastPathSkipped(SourceMode.Silisili))

        // 下一次：缓存源健康 → 走 0 s 缓存快速路径（fromCache = true，不搜索）
        val second = FakeApi(
            detail = { _, url ->
                if (url == "https://silisili/1") detailBean("测试番", "第01集" to "ep1")
                else throw IllegalStateException("unexpected detail $url")
            },
        )
        val again = SourceResolver(second, store, health).resolveConcurrent(
            title = "测试番",
            metadataId = 42,
            currentMode = SourceMode.Lz,
            now = now,
            deadlineMillis = deadline(),
        )
        assertTrue(again is SourceResolveResult.Success)
        again as SourceResolveResult.Success
        assertTrue("重新成功后应恢复 0 s 缓存快速路径", again.fromCache)
        assertTrue(second.searchCalls.isEmpty())
    }

    // ------------------------------------------------------------------ 冷却与错峰

    @Test
    fun `risk and normal failures are remembered with delays and ordering next call`() = runBlocking {
        val health = SourceHealthStore(schedule)
        val first = FakeApi(
            search = { mode, _ ->
                when (mode) {
                    SourceMode.Lz -> throw IllegalStateException("Lz：HTTP 403（疑似人机验证/限流）")
                    SourceMode.Bf -> throw java.net.SocketTimeoutException("connect timed out")
                    else -> emptyList()
                }
            },
        )
        SourceResolver(first, FakeStore(), health).resolveConcurrent(
            title = "测试番",
            currentMode = SourceMode.Lz,
            now = now,
            deadlineMillis = deadline(),
        )

        assertEquals(SourceHealth.RISK, health.health(SourceMode.Lz))
        assertEquals(SourceHealth.NORMAL_COOLDOWN, health.health(SourceMode.Bf))
        // 业务失败（搜索无匹配）不记冷却
        assertEquals(SourceHealth.HEALTHY, health.health(SourceMode.Md))
        assertEquals(SourceHealth.HEALTHY, health.health(SourceMode.Silisili))

        // 排序：健康在前（当前源 Lz 已在风控 → 不当首选）、普通冷却居中、风控最后
        val ordered = SourceHealthOrder.order(
            listOf(SourceMode.Lz, SourceMode.Bf, SourceMode.Md, SourceMode.Silisili),
            health::health,
            current = SourceMode.Lz,
        )
        assertEquals(
            listOf(SourceMode.Md, SourceMode.Silisili, SourceMode.Bf, SourceMode.Lz),
            ordered,
        )

        // 下一次：当前源 Lz 刚 403 → 晚 riskDelay 才发，不立即再撞；健康源 t=0 先发
        val started = System.currentTimeMillis()
        val second = FakeApi(search = { _, _ -> emptyList() })
        SourceResolver(second, FakeStore(), health).resolveConcurrent(
            title = "测试番",
            currentMode = SourceMode.Lz,
            now = now,
            deadlineMillis = deadline(),
        )
        val lzStart = second.searchCalls.filter { it.first == SourceMode.Lz }.minOfOrNull { it.second }
        assertTrue("风控源应被尝试（不剔除）", lzStart != null)
        assertTrue(
            "风控源应晚 ${schedule.riskDelayMs}ms 才发，实际 ${lzStart!! - started}ms",
            lzStart - started >= schedule.riskDelayMs - 20,
        )
        val healthyStart = second.searchCalls
            .filter { it.first == SourceMode.Md || it.first == SourceMode.Silisili }
            .minOf { it.second }
        assertTrue(
            "健康源应 t=0 立即发，实际 ${healthyStart - started}ms",
            healthyStart - started < schedule.riskDelayMs,
        )
    }

    @Test
    fun `when all sources are unhealthy the lightest one still starts immediately`() = runBlocking {
        val health = SourceHealthStore(schedule)
        SourceMode.entries.filter { it.selectable }.forEach { health.markNormalFailure(it) }
        val api = FakeApi(search = { _, _ -> emptyList() })
        val started = System.currentTimeMillis()

        val result = SourceResolver(api, FakeStore(), health).resolveConcurrent(
            title = "测试番",
            currentMode = SourceMode.Lz,
            now = now,
            deadlineMillis = deadline(),
        )

        assertTrue(result is SourceResolveResult.Failure)
        val firstStart = api.searchCalls.minOf { it.second }
        assertTrue(
            "全部不健康时最轻的一个应 t=0 立即发，实际 ${firstStart - started}ms",
            firstStart - started < schedule.normalDelayMs,
        )
    }

    @Test
    fun `business failures never cool a source down`() = runBlocking {
        val health = SourceHealthStore(schedule)
        val api = FakeApi(search = { _, _ -> emptyList() })

        val result = SourceResolver(api, FakeStore(), health).resolveConcurrent(
            title = "测试番",
            currentMode = SourceMode.Lz,
            now = now,
            deadlineMillis = deadline(),
        )

        assertTrue(result is SourceResolveResult.Failure)
        SourceMode.entries.filter { it.selectable }.forEach {
            assertEquals(SourceHealth.HEALTHY, health.health(it))
            assertFalse(health.isFastPathSkipped(it))
        }
    }

    // ------------------------------------------------------------------ 取消语义

    @Test
    fun `cancelled sources are not marked as failures`() = runBlocking {
        val health = SourceHealthStore(schedule)
        val api = FakeApi(
            search = { mode, _ ->
                when (mode) {
                    SourceMode.Bf -> listOf(AnimeBean("测试番", "", "https://bf/1"))
                    else -> {
                        delay(2_000)
                        emptyList()
                    }
                }
            },
            detail = { _, url ->
                if (url == "https://bf/1") detailBean("测试番", "第01集" to "ep1")
                else throw IllegalStateException("unexpected detail $url")
            },
        )

        val result = SourceResolver(api, FakeStore(), health).resolveConcurrent(
            title = "测试番",
            currentMode = SourceMode.Lz,
            now = now,
            deadlineMillis = deadline(),
        )

        assertTrue(result is SourceResolveResult.Success)
        result as SourceResolveResult.Success
        assertEquals(SourceMode.Bf, result.source.mode)
        // 被取消（未返回）的源不记失败/冷却
        listOf(SourceMode.Lz, SourceMode.Md, SourceMode.Silisili).forEach {
            assertEquals(SourceHealth.HEALTHY, health.health(it))
        }
        assertEquals(SourceHealth.HEALTHY, health.health(SourceMode.Bf))
    }

    @Test
    fun `failures returned before the winner are recorded`() = runBlocking {
        val health = SourceHealthStore(schedule)
        val api = FakeApi(
            search = { mode, _ ->
                when (mode) {
                    SourceMode.Lz -> throw IllegalStateException("Lz：HTTP 403（疑似人机验证/限流）")
                    SourceMode.Bf -> {
                        delay(80)
                        listOf(AnimeBean("测试番", "", "https://bf/1"))
                    }

                    else -> {
                        delay(2_000)
                        emptyList()
                    }
                }
            },
            detail = { _, url ->
                if (url == "https://bf/1") detailBean("测试番", "第01集" to "ep1")
                else throw IllegalStateException("unexpected detail $url")
            },
        )

        val result = SourceResolver(api, FakeStore(), health).resolveConcurrent(
            title = "测试番",
            currentMode = SourceMode.Lz,
            now = now,
            deadlineMillis = deadline(),
        )

        assertTrue(result is SourceResolveResult.Success)
        result as SourceResolveResult.Success
        assertEquals(SourceMode.Bf, result.source.mode)
        // 先返回的 403 失败被记风控
        assertEquals(SourceHealth.RISK, health.health(SourceMode.Lz))
        // 慢的被取消的源不记
        assertEquals(SourceHealth.HEALTHY, health.health(SourceMode.Md))
        assertEquals(SourceHealth.HEALTHY, health.health(SourceMode.Silisili))
    }

    @Test
    fun `episode switch is not slowed by the detail selection cooldowns`() = runBlocking {
        val health = SourceHealthStore(schedule)
        // 换集候选（除当前源 Lz 外）全是风控：若误用新延迟会多等 3×200ms
        listOf(SourceMode.Bf, SourceMode.Md, SourceMode.Silisili).forEach { health.markRisk(it) }
        val api = FakeApi(search = { _, _ -> emptyList() })
        // SourceHealthStore 与 SourceRiskMemory 是两套（换集仍走后者）；这里直接验证换集不被延迟
        val started = System.currentTimeMillis()

        val result = SourceResolver(api, FakeStore(), health).resolveEpisode(
            title = "测试番",
            episodeNumber = "1",
            currentMode = SourceMode.Lz,
            deadlineMillis = System.currentTimeMillis() + 5_000,
        )

        val elapsed = System.currentTimeMillis() - started
        assertTrue(result is EpisodeResolveResult.Failure)
        assertTrue(
            "换集不应应用详情选源的冷却延迟，实际 ${elapsed}ms",
            elapsed < schedule.riskDelayMs,
        )
    }

    // ------------------------------------------------------------------ 2.1.1 / 08 默认播放源（preferredMode）

    @Test
    fun `auto mode carries no user preference and starts from the built-in order`() {
        val resolver = SourceResolver(FakeApi(), FakeStore(), SourceHealthStore(schedule))
        assertEquals(
            listOf(SourceMode.Lz, SourceMode.Bf, SourceMode.Md, SourceMode.Silisili),
            resolver.detailCandidates(preferredMode = null),
        )
    }

    @Test
    fun `specified playback source is first when healthy`() {
        val resolver = SourceResolver(FakeApi(), FakeStore(), SourceHealthStore(schedule))
        assertEquals(
            listOf(SourceMode.Bf, SourceMode.Lz, SourceMode.Md, SourceMode.Silisili),
            resolver.detailCandidates(preferredMode = SourceMode.Bf),
        )
        assertEquals(
            listOf(SourceMode.Silisili, SourceMode.Lz, SourceMode.Bf, SourceMode.Md),
            resolver.detailCandidates(preferredMode = SourceMode.Silisili),
        )
    }

    @Test
    fun `specified playback source in risk cooldown goes last but stays a candidate`() {
        val health = SourceHealthStore(schedule)
        health.markRisk(SourceMode.Bf)
        val resolver = SourceResolver(FakeApi(), FakeStore(), health)
        // 指定源不健康时按 07 的冷却排序让位，但仍会被试到（不剔除）
        assertEquals(
            listOf(SourceMode.Lz, SourceMode.Md, SourceMode.Silisili, SourceMode.Bf),
            resolver.detailCandidates(preferredMode = SourceMode.Bf),
        )
    }

    @Test
    fun `auto mode still puts a cooled down built-in source after healthy ones`() {
        val health = SourceHealthStore(schedule)
        health.markNormalFailure(SourceMode.Lz)
        val resolver = SourceResolver(FakeApi(), FakeStore(), health)
        assertEquals(
            listOf(SourceMode.Bf, SourceMode.Md, SourceMode.Silisili, SourceMode.Lz),
            resolver.detailCandidates(preferredMode = null),
        )
    }

    @Test
    fun `specified playback source is the one started at zero when every source is unhealthy`() =
        runBlocking {
            val health = SourceHealthStore(schedule)
            listOf(SourceMode.Lz, SourceMode.Bf, SourceMode.Md, SourceMode.Silisili).forEach {
                health.markRisk(it)
            }
            val api = FakeApi(search = { _, _ -> emptyList() })
            val result = SourceResolver(api, FakeStore(), health).resolveConcurrent(
                title = "测试番",
                currentMode = SourceMode.Lz,
                preferredMode = SourceMode.Md,
                now = now,
                deadlineMillis = deadline(),
            )
            assertTrue(result is SourceResolveResult.Failure)
            // 全部不健康 → 排序后第一个 t=0 立即发：指定源 Md
            assertEquals(SourceMode.Md, api.searchCalls.first().first)
            // 其余源仍然都被试过（只是晚 3 s / 缩短后的 riskDelayMs）
            assertEquals(
                setOf(SourceMode.Lz, SourceMode.Bf, SourceMode.Md, SourceMode.Silisili),
                api.searchCalls.map { it.first }.toSet(),
            )
        }

    // ------------------------------------------------------------------ 2.1.1 / 09 P1：缓存按 ids 取详情也要校验标题

    @Test
    fun `cached detail of a different work is rejected and falls back to title search`() = runBlocking {
        val health = SourceHealthStore(schedule)
        val store = FakeStore().apply { cache(SourceMode.Silisili, "https://cached/1") }
        val api = FakeApi(
            search = { _, _ -> emptyList() },
            detail = { _, url ->
                if (url == "https://cached/1") detailBean("另一部番", "第01集" to "ep1")
                else throw IllegalStateException("unexpected detail $url")
            },
        )
        val result = SourceResolver(api, store, health).resolveConcurrent(
            title = "测试番",
            metadataId = 42,
            currentMode = SourceMode.Lz,
            now = now,
            deadlineMillis = deadline(),
        )
        // 缓存里的详情标题不是要的那部 → 当缓存失效，回退到按标题重新选源（不能直接把另一部番当缓存命中）
        assertTrue(result is SourceResolveResult.Failure)
        assertTrue("标题不符时应回退搜索", api.searchCalls.isNotEmpty())
    }
    @Test
    fun `cached detail of the wrong season is rejected`() = runBlocking {
        val health = SourceHealthStore(schedule)
        val store = FakeStore().apply { cache(SourceMode.Silisili, "https://cached/1") }
        val api = FakeApi(
            search = { _, _ -> emptyList() },
            detail = { _, url ->
                if (url == "https://cached/1") detailBean("葬送的芙莉莲") // 第一季（无季标）
                else throw IllegalStateException("unexpected detail $url")
            },
        )
        val result = SourceResolver(api, store, health).resolveConcurrent(
            title = "葬送的芙莉莲 第二季",
            metadataId = 42,
            currentMode = SourceMode.Lz,
            now = now,
            deadlineMillis = deadline(),
        )
        // 缓存的详情是「第一季」而目标是「第二季」：标题门槛（TitleMatcher.score 的季标比较）必须拒
        assertTrue(result is SourceResolveResult.Failure)
        assertTrue("季不同时缓存不能命中，应回退搜索", api.searchCalls.isNotEmpty())
    }
    // ------------------------------------------------------------------ 2.1.1 / 09 QA P1：收藏页打开只在原源内解析

    @Test
    fun `favourite opened in its own source only probes that source even when others are healthy`() = runBlocking {
        val health = SourceHealthStore(schedule)
        val scope = requireNotNull(FavouriteOpenScope.scopeFor(SourceMode.Bf))
        val api = FakeApi(
            search = { mode, _ ->
                if (mode == SourceMode.Bf) listOf(AnimeBean("战车椅子", "", "https://bf/1")) else emptyList()
            },
            detail = { _, url ->
                if (url == "https://bf/1") detailBean("战车椅子", "第01集" to "ep1")
                else throw IllegalStateException("unexpected detail $url")
            },
        )
        val result = SourceResolver(api, FakeStore(), health).resolveConcurrent(
            title = "战车椅子",
            metadataId = 180183,
            currentMode = scope.preferred,
            preferredMode = scope.preferred,
            exclude = scope.exclude,
            now = now,
            deadlineMillis = deadline(),
        )
        assertTrue(result is SourceResolveResult.Success)
        result as SourceResolveResult.Success
        assertEquals(SourceMode.Bf, result.source.mode)
        assertTrue("只应探 Bf：${api.searchCalls}", api.searchCalls.all { it.first == SourceMode.Bf })
    }

    @Test
    fun `favourite opened in its own source fails without crossing sources when that source is unavailable`() = runBlocking {
        val health = SourceHealthStore(schedule)
        val scope = requireNotNull(FavouriteOpenScope.scopeFor(SourceMode.Bf))
        val api = FakeApi(search = { _, _ -> emptyList() })
        val result = SourceResolver(api, FakeStore(), health).resolveConcurrent(
            title = "战车椅子",
            metadataId = 180183,
            currentMode = scope.preferred,
            preferredMode = scope.preferred,
            exclude = scope.exclude,
            now = now,
            deadlineMillis = deadline(),
        )
        assertTrue(result is SourceResolveResult.Failure)
        result as SourceResolveResult.Failure
        assertEquals(listOf(SourceMode.Bf), result.attempts.map { it.mode })
        assertTrue("不可用也不能去别的源：${api.searchCalls}", api.searchCalls.all { it.first == SourceMode.Bf })
    }
    // ------------------------------------------------------------------ 2.1.1 / 11：缓存域名允许集合校验

    @Test
    fun `cached entry pointing to a revoked domain is not used and resolution falls back to search`() = runBlocking {
        val health = SourceHealthStore(schedule)
        val store = FakeStore().apply { cache(SourceMode.Silisili, "https://cached/1") }
        val api = FakeApi(
            search = { _, _ -> emptyList() },
            detail = { _, url ->
                if (url == "https://cached/1") detailBean("测试番", "第01集" to "ep1")
                else throw IllegalStateException("unexpected detail $url")
            },
        )
        val resolver = SourceResolver(api, store, health)
        resolver.cachedMatchAllowed = { false } // 模拟白名单被撤：该缓存域名不在允许集合
        val result = resolver.resolveConcurrent(
            title = "测试番",
            metadataId = 42,
            currentMode = SourceMode.Lz,
            now = now,
            deadlineMillis = deadline(),
        )
        assertTrue(result is SourceResolveResult.Failure)
        assertTrue("被撤域名的缓存快速路径不应再请求它", api.detailCalls.isEmpty())
        assertTrue("应回退到按标题搜索", api.searchCalls.isNotEmpty())
        assertTrue("不在允许集合的缓存条目被移除", store.map.isEmpty())
    }

    @Test
    fun `cached entry still used when its domain is allowed`() = runBlocking {
        val health = SourceHealthStore(schedule)
        val store = FakeStore().apply { cache(SourceMode.Silisili, "https://cached/1") }
        val api = FakeApi(
            search = { _, _ -> emptyList() },
            detail = { _, url ->
                if (url == "https://cached/1") detailBean("测试番", "第01集" to "ep1")
                else throw IllegalStateException("unexpected detail $url")
            },
        )
        val resolver = SourceResolver(api, store, health)
        resolver.cachedMatchAllowed = { true } // 用户自定义域名 / 内置域名 / 仍在白名单
        val result = resolver.resolveConcurrent(
            title = "测试番",
            metadataId = 42,
            currentMode = SourceMode.Lz,
            now = now,
            deadlineMillis = deadline(),
        )
        assertTrue(result is SourceResolveResult.Success)
        result as SourceResolveResult.Success
        assertTrue("允许的缓存域名仍走快速路径", result.fromCache)
        assertTrue(api.searchCalls.isEmpty())
    }
    // ------------------------------------------------------------------ fakes

    private fun FakeStore.cache(mode: SourceMode, url: String) {
        map["id:42"] = SourceMatch(
            mode = mode,
            detailUrl = url,
            siteTitle = "测试番",
            savedAt = now.minus(Duration.ofHours(2)),
        )
    }

    private class FakeStore : SourceMatchStore {
        val map = mutableMapOf<String, SourceMatch>()

        override fun get(key: String, now: Instant): SourceMatch? {
            val match = map[key] ?: return null
            return match.takeIf { Duration.between(it.savedAt, now) <= Duration.ofDays(7) }
        }

        override fun put(key: String, match: SourceMatch) {
            map[key] = match
        }

        override fun remove(key: String) {
            map.remove(key)
        }
    }

    private class FakeApi(
        private val search: suspend (SourceMode, String) -> List<AnimeBean> = { _, _ -> emptyList() },
        private val detail: suspend (SourceMode, String) -> AnimeDetailBean = { _, _ ->
            throw IllegalStateException("no detail")
        },
    ) : AnimeApi {
        /** (mode, 调用时刻 ms) */
        val searchCalls = CopyOnWriteArrayList<Pair<SourceMode, Long>>()

        /** (detailUrl, 调用时刻 ms) */
        val detailCalls = CopyOnWriteArrayList<Pair<String, Long>>()

        override suspend fun getAnimeDetail(detailUrl: String, mode: SourceMode): AnimeDetailBean {
            detailCalls += detailUrl to System.currentTimeMillis()
            return detail(mode, detailUrl)
        }

        override suspend fun getVideoData(episodeUrl: String, mode: SourceMode): VideoBean =
            throw IllegalStateException("no video")

        override suspend fun getSearchData(
            query: String,
            page: Int,
            mode: SourceMode,
        ): List<AnimeBean> {
            searchCalls += mode to System.currentTimeMillis()
            return search(mode, query)
        }
    }
}
