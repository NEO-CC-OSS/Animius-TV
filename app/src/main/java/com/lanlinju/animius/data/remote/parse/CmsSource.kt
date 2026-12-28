package com.lanlinju.animius.data.remote.parse

import com.lanlinju.animius.application.AnimeApplication
import com.lanlinju.animius.data.remote.dto.AnimeBean
import com.lanlinju.animius.data.remote.dto.AnimeDetailBean
import com.lanlinju.animius.data.remote.dto.EpisodeBean
import com.lanlinju.animius.data.remote.dto.HomeBean
import com.lanlinju.animius.data.remote.dto.VideoBean
import com.lanlinju.animius.util.DownloadManager
import com.lanlinju.animius.util.log
import com.lanlinju.animius.util.preferences
import java.io.File
import java.net.URLEncoder
import java.util.Collections
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Jsoup

/**
 * 采集源（苹果CMS v10 JSON API）的最小源契约。
 *
 * 与番剧站解析器（Jsoup 选择器）不同，采集源只暴露一个 JSON 接口：
 * - 搜索：`{base}/api.php/provide/vod/?ac=detail&wd={关键词}&pg={页}`
 * - 详情：`{base}/api.php/provide/vod/?ac=detail&ids={vod_id}`
 * - 取址：`vod_play_url` 里就是明文 `.m3u8/.mp4` 直链，**不再额外请求**（卡 §3.3）。
 *
 * 设计约束（2026-10-22 tv.9 切片 1）：
 * - 只用明文 m3u8/mp4；分享页（`/share/<id>`）与非媒体地址一律丢弃，判「无剧集」走既有失败路径；
 * - 不提供首页/周表（元数据已接管展示，手机/平板也走同一套元数据，见设备统一）；
 * - UA 用简洁 `Mozilla/5.0`（实测完整 Chrome UA 反而触发挑战页），单请求 10 s。
 *
 * 域名漂移（2026-10-23 任务 B / C②）：
 * - 首轮候选：当前 `baseUrl`（用户自定义或上次成功的域名）→ `CANDIDATE_DOMAINS`；
 *   **远程清单缓存不进首轮**，只在首轮全挂后的二次机会里出现（否则缓存域名吃光首轮预算、
 *   内置兜底永远试不到——2026-10-23 独立审查 must-fix）；
 * - **只在快速失败时顺延**（连接重置 / DNS 失败 / 非 200 / 非 JSON 挑战页），最多 2 个候选；
 *   超时类失败不顺延（换域名只会把总耗时翻倍）；
 * - 内置候选试完、或首轮预算耗尽，才按需拉 metadata 分支的 `sources.json`
 *   （常态零请求，24 h 内不重复拉，清单未上线时 404 也记 24 h）。
 *
 * 2.1.1 / 06 改造（同源多域名轮取）：
 * - 不再用共享可变 [baseUrl] 作为当前域名的唯一真相：每次请求开始时取一份候选快照
 *   （短期记忆的上次成功域名 → 用户自定义 → 内置全部候选），请求过程只认这份快照；
 *   并发请求互不覆盖，结果地址按各自实际成功的域名拼出；
 * - 候选全部有机会（不再因 3 次上限漏掉内置域名）；首选先发，其余候选稍后并发接上，
 *   整段仍受 10 s 预算约束；
 * - 上次成功域名只做 5 分钟短期提示，失败立即降级/清除，过期重新轮；
 * - 成功判定校验 JSON 结构（搜索接受合法空 list；详情要求 list 非空对象），
 *   结构不符视为该域名失败并继续试下一个。
 */
abstract class CmsSource : AnimeSource {

    /** 候选域名（主域名在前）：内置兜底，用户自定义域名与远程清单优先于它 */
    abstract val CANDIDATE_DOMAINS: List<String>

    override val DEFAULT_DOMAIN: String
        get() = CANDIDATE_DOMAINS.first()

    /** 每个源的日志/诊断前缀，如 `Lz` */
    protected abstract val modeTag: String

    /** 域名顺延（任何失败都换下一个；总耗时由 10 s 预算封顶） */
    private val failover: CmsDomainFailover by lazy { CmsDomainFailover(modeTag) }

    /** 上次成功域名的短期提示（TTL 5 分钟），只影响候选排序，不是请求真相 */
    private val domainMemory: CmsDomainMemory by lazy { CmsDomainMemory() }

    override suspend fun getHomeData(): List<HomeBean> = emptyList()

    override suspend fun getWeekData(): Map<Int, List<AnimeBean>> = emptyMap()

    override suspend fun getSearchData(query: String, page: Int): List<AnimeBean> {
        if (query.isBlank()) return emptyList()
        val startedAt = System.currentTimeMillis()
        val outcome = fetchCmsJson(
            target = "/api.php/provide/vod/?ac=detail&wd=${encode(query)}&pg=$page",
            accept = CmsResponseValidator::isSearchResponse,
        )
        val items = parseCmsSearchItems(outcome.body, outcome.domain, modeTag)
        val elapsed = System.currentTimeMillis() - startedAt
        "CMS search mode=$modeTag kw=$query page=$page total=${items.size} ms=$elapsed"
            .log("BehaviorTrace")
        return items
    }

    override suspend fun getAnimeDetail(detailUrl: String): AnimeDetailBean {
        val url = detailUrl.trim()
        val target = CmsDomainPolicy.requestTarget(url)
        val ids = CmsDomainPolicy.idsOf(url)
        // 2.1.1 / 09（QA must-fix 4，P1）：vod_id 是「域名私有」的——实测同一部番在
        // hhzyapi 180183 / guangsuapi 220269 / apibdzy 51454 是不同编号。所以**带 ids 的详情请求
        // 只发到该地址自己的域名，不跨候选域名顺延**：把旧 ids 发到别的域名会查到另一部番
        // （正是「前端信息与后端资源不匹配」）。该域名不可用就抛错，让上层按标题重新选源。
        // 失败仍按 07 的地址级冷却记该域名（风控 10 分钟 / 普通 2 分钟），保持冷却语义不丢。
        val origin = CmsDomainPolicy.originOf(url)
        if (origin != null && target != null) {
            val body = try {
                fetchText(origin + target)
            } catch (e: CancellationException) {
                throw e
            } catch (e: CmsHttpStatusException) {
                domainMemory.markFailure(origin, e.riskControl)
                throw e
            } catch (e: Exception) {
                domainMemory.markFailure(origin, risk = false)
                throw CmsDomainException(
                    "${CmsDomainFailover.USER_MESSAGE}（详情地址所属域名 " +
                        "${origin.substringAfter("://")} 不可用：${e.message ?: e.javaClass.simpleName}）"
                )
            }
            if (!CmsResponseValidator.isDetailResponse(body)) {
                domainMemory.markFailure(origin, risk = false)
                throw IllegalStateException("$modeTag：详情响应结构不符（疑似站点改版）")
            }
            val detail = try {
                parseCmsDetail(body, modeTag, expectedIds = ids)
            } catch (e: Exception) {
                domainMemory.markFailure(origin, risk = false)
                throw e
            }
            domainMemory.remember(origin)
            return detail.copy(resolvedUrl = origin + target)
        }
        // 取不出路径（非常规地址）：按原样请求，同样核对返回的 vod_id
        if (target == null) {
            return parseCmsDetail(fetchText(url), modeTag, expectedIds = ids).copy(resolvedUrl = url)
        }
        // 相对地址（没有域名信息：旧数据/单测）：仍走候选域名，但同样核对返回的 vod_id
        val outcome = fetchCmsJson(target, CmsResponseValidator::isDetailResponse)
        return parseCmsDetail(outcome.body, modeTag, expectedIds = ids)
            .copy(resolvedUrl = outcome.domain + target)
    }

    override suspend fun getVideoData(episodeUrl: String): VideoBean {
        if (!isPlayableMediaUrl(episodeUrl)) {
            // 非媒体地址（分享页/脚本）直接判失败，让上层按集号换源，不把垃圾送进播放器
            throw IllegalStateException("$modeTag：取到的地址不是视频（$episodeUrl）")
        }
        "CMS play mode=$modeTag url=$episodeUrl".log("BehaviorTrace")
        return VideoBean(episodeUrl)
    }

    /**
     * 按本次候选快照请求 `{domain}{target}`：首选先发，其余候选稍后并发接上，先成功先用。
     *
     * 整段顺延（含二次机会拉远程清单）有 [DOMAIN_FAILOVER_BUDGET_MS] 外层预算，**严格小于**上层
     * `SourceResolver.PER_SOURCE_TIMEOUT_MS`（12 s）：外层超时是后启动、截止更晚，预算相等时永远是
     * 外层先触发并吞掉「已尝试哪些域名」的文案，所以这里留 2 s 余量让本层先抛出带原因的失败。
     * 预算耗尽按「全部候选失败」抛，让上层照常换源并展示原因。
     *
     * 并发请求各自持有候选快照；成功只更新短期提示 [domainMemory]，不写共享 [baseUrl]，
     * 返回体与结果地址由调用方按 [CmsDomainFailover.Outcome.domain] 拼出。
     */
    private suspend fun fetchCmsJson(
        target: String,
        accept: (String) -> Boolean,
    ): CmsDomainFailover.Outcome {
        // 超时时 failover 内部的 tried 列表拿不到，这里自己记一份，保证文案能带「已尝试哪些域名」
        val tried = Collections.synchronizedList(mutableListOf<String>())
        val preferredAtStart = domainMemory.preferred()
        // 2.1.1 / 11：白名单域名（TVBox type=1 源池体检后的同内容镜像）追加在内置候选之后进首轮候选；
        // 只读本地缓存（缓存过期会在后台刷新，不阻塞本次请求）；白名单为空/拉不到 → 就是内置候选。
        // 顺序：上次成功 → 用户自定义 → 内置（原顺序）→ 白名单；之后照旧过 orderCandidates 与 07 错峰/冷却。
        val whitelist = sharedSourcesLoader.cachedWhitelistDomains(modeTag)
        val candidates = CmsDomainPolicy.firstRoundCandidates(
            current = preferredAtStart.orEmpty(),
            userDomain = userDomainOrNull(),
            builtIn = CANDIDATE_DOMAINS + whitelist,
        )
        // 2.1.1 / 07 地址级冷却：健康地址在前（保持原顺序）→ 普通冷却 → 风控；不剔除任何地址
        val ordered = domainMemory.orderCandidates(candidates)
        val outcome = try {
            withTimeoutOrNull(DOMAIN_FAILOVER_BUDGET_MS) {
                failover.fetch(
                    domains = ordered,
                    fetch = { domain -> fetchText(domain + target) },
                    accept = accept,
                    onExhausted = { triedDomains -> remoteDomains(triedDomains) },
                    onTry = { domain -> tried += domain },
                    delayFor = { index, domain ->
                        // 首个候选（最健康的一个）立即发；其余：普通候选 500 ms、普通冷却 1.5 s、风控 3 s
                        CmsDomainPolicy.staggerDelayMs(index, domainMemory.delayMs(domain))
                    },
                    onDomainFailure = { domain, _, risk ->
                        // 地址级冷却只记这个地址；不把整个源记成风控（源级由上层按本次整体结果记）。
                        // onAddressFailure = 记该地址冷却 + 只清「上次成功」提示（不清冷却）。
                        domainMemory.onAddressFailure(domain, risk)
                    },
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 全部候选失败：只清「上次成功」提示（不长期固定死域名）；地址级冷却已在 onDomainFailure 记好，不受影响
            if (preferredAtStart != null) domainMemory.invalidateIf(preferredAtStart)
            throw e
        }
        if (outcome == null) {
            // 超时：同样只清「上次成功」提示，不动地址级冷却
            if (preferredAtStart != null) domainMemory.invalidateIf(preferredAtStart)
            val hosts = synchronized(tried) { tried.toList() }
                .joinToString("、") { it.substringAfter("://").trimEnd('/') }
                .ifEmpty { "-" }
            throw CmsDomainException("${CmsDomainFailover.USER_MESSAGE}（已尝试 $hosts；超时）")
        }
        domainMemory.remember(outcome.domain)
        "CMS domain pick mode=$modeTag base=${outcome.domain} tried=${outcome.tried.size}"
            .log("BehaviorTrace")
        return outcome
    }

    /**
     * 首轮全挂后的「二次机会」：内置候选试完**或**首轮预算耗尽，才去拉远程清单（常态零请求）。
     * 清单缓存里的域名也从这里进入；拉到的域名最多再用 [CmsDomainPolicy.MAX_FALLBACK_CANDIDATES] 个。
     */
    private suspend fun remoteDomains(tried: Set<String>): List<String> {
        if (!CmsDomainPolicy.shouldPullRemote(tried, CANDIDATE_DOMAINS)) return emptyList()
        "CMS domain fallback mode=$modeTag try=${tried.size} pull=${CmsSourcesManifest.FILE_NAME}"
            .log("BehaviorTrace")
        val domains = sharedSourcesLoader.load(modeTag)
        // 2.1.1 / 11（QA must-fix）：额外批次也要过地址级健康排序；延迟由 failover 对额外批次
        // 不再给 index=0 无条件 0 延迟（见 CmsDomainFailover 的 indexOffset）。
        val extra = domainMemory.orderCandidates(domains.filterNot { it in tried })
        if (extra.isNotEmpty()) {
            "CMS domain fallback mode=$modeTag try=${tried.size} extra=${extra.size}"
                .log("BehaviorTrace")
        }
        return extra
    }

    /** 用户自定义域名（设置页填写）；没填或读不到返回 null */
    private fun userDomainOrNull(): String? = try {
        AnimeApplication.getInstance().preferences.getString(KEY_SOURCE_DOMAIN, null)
    } catch (e: Exception) {
        null
    }

    private suspend fun fetchText(url: String): String {
        val result = DownloadManager.getHtmlWithStatus(
            url = url,
            headers = mapOf("User-Agent" to SIMPLE_UA),
            connectTimeoutMs = CONNECT_TIMEOUT_MS,
            requestTimeoutMs = REQUEST_TIMEOUT_MS,
        )
        // 源侧错误分类（S-3）：403/429 是站点主动拒绝，带结构化风控标志抛出，别让上层误判成「搜索无匹配」
        if (result.status == 403 || result.status == 429) {
            throw CmsHttpStatusException(result.status, "$modeTag：HTTP ${result.status}（疑似人机验证/限流）")
        }
        if (result.status !in 200..299) {
            throw CmsHttpStatusException(result.status, "$modeTag：HTTP ${result.status}")
        }
        return result.body
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, "UTF-8")

    companion object {
        /** 实测：完整 Chrome UA 更容易触发挑战页，简洁 UA 反而稳定 */
        internal const val SIMPLE_UA = "Mozilla/5.0"

        /**
         * 连接阶段单独收紧到 2.5 s：DNS 污染/死域名会卡在 TCP 连接，
         * 只有把连接超时压短，域名顺延才有预算在 10 s 总预算内试完 3 个候选
         * （3×2.5s 后仍留 2.5s 给最后一个候选响应）。读超时仍按 [REQUEST_TIMEOUT_MS] 走。
         */
        internal const val CONNECT_TIMEOUT_MS = 2_500L
        internal const val REQUEST_TIMEOUT_MS = 10_000L

        /**
         * 域名顺延（含拉远程清单）的整段预算：**严格小于**上层 `SourceResolver.PER_SOURCE_TIMEOUT_MS`
         * （12 s）。外层超时是后启动、截止更晚，预算相等时永远是外层先触发，本层拼出的
         * 「已尝试哪些域名」文案会被吞掉（2026-10-23 独立审查指出）；留 2 s 余量。
         */
        private const val DOMAIN_FAILOVER_BUDGET_MS = 10_000L

        /** 远程域名清单的缓存目录（filesDir 下，小文件，不进 SharedPreferences） */
        private const val SOURCES_CACHE_DIR = "cms_sources"

        /**
         * 远程域名清单加载器：所有采集源共用一份（同一个缓存文件、同一条失败退避）。
         * 惰性初始化：只有真的走到「内置候选全挂」才会创建。
         */
        internal val sharedSourcesLoader: CmsSourcesLoader by lazy {
            CmsSourcesLoader(
                cache = FileCmsSourcesCache(
                    File(AnimeApplication.getInstance().filesDir, SOURCES_CACHE_DIR),
                ),
                fetch = { url ->
                    DownloadManager.getHtml(
                        url = url,
                        headers = mapOf("User-Agent" to SIMPLE_UA),
                        connectTimeoutMs = CmsSourcesLoader.REQUEST_TIMEOUT_MS,
                        requestTimeoutMs = CmsSourcesLoader.REQUEST_TIMEOUT_MS,
                    )
                },
            )
        }

        private val JSON = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        /**
         * 苹果CMS `vod_play_url` 解析：
         * - 线路之间用 `$$$` 分隔，线路内剧集用 `#` 分隔，每集 `名称$地址`；
         * - 只收明文 `.m3u8/.mp4`，分享页/脚本地址直接丢弃（全丢 = 无剧集）；
         * - 键保持线路原始序号（详情页按 `keys.sorted()` 遍历，不按下标）。
         */
        internal fun parsePlayUrls(raw: String): Map<Int, List<EpisodeBean>> {
            if (raw.isBlank()) return emptyMap()
            val result = LinkedHashMap<Int, List<EpisodeBean>>()
            raw.split("$$$").forEachIndexed { index, group ->
                val episodes = group.split("#").mapNotNull { entry ->
                    val separator = entry.indexOf('$')
                    if (separator <= 0) return@mapNotNull null
                    val name = entry.substring(0, separator).trim()
                    val url = entry.substring(separator + 1).trim()
                    if (name.isEmpty() || !isPlayableMediaUrl(url)) return@mapNotNull null
                    EpisodeBean(name = name, url = url)
                }
                if (episodes.isNotEmpty()) result[index] = episodes
            }
            return result
        }

        /** 搜索响应 → 条目列表；`list` 缺失/为空/非 JSON 时返回空列表（不抛异常） */
        internal fun parseCmsSearchItems(
            text: String,
            baseUrl: String,
            modeTag: String,
        ): List<AnimeBean> {
            val items = parseListObjects(text, modeTag)
            return items.mapNotNull { item ->
                val title = item.str("vod_name")
                val vodId = item.long("vod_id")
                if (title.isBlank() || vodId <= 0) return@mapNotNull null
                AnimeBean(
                    title = title,
                    img = item.str("vod_pic"),
                    url = "${baseUrl.trim().trimEnd('/')}/api.php/provide/vod/?ac=detail&ids=$vodId",
                    episodeName = item.str("vod_remarks"),
                )
            }
        }

        /** 详情响应 → 详情模型；多线路解析成 `channels`，`episodes` 置空 */
        internal fun parseCmsDetail(
            text: String,
            modeTag: String,
            expectedIds: String? = null,
        ): AnimeDetailBean {
            val item = parseListObjects(text, modeTag).firstOrNull()
                ?: throw IllegalStateException("$modeTag：详情为空")
            val title = item.str("vod_name")
            if (title.isBlank()) throw IllegalStateException("$modeTag：详情标题为空")
            // 2.1.1 / 09：返回的 vod_id 必须就是请求的那个（编号是域名私有的，撞号=另一部番）；
            // 11 QA 复审：expectedIds 非空时缺失/非数字/为 0 也算不符（不能因为「没返回」就放行）
            val vodId = item.long("vod_id")
            if (!expectedIds.isNullOrEmpty()) {
                if (vodId <= 0 || vodId.toString() != expectedIds) {
                    val raw = item.str("vod_id").ifEmpty { "缺失" }
                    throw IllegalStateException(
                        "$modeTag：详情编号不符（请求 ids=$expectedIds，返回 vod_id=$raw）"
                    )
                }
            }
            val channels = parsePlayUrls(item.str("vod_play_url"))
            val desc = item.str("vod_blurb").ifBlank { item.str("vod_content") }
                .let { stripHtml(it) }
            val tags = listOf(item.str("type_name"), item.str("vod_year"))
                .filter { it.isNotBlank() }
            "CMS detail mode=$modeTag id=${item.long("vod_id")} " +
                "eps=${channels.values.sumOf { it.size }} lines=${channels.size}"
                .log("BehaviorTrace")
            return AnimeDetailBean(
                title = title,
                imgUrl = item.str("vod_pic"),
                desc = desc,
                tags = tags,
                relatedAnimes = emptyList(),
                episodes = emptyList(),
                channels = channels,
                totalEpisodes = item.int("vod_total"),
            )
        }

        private fun parseListObjects(text: String, modeTag: String): List<JsonObject> {
            // 去 BOM/空白：带 BOM 的 JSON 不能被误判成挑战页
            val trimmed = text.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
            if (!CmsDomainPolicy.looksLikeJsonObject(trimmed)) {
                // 2.1.1 / 07：文案不再带「403/验证码」字样（结构不符不是风控，不能误记风控冷却）
                throw IllegalStateException("$modeTag：返回非 JSON（疑似站点改版）")
            }
            val root = try {
                JSON.parseToJsonElement(trimmed) as? JsonObject
            } catch (e: Exception) {
                throw IllegalStateException("$modeTag：JSON 解析失败（${e.message}）", e)
            } ?: throw IllegalStateException("$modeTag：JSON 根节点不是对象")
            val array: JsonArray = root["list"] as? JsonArray ?: return emptyList()
            return array.mapNotNull { it as? JsonObject }
        }

        // 字段可能是 JsonNull/JsonObject/JsonArray：强转 jsonPrimitive 会抛异常，必须先判类型
        private fun JsonObject.str(key: String): String =
            (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()

        private fun JsonObject.long(key: String): Long =
            (this[key] as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: 0L

        private fun JsonObject.int(key: String): Int =
            (this[key] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: 0

        private fun stripHtml(html: String): String =
            if (html.isBlank()) "" else Jsoup.parse(html).text()
    }
}
