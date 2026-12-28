package com.lanlinju.animius.data.repository

import com.lanlinju.animius.data.remote.api.AnimeApi
import com.lanlinju.animius.data.remote.dto.AnimeBean
import com.lanlinju.animius.data.remote.dto.AnimeDetailBean
import com.lanlinju.animius.application.AnimeApplication
import com.lanlinju.animius.data.remote.parse.CmsDomainPolicy
import com.lanlinju.animius.data.remote.parse.CmsSource
import com.lanlinju.animius.domain.matching.EpisodeNumber
import com.lanlinju.animius.domain.matching.RankedCandidate
import com.lanlinju.animius.domain.matching.SearchQueries
import com.lanlinju.animius.domain.matching.TitleAliases
import com.lanlinju.animius.domain.matching.TitleMatcher
import com.lanlinju.animius.domain.matching.isJapaneseText
import com.lanlinju.animius.domain.model.AnimeDetail
import com.lanlinju.animius.domain.model.Episode
import com.lanlinju.animius.util.SourceFailureKind
import com.lanlinju.animius.util.SourceHealth
import com.lanlinju.animius.util.SourceHealthOrder
import com.lanlinju.animius.util.SourceHealthStore
import com.lanlinju.animius.util.SourceMode
import com.lanlinju.animius.util.SourceRiskMemory
import com.lanlinju.animius.util.SourceRiskSignal
import com.lanlinju.animius.util.FavouriteIdentity
import com.lanlinju.animius.util.SourceHolder
import com.lanlinju.animius.util.preferences
import com.lanlinju.animius.util.log
import java.util.Collections
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** 解析到的源：详情地址、站点标题、完整剧集列表，以及已取到的详情（避免详情页重复请求） */
data class ResolvedSource(
    val mode: SourceMode,
    val detailUrl: String,
    val siteTitle: String,
    val episodes: List<Episode>,
    val detail: AnimeDetail,
)

/** 换源后的一集：新源的剧集列表 + 对应集号 + 已解析出的视频地址 */
data class ResolvedEpisode(
    val mode: SourceMode,
    val detailUrl: String,
    val siteTitle: String,
    val episodes: List<Episode>,
    val episodeIndex: Int,
    val episodeUrl: String,
    val episodeName: String,
    val videoUrl: String,
    val headers: Map<String, String>,
)

/**
 * 一个源「为什么没匹配上」的结构化诊断（tv.8 切片 3）。
 *
 * 只写 `BehaviorTrace` 日志，界面仍是一句话（用户 2026-10-22 拍板），
 * 供 AI 判断到底是「站里没有」还是「门槛太严」。
 */
data class MatchDiagnostics(
    /** 真正发出去的搜索次数（关键词，每源最多 [SearchQueries.DEFAULT_MAX] 次） */
    val queriesTried: Int = 0,
    /** 搜到的候选条数合计（每个关键词的结果条数累加） */
    val candidateCount: Int = 0,
    /** 最接近的候选标题：优先「可信但详情不合格」的那条，其次第一条被门槛拒掉的 */
    val nearestCandidate: String? = null,
    /** [nearestCandidate] 被拒的理由 */
    val rejectReason: String? = null,
)

data class SourceAttemptFailure(
    val mode: SourceMode,
    val reason: String,
    /** 结构化诊断；「总预算耗尽」「超时」这类没真正探测的失败为 null */
    val diagnostics: MatchDiagnostics? = null,
    /** 失败分类（2.1.1 / 07）：决定是否记冷却；旧调用点默认 NONE（不记） */
    val kind: SourceFailureKind = SourceFailureKind.NONE,
)

data class ResolveProgress(
    val index: Int,
    val total: Int,
    val mode: SourceMode,
    /** 同时在飞的源数量；1 表示串行（风控降级后也会回到 1） */
    val concurrency: Int = 1,
)

sealed interface SourceResolveResult {
    data class Success(val source: ResolvedSource, val fromCache: Boolean) : SourceResolveResult
    data class Failure(val attempts: List<SourceAttemptFailure>) : SourceResolveResult
}

sealed interface EpisodeResolveResult {
    data class Success(val episode: ResolvedEpisode) : EpisodeResolveResult
    data class Failure(val attempts: List<SourceAttemptFailure>) : EpisodeResolveResult
}

/**
 * 「元数据标题 → 可用源」解析。
 *
 * 候选顺序：当前源优先（尊重用户选择），其余按固定顺序兜底；已知长期打不开的源排最后；
 * 2 小时内被风控（403/验证码）过的源再往后排（只影响排序、不剔除，见 [SourceRiskMemory]）。
 * 每个源有独立时间预算，整体有总预算，避免一个坏源拖住整次点播。
 * 匹配规则见 [TitleMatcher]：宁可找不到源，也不能进错番。
 *
 * 源内怎么试（tv.8 切片 3，用户 2026-10-22 拍板收窄）：
 * 关键词来自 [SearchQueries]（中文标题 → 中文别名 → 拉丁别名 → 日文原名，上限 [MAX_QUERIES]），
 * **按顺序串行**搜第 1 页；候选按 [TitleMatcher.rankCandidates] 的分数顺序验证详情，
 * 每源最多 [MAX_DETAIL_VERIFICATIONS] 次。源内并发（实测更慢：嘶哩嘶哩 4.96→5.32s、
 * Age动漫 1.84→2.45s）与搜索翻页（76 次零收益、请求 +34%）在只读实验里都证明是负收益，已移除。
 * 源之间的并发仍由 [resolveConcurrent] 负责，两者互不影响。
 */
@Singleton
class SourceResolver @Inject constructor(
    private val animeApi: AnimeApi,
    private val matchStore: SourceMatchStore,
    private val healthStore: SourceHealthStore = SourceHealthStore(),
) {

    companion object {
        /** 单个源的搜索 + 详情预算 */
        const val PER_SOURCE_TIMEOUT_MS = 12_000L

        /** 一次解析（最多 4 个源：量子/暴风/魔都/Silisili）的总预算 */
        const val OVERALL_TIMEOUT_MS = 45_000L

        /**
         * 换源时单个源的预算：搜索 + 详情 + 视频解析。
         * 实测嘶哩嘶哩解析一集约 13s（搜索 2.8 + 详情 5 + 视频 5），12s 会误判超时。
         */
        const val EPISODE_PER_SOURCE_TIMEOUT_MS = 20_000L

        /** 换源的整体预算：给两个慢源留出余量 */
        const val EPISODE_OVERALL_TIMEOUT_MS = 60_000L

        /**
         * 每个源最多尝试的搜索关键词数（中文标题 + 原名 + 别名）。
         * 上限的唯一出处是 [SearchQueries.DEFAULT_MAX]，这里只做转发，避免两处数字漂移。
         */
        private const val MAX_QUERIES = SearchQueries.DEFAULT_MAX

        /** 单源最多详情验证次数（第 1 名 + 第 2 名候选） */
        private const val MAX_DETAIL_VERIFICATIONS = 2

        /** 第 2 次详情验证前要求的最少剩余预算；不足就放弃，不硬撑 */
        private const val MIN_VERIFY_BUDGET_MS = 4_000L

        /**
         * 并发选源默认上限 = 在用源数 4（2026-12-26 用户拍板，推翻 2026-10-21「并发 3」）：
         * Agedm 停用后候选只剩 4 个（当前源 + 3 兜底）。
         * 2.1.1 / 07 起：健康源 t=0 全并发，冷却/风控源只延迟启动（不再有局部降级）。
         */
        const val DEFAULT_CONCURRENCY = 4

        /**
         * 并发路径的总预算（卡 §5「最坏 ≤20s」）。
         *
         * 结构性最坏：4 个候选 / 4 并发 = 1 批 × 每源 [PER_SOURCE_TIMEOUT_MS] 12s = 12s；
         * 若调用方把并发压到 3，则第 1 批最多 12s、第 2 批只剩 8s，不足即记「总预算耗尽」。
         * 并发路径仍收口到 20s 兜底。串行 [resolve] 仍用 [OVERALL_TIMEOUT_MS]（45s），行为不变。
         */
        const val CONCURRENT_OVERALL_TIMEOUT_MS = 20_000L

        /**
         * 固定兜底顺序（2026-10-22 tv.9 切片 1）：采集源在前、Silisili 最后兜底。
         * Skr/Girigiri/Gugufan/Jzacg 已失效或库存过小，移出候选（代码保留，域名恢复后可改回）；
         * Agedm 2026-12-26 起同样移出候选（代码保留）。
         */
        private val FALLBACK_ORDER = listOf(
            SourceMode.Lz,
            SourceMode.Bf,
            SourceMode.Md,
            SourceMode.Silisili,
        )
    }

    fun cacheKey(metadataId: Long, title: String): String =
        if (metadataId > 0) "id:$metadataId" else "title:${TitleMatcher.normalize(title)}"

    /**
     * 播放取址失败时清掉该番的解析缓存：详情能打开不代表能播（例如 Age动漫
     * 部分条目提示「网页端不提供播放」），不清掉会 7 天内一直命中坏源。
     */
    fun invalidate(metadataId: Long, title: String) {
        matchStore.remove(cacheKey(metadataId, title))
    }

    /**
     * 2.1.1 / 11（QA must-fix）：缓存快速路径使用前校验域名仍在「当前允许候选集合」——
     * 内置候选 + 用户自定义 + 远程 `sources` + 当前白名单。白名单被撤后，旧 `SourceMatch`
     * 指向的域名不在集合里 → 不走缓存快速路径、按普通解析（不批量删表，避免误删用户自定义域名）。
     * 非采集源（Silisili 等）与取不出域名的地址不受此校验影响。
     * `internal var` 只为 JVM 单测注入假校验（生产用默认实现）。
     */
    internal var cachedMatchAllowed: (SourceMatch) -> Boolean = { defaultCachedMatchAllowed(it) }

    private fun defaultCachedMatchAllowed(match: SourceMatch): Boolean {
        if (!FavouriteIdentity.isCms(match.mode)) return true
        val origin = CmsDomainPolicy.originOf(match.detailUrl) ?: return true
        val source = runCatching { SourceHolder.getSource(match.mode) }.getOrNull() as? CmsSource ?: return true
        val user = runCatching {
            AnimeApplication.getInstance().preferences.getString(source.KEY_SOURCE_DOMAIN, null)
        }.getOrNull()
        val remote = runCatching {
            val loader = CmsSource.sharedSourcesLoader
            loader.cachedDomains(match.mode.name) + loader.cachedWhitelistDomains(match.mode.name)
        }.getOrDefault(emptyList())
        val allowed = source.CANDIDATE_DOMAINS + listOfNotNull(user) + remote
        return CmsDomainPolicy.isOriginAllowed(origin, allowed)
    }

    /** 换源/播放成功后记住可用源，下次进入直接命中 */
    fun remember(
        metadataId: Long,
        title: String,
        mode: SourceMode,
        detailUrl: String,
        siteTitle: String,
    ) {
        matchStore.put(
            cacheKey(metadataId, title),
            SourceMatch(mode, detailUrl, siteTitle, Instant.now()),
        )
    }

    fun candidates(currentMode: SourceMode, exclude: Set<SourceMode> = emptySet()): List<SourceMode> {
        // 非在用源（如已停用的 Agedm，或旧缓存/旧偏好带来的 currentMode）不参与候选
        val modes = (listOf(currentMode) + FALLBACK_ORDER).distinct()
            .filter { it.selectable }
            .filterNot { it in exclude }
        // 风控软跳过（2026-10-23 批次 2）：2 小时内被拦过的源排到最后；用户明确选的当前源不受影响
        val risked = modes.filter { SourceRiskMemory.isRecent(it) }.toSet()
        return SourceRiskMemory.order(modes, risked, current = currentMode)
    }

    /**
     * 风控软跳过：**单个源失败时即时**写记忆（不是等整轮失败——「当前源 403、兜底源顶上」
     * 这种最常见情况也必须记住，否则下一轮还会先撞同一个 403）。
     * 业务性失败（无匹配/超时）不记，见 [SourceRiskSignal.isRiskControl]。
     */
    private fun markRiskIfNeeded(mode: SourceMode, reason: String?) {
        if (!SourceRiskSignal.isRiskControl(reason)) return
        SourceRiskMemory.mark(mode)
        "SOURCE risk remembered mode=$mode reason=${reason.orEmpty().take(60)}".log("BehaviorTrace")
    }

    /**
     * 解析一部番在哪个源可看。
     *
     * @param title 中文标题（元数据 `name_cn`，为空时用原名）
     * @param originalTitle 原名（中文搜索无结果时的兜底查询）
     * @param aliases 同一部番的其他名字（内置别名表 + Bangumi 别名），用于搜索与候选校验
     * @param expectedEpisodes 元数据的 `total_episodes`，用于详情复核时的集数吻合度打分；0 = 不比较
     * @param metadataId Bangumi id，用于缓存键
     * @param currentMode 用户当前选择的源，作为第一候选
     */
    suspend fun resolve(
        title: String,
        originalTitle: String = "",
        aliases: List<String> = emptyList(),
        expectedEpisodes: Int = 0,
        metadataId: Long = 0,
        currentMode: SourceMode,
        exclude: Set<SourceMode> = emptySet(),
        now: Instant = Instant.now(),
        deadlineMillis: Long = System.currentTimeMillis() + OVERALL_TIMEOUT_MS,
        onProgress: (ResolveProgress) -> Unit = {},
    ): SourceResolveResult = withContext(Dispatchers.IO) {
        val allAliases = mergeAliases(title, aliases)
        val queries = searchTitles(title, originalTitle, allAliases)
        if (queries.isEmpty()) {
            return@withContext SourceResolveResult.Failure(
                listOf(SourceAttemptFailure(currentMode, "标题为空"))
            )
        }

        val key = cacheKey(metadataId, title)
        val attempts = mutableListOf<SourceAttemptFailure>()

        // 1) 先试 7 天内的解析缓存：只跳过搜索，详情仍要重新取（集数会更新）
        var cached = matchStore.get(key, now)
        if (cached != null && !cached.mode.selectable) {
            // 旧版本缓存里可能还有已停用源（如 Agedm），直接丢弃，避免继续命中坏源
            matchStore.remove(key)
            cached = null
        }
        if (cached != null && cached.mode.selectable && cached.mode !in exclude && !cachedMatchAllowed(cached)) {
            // 2.1.1 / 11：域名已不在当前允许候选集合（如白名单被撤）→ 丢弃该条缓存，按普通解析
            matchStore.remove(key)
            cached = null
        }
        if (cached != null && cached.mode.selectable && cached.mode !in exclude) {
            val fromCache = try {
                withTimeoutOrNull(PER_SOURCE_TIMEOUT_MS) { loadCached(cached, title, allAliases) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (fromCache != null) {
                "SOURCE resolve cache=hit key=$key mode=${cached.mode} title=${cached.siteTitle}"
                    .log("BehaviorTrace")
                return@withContext SourceResolveResult.Success(fromCache, fromCache = true)
            }
            matchStore.remove(key)
            attempts += SourceAttemptFailure(cached.mode, "缓存详情失效")
        }

        // 2) 逐源搜索；第一个可信匹配且能拿到剧集的源胜出
        val modes = candidates(currentMode, exclude)
        for ((index, mode) in modes.withIndex()) {
            onProgress(ResolveProgress(index + 1, modes.size, mode))

            val remaining = deadlineMillis - System.currentTimeMillis()
            if (remaining <= 0) {
                attempts += SourceAttemptFailure(mode, "总预算耗尽")
                break
            }

            val budget = minOf(PER_SOURCE_TIMEOUT_MS, remaining)
            val source = try {
                withTimeoutOrNull(budget) {
                    findSource(
                        mode = mode,
                        queries = queries,
                        aliases = allAliases,
                        title = title,
                        expectedEpisodes = expectedEpisodes,
                        deadlineAt = System.currentTimeMillis() + budget,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: NoMatchingSourceException) {
                attempts += SourceAttemptFailure(mode, e.message ?: "没有匹配条目", e.diagnostics)
                null
            } catch (e: Exception) {
                attempts += SourceAttemptFailure(mode, e.message ?: e.javaClass.simpleName)
                null
            }

            if (source == null) {
                if (attempts.none { it.mode == mode }) {
                    attempts += SourceAttemptFailure(mode, "超时")
                }
                attempts.lastOrNull { it.mode == mode }?.let { markRiskIfNeeded(mode, it.reason) }
                continue
            }

            matchStore.put(
                key,
                SourceMatch(source.mode, source.detailUrl, source.siteTitle, now),
            )
            // 注意：必须先把整行拼好再 .log()——`"a" + "b".log()` 只会记录最后一段
            val okLog = "SOURCE resolve ok key=$key mode=${source.mode} " +
                "title=${source.siteTitle} episodes=${source.episodes.size}"
            okLog.log("BehaviorTrace")
            return@withContext SourceResolveResult.Success(source, fromCache = false)
        }

        val failLog = "SOURCE resolve failed key=$key attempts=" +
            attempts.joinToString { "${it.mode}:${it.reason}" }
        failLog.log("BehaviorTrace")
        SourceResolveResult.Failure(attempts)
    }

    /**
     * 详情选源（2.1.1 / 07）：缓存快速路径 + 冷却错峰 + 真实失败记忆（用户拍板的最终版 B）。
     *
     * 规则：
     * - 缓存源健康（无风控/普通冷却/快速路径跳过）时 t=0 只发缓存源（独立协程 12 s 预算，
     *   不因 5 s 取消）；5 s 未返回或快速失败 → 立即启动其余健康源；缓存源继续跑，
     *   慢但可用（如 7 s 成功）仍可成功；
     * - 无缓存 / 缓存源不健康：健康源（含当前源）t=0 并发；普通冷却源晚 1.5 s、
     *   风控源晚 3 s；全部不健康 → 最轻的一个 t=0，其余按级别；延迟按每源独立错峰；
     * - 任一源成功 → 立即取消所有未完成请求（含缓存源）；取消不算失败、不记冷却；
     * - 成功清该源记忆并写缓存；已返回的失败按分类记冷却（风控 2 h / 普通 10 min / 业务不记）；
     * - 缓存源 5 s 未返回被其他源抢先（或快速失败）→ 记「快速路径失败」，10 分钟内不再 0 s 单独先试；
     * - 全失败：attempts 完整（含「总预算耗尽」），文案/重试/去搜索入口不变。
     *
     * 2.1.1 / 07 删除了旧版「concurrency/riskStreak 局部降级」（4→3→2→1 没有下一批、下次又回 4
     * 的假降级）；冷却/风控改为持久记忆驱动，只影响排序与启动延迟（跨请求生效），不剔除候选。
     *
     * @param maxConcurrency 同时在飞的源上限，默认 [DEFAULT_CONCURRENCY]（= 在用源数 4）
     * @param deadlineMillis 整轮并发探测的总预算，默认 [CONCURRENT_OVERALL_TIMEOUT_MS]（20s）
     * @param onProgress 每启动一个源回调一次；`concurrency` = 本轮同时启动的健康源数
     * @param preferredMode 「默认播放源」指定的源（2.1.1 / 08）：非 null 时只在排序上把这个源
     *   排前（健康时最前），其他源仍会试；**null = 自动**（不带用户偏好，候选从内置
     *   `FALLBACK_ORDER` 起按健康度/缓存排）。它不改变 [currentMode]（条目所属源）的任何用途。
     */
    suspend fun resolveConcurrent(
        title: String,
        originalTitle: String = "",
        aliases: List<String> = emptyList(),
        expectedEpisodes: Int = 0,
        metadataId: Long = 0,
        currentMode: SourceMode,
        preferredMode: SourceMode? = null,
        exclude: Set<SourceMode> = emptySet(),
        now: Instant = Instant.now(),
        deadlineMillis: Long = System.currentTimeMillis() + CONCURRENT_OVERALL_TIMEOUT_MS,
        maxConcurrency: Int = DEFAULT_CONCURRENCY,
        onProgress: (ResolveProgress) -> Unit = {},
    ): SourceResolveResult = withContext(Dispatchers.IO) {
        val allAliases = mergeAliases(title, aliases)
        val queries = searchTitles(title, originalTitle, allAliases)
        if (queries.isEmpty()) {
            return@withContext SourceResolveResult.Failure(
                listOf(
                    SourceAttemptFailure(
                        currentMode,
                        "标题为空",
                        kind = SourceFailureKind.BUSINESS,
                    )
                )
            )
        }

        val key = cacheKey(metadataId, title)

        // 1) 缓存条目：只作为「缓存快速路径」的候选；缓存源不健康（风控/普通冷却/快速路径跳过）
        //    或不存在时，全部候选按健康度错峰（缓存条目仍在普通候选里）。
        var cached = matchStore.get(key, now)
        if (cached != null && !cached.mode.selectable) {
            // 旧版本缓存里可能还有已停用源（如 Agedm），直接丢弃，避免继续命中坏源
            matchStore.remove(key)
            cached = null
        }
        if (cached != null && cached.mode.selectable && cached.mode !in exclude && !cachedMatchAllowed(cached)) {
            // 2.1.1 / 11：白名单被撤后不再用指向被撤域名的缓存快速路径
            matchStore.remove(key)
            cached = null
        }
        val cacheMatch = cached?.takeIf { it.mode.selectable && it.mode !in exclude }
        val fastPathCache = cacheMatch?.takeIf {
            healthStore.health(it.mode) == SourceHealth.HEALTHY &&
                !healthStore.isFastPathSkipped(it.mode)
        }
        val fastPathUsed = fastPathCache != null
        val cachedMode = cacheMatch?.mode

        val modes = detailCandidates(preferredMode, exclude)
        val total = modes.size
        val limit = maxConcurrency.coerceAtLeast(1)

        val failures = Collections.synchronizedList(mutableListOf<ProbeResult>())
        var successProbe: ProbeResult? = null
        var cacheSpilled = false

        coroutineScope {
            val results = Channel<ProbeResult>(Channel.UNLIMITED)
            val jobs = Collections.synchronizedMap(mutableMapOf<SourceMode, Job>())
            val started = AtomicInteger(0)
            val semaphore = Semaphore(limit)

            fun launchProbe(
                mode: SourceMode,
                delayMs: Long,
                fromCache: Boolean,
                report: Boolean,
                concurrency: Int,
            ) {
                jobs[mode] = launch(Dispatchers.IO) {
                    var probe = ProbeResult(mode, null, "探测异常", null, SourceFailureKind.NORMAL)
                    try {
                        if (delayMs > 0) delay(delayMs)
                        semaphore.withPermit {
                            if (report) {
                                onProgress(
                                    ResolveProgress(
                                        index = started.incrementAndGet(),
                                        total = total,
                                        mode = mode,
                                        concurrency = concurrency,
                                    )
                                )
                            }
                            probe = if (fromCache && cacheMatch != null) {
                                probeCached(
                                    mode = mode,
                                    cached = cacheMatch,
                                    deadlineMillis = deadlineMillis,
                                    title = title,
                                    aliases = allAliases,
                                )
                            } else {
                                probeSource(
                                    mode = mode,
                                    queries = queries,
                                    aliases = allAliases,
                                    title = title,
                                    expectedEpisodes = expectedEpisodes,
                                    deadlineMillis = deadlineMillis,
                                )
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // onProgress（UI 进度回调）或探测本身抛异常也要回传结果，
                        // 否则 receive() 会永久挂起（trySend 在 finally 里兜底）
                        probe = ProbeResult(
                            mode,
                            null,
                            e.message ?: e.javaClass.simpleName,
                            null,
                            SourceFailureKind.NORMAL,
                        )
                    } finally {
                        results.trySend(probe)
                    }
                }
            }

            suspend fun awaitResult(): ProbeResult? {
                val remaining = deadlineMillis - System.currentTimeMillis()
                if (remaining <= 0) return null
                return withTimeoutOrNull(remaining) { results.receive() }
            }

            var pending: Int
            if (fastPathUsed && cachedMode != null) {
                // t=0 只发缓存源（不报进度：与旧缓存快路径一致）
                launchProbe(cachedMode, 0L, fromCache = true, report = false, concurrency = 1)
                pending = 1
                val first = withTimeoutOrNull(healthStore.schedule.cacheFastPathWaitMs) {
                    results.receive()
                }
                if (first == null) {
                    cacheSpilled = true
                } else {
                    pending = 0
                    if (first.source != null) successProbe = first else failures += first
                }
                if (successProbe == null) {
                    // 缓存源快速失败或 5 s 未返回：立即启动其余候选（健康 0、普通 1.5 s、风控 3 s）；
                    // 缓存源不取消，继续跑到 12 s/总预算
                    val rest = modes.filterNot { it == cachedMode }
                    val restHealthy = rest.count { healthStore.health(it) == SourceHealth.HEALTHY }
                    // 5 s 超窗时缓存源仍在飞，进度里的并发数把它算上（快速失败则只剩其余源）
                    val reportConcurrency = (restHealthy + if (cacheSpilled) 1 else 0).coerceAtLeast(1)
                    rest.forEachIndexed { index, mode ->
                        launchProbe(
                            mode = mode,
                            delayMs = detailDelay(mode, index, restHealthy),
                            fromCache = false,
                            report = true,
                            concurrency = reportConcurrency,
                        )
                    }
                    pending += rest.size
                }
            } else {
                val healthyCount = modes.count { healthStore.health(it) == SourceHealth.HEALTHY }
                val reportConcurrency = if (healthyCount > 0) minOf(healthyCount, limit) else 1
                modes.forEachIndexed { index, mode ->
                    launchProbe(
                        mode = mode,
                        delayMs = detailDelay(mode, index, healthyCount),
                        fromCache = false,
                        report = true,
                        concurrency = reportConcurrency,
                    )
                }
                pending = modes.size
            }

            while (successProbe == null && pending > 0) {
                val next = awaitResult() ?: break
                pending--
                if (next.source != null) {
                    successProbe = next
                } else {
                    failures += next
                }
            }

            // 成功 / 预算耗尽：立即取消所有未完成请求（含缓存源）；取消不算失败、不记冷却
            jobs.values.forEach { it.cancel() }
        }

        val succeeded = successProbe
        val returnedFailures = failures.toList()
        // 已返回的失败按分类记冷却（被取消未返回的不在此列）
        returnedFailures.forEach { recordFailure(it) }

        if (succeeded != null) {
            val source = succeeded.source!!
            healthStore.clear(succeeded.mode)
            if (!succeeded.fromCache) {
                matchStore.put(key, SourceMatch(source.mode, source.detailUrl, source.siteTitle, now))
            }
            // 缓存源快速失败 / 5 s 未返回被抢先 → 退出 0 s 快速路径（重新成功即恢复）
            if (fastPathUsed && cachedMode != null && succeeded.mode != cachedMode) {
                healthStore.markFastPathFailure(cachedMode)
                if (cacheSpilled && returnedFailures.none { it.mode == cachedMode }) {
                    healthStore.markNormalFailure(cachedMode)
                }
            }
            if (cachedMode != null && returnedFailures.any { it.mode == cachedMode }) {
                matchStore.remove(key)
            }
            val okLog = "SOURCE resolve ok key=$key mode=${source.mode} " +
                "title=${source.siteTitle} episodes=${source.episodes.size} cache=${succeeded.fromCache}"
            okLog.log("BehaviorTrace")
            return@withContext SourceResolveResult.Success(source, fromCache = succeeded.fromCache)
        }

        // 全部失败 / 预算耗尽：已返回的失败 + 未返回的「总预算耗尽」，attempts 完整
        val attempts = mutableListOf<SourceAttemptFailure>()
        returnedFailures.forEach { attempts += it.toFailure() }
        val seen = returnedFailures.map { it.mode }.toSet()
        modes.filterNot { it in seen }.forEach {
            attempts += SourceAttemptFailure(it, "总预算耗尽", kind = SourceFailureKind.NONE)
        }
        if (fastPathUsed && cachedMode != null) {
            healthStore.markFastPathFailure(cachedMode)
            if (cacheSpilled && returnedFailures.none { it.mode == cachedMode }) {
                healthStore.markNormalFailure(cachedMode)
            }
        }
        if (cachedMode != null && returnedFailures.any { it.mode == cachedMode }) {
            matchStore.remove(key)
        }
        val failLog = "SOURCE resolve failed key=$key attempts=" +
            attempts.joinToString { "${it.mode}:${it.reason}" }
        failLog.log("BehaviorTrace")
        SourceResolveResult.Failure(attempts)
    }

    /**
     * 详情选源候选顺序（2.1.1 / 07 + 08）：
     * - [preferredMode] 非 null（「默认播放源」指定了源）：该源放最前，再按健康度排；
     * - [preferredMode] 为 null（自动）：**不带用户偏好**，候选从内置 [FALLBACK_ORDER] 起按健康度排；
     * - 健康源在前 → 普通冷却 → 风控；**不剔除任何候选**（仍全试，只影响顺序与启动延迟）。
     */
    internal fun detailCandidates(
        preferredMode: SourceMode?,
        exclude: Set<SourceMode> = emptySet(),
    ): List<SourceMode> {
        val base = if (preferredMode != null) listOf(preferredMode) + FALLBACK_ORDER else FALLBACK_ORDER
        val modes = base.distinct()
            .filter { it.selectable }
            .filterNot { it in exclude }
        return SourceHealthOrder.order(modes, healthStore::health, current = preferredMode)
    }

    /**
     * 详情选源每个候选的启动延迟（每源独立错峰）：
     * 健康 0；普通冷却 1.5 s；风控 3 s；全部不健康时最轻的一个（排序后第一个）t=0 立即发。
     */
    private fun detailDelay(mode: SourceMode, index: Int, healthyCount: Int): Long {
        val health = healthStore.health(mode)
        if (health == SourceHealth.HEALTHY) return 0L
        if (healthyCount == 0 && index == 0) return 0L
        return when (health) {
            SourceHealth.RISK -> healthStore.schedule.riskDelayMs
            SourceHealth.NORMAL_COOLDOWN -> healthStore.schedule.normalDelayMs
            SourceHealth.HEALTHY -> 0L
        }
    }

    /** 失败分类 → 源级记忆：风控 2 小时 / 普通 10 分钟 / 业务与不计入不记 */
    private fun recordFailure(probe: ProbeResult) {
        when (probe.kind) {
            SourceFailureKind.RISK -> {
                healthStore.markRisk(probe.mode)
                "SOURCE health risk mode=${probe.mode} reason=${probe.reason.orEmpty().take(60)}"
                    .log("BehaviorTrace")
            }

            SourceFailureKind.NORMAL -> {
                healthStore.markNormalFailure(probe.mode)
                "SOURCE health cooldown mode=${probe.mode} reason=${probe.reason.orEmpty().take(60)}"
                    .log("BehaviorTrace")
            }

            SourceFailureKind.BUSINESS, SourceFailureKind.NONE -> Unit
        }
    }

    /** 单次探测结果：成功带 [source]；失败带原因/诊断/分类；[fromCache] 表示走的是缓存详情快路径 */
    private data class ProbeResult(
        val mode: SourceMode,
        val source: ResolvedSource?,
        val reason: String?,
        val diagnostics: MatchDiagnostics?,
        val kind: SourceFailureKind,
        val fromCache: Boolean = false,
    ) {
        fun toFailure(): SourceAttemptFailure =
            SourceAttemptFailure(mode, reason ?: "未知错误", diagnostics, kind)
    }

    /** 单源探测：预算取「单源预算」与「整体剩余」的较小值，超时/异常都转成失败原因与分类 */
    private suspend fun probeSource(
        mode: SourceMode,
        queries: List<String>,
        aliases: List<String>,
        title: String,
        expectedEpisodes: Int,
        deadlineMillis: Long,
    ): ProbeResult {
        val remaining = deadlineMillis - System.currentTimeMillis()
        if (remaining <= 0) {
            return ProbeResult(mode, null, "总预算耗尽", null, SourceFailureKind.NONE)
        }
        val budget = minOf(PER_SOURCE_TIMEOUT_MS, remaining)
        return try {
            val source = withTimeoutOrNull(budget) {
                findSource(
                    mode = mode,
                    queries = queries,
                    aliases = aliases,
                    title = title,
                    expectedEpisodes = expectedEpisodes,
                    deadlineAt = System.currentTimeMillis() + budget,
                )
            }
            if (source == null) {
                ProbeResult(mode, null, "超时", null, SourceFailureKind.NORMAL)
            } else {
                ProbeResult(mode, source, null, null, SourceFailureKind.NONE)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: NoMatchingSourceException) {
            val kind = if (e.riskControl) SourceFailureKind.RISK else SourceFailureKind.classify(e.message)
            ProbeResult(mode, null, e.message ?: "没有匹配条目", e.diagnostics, kind)
        } catch (e: Exception) {
            ProbeResult(
                mode,
                null,
                e.message ?: e.javaClass.simpleName,
                null,
                SourceFailureKind.classify(e),
            )
        }
    }

    /** 缓存详情快路径：只发一次详情请求（不搜索）；失败按异常分类（超时/403 等） */
    private suspend fun probeCached(
        mode: SourceMode,
        cached: SourceMatch,
        deadlineMillis: Long,
        title: String,
        aliases: List<String>,
    ): ProbeResult {
        val remaining = deadlineMillis - System.currentTimeMillis()
        if (remaining <= 0) {
            return ProbeResult(mode, null, "总预算耗尽", null, SourceFailureKind.NONE)
        }
        val budget = minOf(PER_SOURCE_TIMEOUT_MS, remaining)
        return try {
            val fromCache = withTimeoutOrNull(budget) { loadCached(cached, title, aliases) }
            if (fromCache != null) {
                ProbeResult(mode, fromCache, null, null, SourceFailureKind.NONE, fromCache = true)
            } else {
                ProbeResult(mode, null, "缓存详情失效", null, SourceFailureKind.NORMAL)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ProbeResult(
                mode,
                null,
                e.message ?: "缓存详情失效",
                null,
                SourceFailureKind.classify(e),
            )
        }
    }

    /**
     * 取不到播放地址时，按集号在下一个源里找同一集。
     *
     * 串行循环保持原样（ADR-0005 的后续动作另开卡）；关键词与候选排序顺带用上 [SearchQueries]
     * 与 [TitleMatcher.rankCandidates]，与详情选源同一套规则。
     *
     * 2.1.1 / 07：**不应用**详情选源的冷却/延迟/快速路径（行为与之前完全一致，换集另开卡）。
     *
     * @param episodeNumber 已归一化的集号（[EpisodeNumber.canonical]）；`movie` 表示剧场版
     * @param aliases 同一部番的其他名字（内置别名表 + Bangumi 别名）
     * @param exclude 已失败的源（通常包含当前源）
     */
    suspend fun resolveEpisode(
        title: String,
        originalTitle: String = "",
        aliases: List<String> = emptyList(),
        episodeNumber: String,
        currentMode: SourceMode,
        exclude: Set<SourceMode> = setOf(currentMode),
        deadlineMillis: Long = System.currentTimeMillis() + EPISODE_OVERALL_TIMEOUT_MS,
        onProgress: (ResolveProgress) -> Unit = {},
    ): EpisodeResolveResult = withContext(Dispatchers.IO) {
        val allAliases = mergeAliases(title, aliases)
        val queries = searchTitles(title, originalTitle, allAliases)
        if (queries.isEmpty()) {
            return@withContext EpisodeResolveResult.Failure(
                listOf(SourceAttemptFailure(currentMode, "标题为空"))
            )
        }

        val target = EpisodeNumber.canonical(episodeNumber)
        val attempts = mutableListOf<SourceAttemptFailure>()
        val modes = candidates(currentMode, exclude)

        for ((index, mode) in modes.withIndex()) {
            onProgress(ResolveProgress(index + 1, modes.size, mode))

            val remaining = deadlineMillis - System.currentTimeMillis()
            if (remaining <= 0) {
                attempts += SourceAttemptFailure(mode, "总预算耗尽")
                break
            }

            val episode = try {
                withTimeoutOrNull(minOf(EPISODE_PER_SOURCE_TIMEOUT_MS, remaining)) {
                    findEpisode(mode, queries, target, allAliases, title = title)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                attempts += SourceAttemptFailure(mode, e.message ?: e.javaClass.simpleName)
                null
            }

            if (episode == null) {
                if (attempts.none { it.mode == mode }) {
                    attempts += SourceAttemptFailure(mode, "超时")
                }
                attempts.lastOrNull { it.mode == mode }?.let { markRiskIfNeeded(mode, it.reason) }
                continue
            }

            "SOURCE switch from=$currentMode to=${episode.mode} ep=$target".log("BehaviorTrace")
            return@withContext EpisodeResolveResult.Success(episode)
        }

        val failLog = "SOURCE switch failed from=$currentMode ep=$target attempts=" +
            attempts.joinToString { "${it.mode}:${it.reason}" }
        failLog.log("BehaviorTrace")
        EpisodeResolveResult.Failure(attempts)
    }

    /**
     * 单源找源：按 [SearchQueries] 的关键词顺序**串行**搜第 1 页，
     * 第一个「可信候选 + 详情合格」的条目胜出；失败时带上结构化诊断抛 [NoMatchingSourceException]。
     *
     * 不并发、不翻页（用户 2026-10-22 拍板）：源内并发 2 实测更慢，翻页 76 次零收益还多 34% 请求。
     * 串行下预算靠 [SourceProbeState.canProbeMore] 守住：没预算、验证次数用完、
     * 或第 2 次验证前不足 [MIN_VERIFY_BUDGET_MS] 时立刻停手，不把请求花在来不及确认的候选上。
     */
    private suspend fun findSource(
        mode: SourceMode,
        queries: List<String>,
        aliases: List<String>,
        title: String = "",
        expectedEpisodes: Int = 0,
        deadlineAt: Long = System.currentTimeMillis() + PER_SOURCE_TIMEOUT_MS,
    ): ResolvedSource {
        // 采集源不吃日文原名（实验 0 命中）：只给 Agedm 发，省请求（2026-10-22 tv.9 切片 2）。
        // Agedm 2026-12-26 起 selectable=false：当前在用源都不会发日文原名，分支保留供恢复。
        val effectiveQueries = queriesFor(mode, queries)
        if (effectiveQueries.isEmpty()) {
            throw NoMatchingSourceException("日文原名不再发送（Agedm 已停用）")
        }
        val state = SourceProbeState(
            mode = mode,
            aliases = aliases,
            expectedEpisodes = expectedEpisodes,
            deadlineAt = deadlineAt,
            title = title,
            stem = SearchQueries.mainStem(title),
        )
        for (query in effectiveQueries) {
            if (!state.canProbeMore()) break
            val source = probeQuery(state, query)
            if (source != null) return source
        }

        val reason = state.lastReason ?: "没有匹配条目"
        val failLog = "MATCH fail mode=${mode.name} queries=${state.queriesTried} " +
            "candidates=${state.candidateCount} nearest=${state.nearestCandidate?.take(40) ?: "-"} " +
            "reject=${state.rejectReason ?: "-"}"
        failLog.log("BehaviorTrace")
        throw NoMatchingSourceException(reason, state.diagnostics(), state.lastRiskControl)
    }

    /**
     * 一个关键词的一次探测（只取第 1 页）：搜索 → [TitleMatcher.rankCandidates] 打分排序 → 按分数顺序验证详情。
     *
     * 探测请求抛异常（403/验证码/网络）时**整源立刻失败**并把异常抛给上层：与改造前一致，
     * 风控信号靠异常文本传给 [SourceRiskSignal] 触发降级，不会被吞成「搜索无匹配」。
     */
    private suspend fun probeQuery(state: SourceProbeState, query: String): ResolvedSource? {
        val results = try {
            animeApi.getSearchData(query, 1, state.mode)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 搜索请求本身失败（403/验证码/网络）：也要留诊断，否则卡 §5-5「每个源都有诊断」不成立。
            // 异常文本原样带进 reason，SourceRiskSignal 仍能识别风控并触发降级。
            state.queriesTried += 1
            val reason = e.message ?: e.javaClass.simpleName
            state.setReason(reason, riskControl = SourceRiskSignal.isRiskControlError(e))
            state.rejectReason = "搜索请求失败"
            val failLog = "MATCH fail mode=${state.mode.name} queries=${state.queriesTried} " +
                "candidates=${state.candidateCount} nearest=- reject=搜索请求失败"
            failLog.log("BehaviorTrace")
            throw NoMatchingSourceException(reason, state.diagnostics(), state.lastRiskControl)
        }
        state.queriesTried += 1
        state.candidateCount += results.size

        val ranked = TitleMatcher.rankCandidates(
            // 门槛用原始目标标题：主干名查询（「某番 第二季」→「某番」）不能把第一季候选排进来
            target = state.title.ifBlank { query },
            candidates = results.map { it.title },
            aliases = state.aliases,
        )
        val picked = ranked.firstOrNull()
        // 注意：必须先把整行拼好再 .log()——`"a" + "b".log()` 只会记录最后一段
        val queryLog = "MATCH query=$query via=${state.viaOf(query)} page=1 results=${results.size} " +
            "picked=${picked?.title?.take(40) ?: "-"} score=${picked?.score ?: "-"}"
        queryLog.log("BehaviorTrace")

        if (picked == null) {
            state.noteGenericReason("搜索无匹配")
            // 「最接近」按归一化标题长度差取，避免把搜索结果第一条（可能完全无关）当诊断
            val nearest = results.minByOrNull { bean ->
                kotlin.math.abs(
                    TitleMatcher.normalize(bean.title).length - TitleMatcher.normalize(query).length,
                )
            }
            nearest?.let { state.noteReject(it.title, "候选不可信", trusted = false) }
            return null
        }
        return verifyCandidates(state, results, query, ranked)
    }

    /**
     * 按 [TitleMatcher.rankCandidates] 的分数顺序验证详情：详情标题必须再过一次门槛，
     * 集数参与复核打分。每源最多 [MAX_DETAIL_VERIFICATIONS] 次，第 2 次前要求剩余预算
     * ≥ [MIN_VERIFY_BUDGET_MS]；同一个详情地址不重复验证（同一个条目可能在多个关键词下都搜到）。
     */
    private suspend fun verifyCandidates(
        state: SourceProbeState,
        results: List<AnimeBean>,
        query: String,
        ranked: List<RankedCandidate>,
    ): ResolvedSource? {
        for ((index, candidate) in ranked.withIndex()) {
            if (state.verifications >= MAX_DETAIL_VERIFICATIONS) return null
            val rank = index + 1
            if (state.verifications > 0 && state.budgetLeft() < MIN_VERIFY_BUDGET_MS) return null

            // 门槛与打分都用「原始目标标题」，不用当前查询词：
            // 主干名查询（「某番 第二季」→「某番」）若用查询词做校验，会把第一季候选当成命中。
            val targetTitle = state.title.ifBlank { query }

            // 采集站库存杂（解说/预告/合集/剧场版…）：候选含排除词而目标不含 → 不验详情（tv.9 切片 2）
            if (TitleMatcher.isJunkCandidate(targetTitle, candidate.title)) {
                state.setReason("杂项条目")
                state.noteReject(candidate.title, "杂项条目", trusted = false)
                "MATCH reject junk=${candidate.title.take(40)}".log("BehaviorTrace")
                continue
            }

            val detailUrl = results[candidate.index].url
            if (!state.markVerified(detailUrl)) continue
            if (rank > 1) "MATCH verify fallback rank=$rank".log("BehaviorTrace")
            state.verifications += 1

            val bean = try {
                animeApi.getAnimeDetail(detailUrl, state.mode)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state.setReason(
                    e.message ?: e.javaClass.simpleName,
                    riskControl = SourceRiskSignal.isRiskControlError(e),
                )
                state.noteReject(candidate.title, "详情请求失败", trusted = true)
                "MATCH verify rank=$rank fail reason=详情请求失败".log("BehaviorTrace")
                continue
            }

            val detail = toResolvedDetail(bean)
            // 详情标题为空时退回搜索页标题，避免「标题空 → 归一化空 → 被判不可信」误杀
            val detailTitle = detail.title.ifBlank { candidate.title }
            // 采集源有站点总集数（vod_total）时优先用它打分；番剧站没有该字段，退回实际剧集数
            val episodeCount = if (bean.totalEpisodes > 0) bean.totalEpisodes else detail.episodes.size
            val detailScore = TitleMatcher.score(
                target = targetTitle,
                candidate = detailTitle,
                aliases = state.aliases,
                episodeCount = episodeCount,
                expectedEpisodes = state.expectedEpisodes,
                rank = candidate.index + 1,
            )
            if (detailScore == null) {
                state.setReason("详情标题不符")
                state.noteReject(candidate.title, "详情标题不符", trusted = true)
                "MATCH verify rank=$rank fail reason=详情标题不符".log("BehaviorTrace")
                continue
            }
            if (detail.episodes.isEmpty()) {
                state.setReason("详情无剧集")
                state.noteReject(candidate.title, "详情无剧集", trusted = true)
                "MATCH verify rank=$rank fail reason=详情无剧集".log("BehaviorTrace")
                continue
            }
            "MATCH verify rank=$rank ok title=$detailTitle score=$detailScore"
                .log("BehaviorTrace")
            return ResolvedSource(
                mode = state.mode,
                // 顺延成功后用本次实际成功的完整地址（含可用域名），而不是搜索时的旧域名
                detailUrl = bean.resolvedUrl.ifBlank { detailUrl },
                siteTitle = detailTitle,
                episodes = detail.episodes,
                detail = detail,
            )
        }
        return null
    }

    private suspend fun findEpisode(
        mode: SourceMode,
        queries: List<String>,
        target: String,
        aliases: List<String>,
        title: String = "",
    ): ResolvedEpisode {
        // 与 findSource 同一套口径：日文原名只发给 Agedm（2026-12-26 起已停用）
        val effectiveQueries = queriesFor(mode, queries)
        if (effectiveQueries.isEmpty()) {
            throw NoMatchingSourceException("日文原名不再发送（Agedm 已停用）")
        }
        var lastReason = "没有匹配条目"
        for (query in effectiveQueries) {
            // 门槛用原始目标标题（与详情选源一致），避免主干名查询把第一季当命中
            val targetTitle = title.ifBlank { query }
            val results = animeApi.getSearchData(query, 1, mode)
            val best = TitleMatcher.rankCandidates(targetTitle, results.map { it.title }, aliases)
                .firstOrNull()
            if (best == null) {
                lastReason = "搜索无匹配"
                continue
            }
            val match = results[best.index]
            if (TitleMatcher.isJunkCandidate(targetTitle, match.title)) {
                lastReason = "杂项条目"
                continue
            }
            val detail = animeApi.getAnimeDetail(match.url, mode)
            val detailTitle = detail.title.ifBlank { match.title }
            if (TitleMatcher.isJunkCandidate(targetTitle, detailTitle)) {
                lastReason = "杂项条目"
                continue
            }
            val episodes = primaryEpisodes(detail).map { it.toEpisode() }
            if (episodes.isEmpty()) {
                lastReason = "详情无剧集"
                continue
            }
            // 详情标题复核：搜索标题通过不代表详情是同一条目（与 verifyCandidates 同口径）
            if (TitleMatcher.score(
                    target = targetTitle,
                    candidate = detailTitle,
                    aliases = aliases,
                    episodeCount = if (detail.totalEpisodes > 0) detail.totalEpisodes else episodes.size,
                ) == null
            ) {
                lastReason = "详情标题不符"
                continue
            }
            val episodeIndex = episodes.indexOfFirst { episode ->
                EpisodeNumber.normalize(episode.name)
                    ?.let(EpisodeNumber::canonical) == target
            }
            if (episodeIndex < 0) {
                lastReason = "没有第${target}集"
                continue
            }
            val episode = episodes[episodeIndex]
            val video = animeApi.getVideoData(episode.url, mode)
            return ResolvedEpisode(
                mode = mode,
                detailUrl = detail.resolvedUrl.ifBlank { match.url },
                siteTitle = detail.title,
                episodes = episodes,
                episodeIndex = episodeIndex,
                episodeUrl = episode.url,
                episodeName = episode.name,
                videoUrl = video.videoUrl,
                headers = video.headers,
            )
        }
        throw NoMatchingSourceException(lastReason)
    }

    private suspend fun loadCached(
        match: SourceMatch,
        title: String,
        aliases: List<String>,
    ): ResolvedSource? {
        val bean = animeApi.getAnimeDetail(match.detailUrl, match.mode)
        val detail = toResolvedDetail(bean)
        if (detail.episodes.isEmpty()) return null
        // 2.1.1 / 09（QA must-fix 4）：缓存快速路径也是「按 ids 取详情」。vod_id 是域名私有的，
        // 返回的标题必须过 TitleMatcher 门槛（同一部番/同一季）——否则当缓存失效 → 回到按标题重新选源。
        if (title.isNotBlank() &&
            TitleMatcher.score(target = title, candidate = detail.title, aliases = aliases) == null
        ) {
            "CACHE title mismatch mode=${match.mode} want=$title got=${detail.title}".log("BehaviorTrace")
            return null
        }
        return ResolvedSource(
            mode = match.mode,
            detailUrl = bean.resolvedUrl.ifBlank { match.detailUrl },
            siteTitle = detail.title.ifBlank { match.siteTitle },
            episodes = detail.episodes,
            detail = detail,
        )
    }

    /** 多线路源的默认线路：`episodes` 非空时用它，否则取第 0 条线路，再退到第一条非空线路 */
    private fun primaryEpisodes(detail: AnimeDetailBean) =
        detail.episodes.ifEmpty {
            detail.channels[0].orEmpty().ifEmpty {
                detail.channels.values.firstOrNull { it.isNotEmpty() }.orEmpty()
            }
        }

    /**
     * 转成详情模型；若 channel 0 为空但其他线路有剧集，用第一条非空线路兜底，
     * 并把 channelIndex 指到该线路，避免「显示的是第 2 条线路、标题却写线路 1」。
     */
    private fun toResolvedDetail(bean: AnimeDetailBean): AnimeDetail {
        val detail = bean.toAnimeDetail()
        if (detail.episodes.isNotEmpty()) return detail
        val fallbackKey = bean.channels.keys.sorted()
            .firstOrNull { bean.channels[it].orEmpty().isNotEmpty() }
            ?: return detail
        return detail.copy(
            episodes = bean.channels[fallbackKey].orEmpty().map { it.toEpisode() },
            channelIndex = fallbackKey,
        )
    }

    /** 内置别名表 + 元数据别名，去重去空；内置表保证「航海王/海贼王」这类立刻可用 */
    private fun mergeAliases(title: String, aliases: List<String>): List<String> =
        (TitleAliases.forTitle(title) + aliases)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

    /**
     * 搜索关键词：交给 [SearchQueries] 按语言分流排序（中文标题 → 中文别名 → 拉丁别名 → 日文原名 → 其余），
     * 上限 [MAX_QUERIES] 条，避免一个源被大量别名搜索拖垮。
     * 别名同时会传给 [TitleMatcher.rankCandidates] 做候选校验，所以多数情况第一条就能命中。
     */
    private fun searchTitles(
        title: String,
        originalTitle: String,
        aliases: List<String>,
    ): List<String> =
        SearchQueries.build(title, originalTitle, aliases, max = MAX_QUERIES)

    /**
     * 按源区分查询词（2026-10-22 tv.9 切片 2）：采集源不吃日文原名（实验 0 命中），
     * 含假名的查询只发给 Agedm；其余源跳过并记日志，省请求。
     * 2026-12-26 起 Agedm 已 selectable=false：当前在用源都会跳过日文原名，分支保留供恢复。
     */
    private fun queriesFor(mode: SourceMode, queries: List<String>): List<String> {
        if (mode == SourceMode.Agedm) return queries
        return queries.filterNot { query ->
            val japanese = isJapaneseText(query)
            if (japanese) {
                "MATCH query skip jp mode=$mode query=$query".log("BehaviorTrace")
            }
            japanese
        }
    }

    /** 源内探测的累计状态：诊断计数、验证次数、剩余预算；只在单源协程内使用 */
    private class SourceProbeState(
        val mode: SourceMode,
        val aliases: List<String>,
        val expectedEpisodes: Int,
        private val deadlineAt: Long,
        val title: String = "",
        val stem: String? = null,
    ) {
        var queriesTried = 0
        var candidateCount = 0
        var verifications = 0
        var lastReason: String? = null
        /** 最近一次失败是否是风控（结构化标志或文本判定）；决定源级冷却 2 h 还是 10 min */
        var lastRiskControl: Boolean = false
        var nearestCandidate: String? = null
        var rejectReason: String? = null

        /** 这个查询词属于哪一路：全名 / 主干名 / 别名 / 日文原名 / 其他（只用于日志） */
        fun viaOf(query: String): String = when {
            query == title -> "full"
            query == stem -> "main"
            query in aliases -> "alias"
            isJapaneseText(query) -> "jp"
            else -> "other"
        }

        private val verifiedUrls = mutableSetOf<String>()
        private var nearestIsTrusted = false

        fun budgetLeft(): Long = deadlineAt - System.currentTimeMillis()

        /**
         * 还能不能继续搜下一个关键词。三种情况再搜都是白花请求：
         * 预算见底、详情验证次数已用完、第 2 次验证前的预算不够。
         */
        fun canProbeMore(): Boolean = when {
            budgetLeft() <= 0 -> false
            verifications >= MAX_DETAIL_VERIFICATIONS -> false
            verifications > 0 && budgetLeft() < MIN_VERIFY_BUDGET_MS -> false
            else -> true
        }

        /** 同一个详情地址只验证一次；返回 false 表示这次跳过 */
        fun markVerified(url: String): Boolean = verifiedUrls.add(url)

        /** 更具体的原因覆盖旧值（详情无剧集 / 详情标题不符 / 异常）；带风控标志时累计 */
        fun setReason(reason: String, riskControl: Boolean = false) {
            lastReason = reason
            if (riskControl) lastRiskControl = true
        }

        /** 泛化原因只在还没有更具体的原因时记录 */
        fun noteGenericReason(reason: String) {
            if (lastReason == null) lastReason = reason
        }

        /** 记「最接近的候选」：可信但详情不合格的优先于完全不可信的 */
        fun noteReject(title: String, reason: String, trusted: Boolean) {
            if (nearestCandidate == null || (trusted && !nearestIsTrusted)) {
                nearestCandidate = title
                rejectReason = reason
                nearestIsTrusted = trusted
            }
        }

        fun diagnostics(): MatchDiagnostics = MatchDiagnostics(
            queriesTried = queriesTried,
            candidateCount = candidateCount,
            nearestCandidate = nearestCandidate,
            rejectReason = rejectReason,
        )
    }

    private class NoMatchingSourceException(
        message: String,
        val diagnostics: MatchDiagnostics? = null,
        val riskControl: Boolean = false,
    ) : Exception(message)
}
