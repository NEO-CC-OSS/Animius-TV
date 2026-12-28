package com.lanlinju.animius.data.remote.parse

import java.net.URI

/**
 * 采集源域名策略（纯函数，便于 JVM 单测）。
 *
 * 首轮候选（[firstRoundCandidates]）：当前域名（用户自定义或上次成功的）→ 内置 `CANDIDATE_DOMAINS`。
 * **远程清单缓存不进首轮**：它只在首轮全挂后的「二次机会」里出现（见 [shouldPullRemote]），
 * 否则缓存域名会吃光首轮预算、内置兜底永远试不到（2026-10-23 独立审查 must-fix）。
 *
 * 顺延对任何失败都生效：连接超时 / 连接重置 / DNS 失败 / 非 200 / 非 JSON 挑战页 /
 * 读超时都换下一个候选（2026-12-13 起）。连接阶段超时由 CmsSource 单独收紧到 2.5 s，
 * 整段仍受 10 s 预算约束，不会因为挨个试域名把搜索拖长。
 */
internal object CmsDomainPolicy {

    /** 一次请求最多顺延几个候选（首个域名之外） */
    const val MAX_FALLBACK_CANDIDATES = 2

    /** 旧版首轮尝试上限（仅用于 [shouldPullRemote] 的预算判断；2.1.1 起 failover 不再按它截断候选） */
    const val FIRST_ROUND_BUDGET = 1 + MAX_FALLBACK_CANDIDATES

    private const val SCHEME = "https://"
    private const val MIN_URL_LENGTH = 10
    private const val MAX_URL_LENGTH = 200
    private const val MAX_HOST_LENGTH = 253
    private val IPV4 = Regex("""^\d{1,3}\.\d{1,3}\.\d{1,3}\.\d{1,3}$""")
    private val LABEL = Regex("[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?")
    private val TLD = Regex("[A-Za-z]{2,}")

    /**
     * 首轮候选：当前域名 → 用户自定义 → 内置；去重、统一无尾斜杠形式。
     *
     * 用户手填的域名只做空白/尾斜杠归一、**不校验**：校验只针对远程清单条目，
     * 免得一个「不合规但能用」的自定义域名被静默丢弃。
     */
    fun firstRoundCandidates(
        current: String,
        userDomain: String?,
        builtIn: List<String>,
    ): List<String> {
        val ordered = orderedDomains(userDomain, emptyList(), builtIn)
        val head = canonical(current)
        return if (head.isEmpty()) ordered else listOf(head) + ordered.filterNot { it == head }
    }

    /**
     * 通用候选排序（用户自定义 → 缓存 → 内置）。
     * 采集源的**首轮**不用缓存（见 [firstRoundCandidates]），缓存只经 [shouldPullRemote] 的二次机会进入。
     */
    fun orderedDomains(
        userDomain: String?,
        cached: List<String>,
        builtIn: List<String>,
    ): List<String> {
        val result = LinkedHashSet<String>()
        fun add(value: String?) {
            val normalized = canonical(value.orEmpty())
            if (normalized.isNotEmpty()) result.add(normalized)
        }
        add(userDomain)
        cached.forEach { add(it) }
        builtIn.forEach { add(it) }
        return result.toList()
    }

    /**
     * 首轮失败后是否去拉远程清单（并进入二次机会）。
     *
     * 两个条件任一成立就拉：
     * - 内置候选**全部**试过（正常的「内置兜底已用尽」）；
     * - 首轮预算已耗尽（用户自定义域名 + 当前域名把 3 次机会吃光，内置根本没轮到）。
     *
     * 后者是 2026-10-23 审查 must-fix：只判「内置试完」会让这类源既不拉清单、
     * 也不刷新缓存，永久卡死。
     */
    fun shouldPullRemote(tried: Set<String>, builtIn: List<String>): Boolean {
        val builtInCanonical = builtIn.map { canonical(it) }
        val builtInExhausted = tried.containsAll(builtInCanonical)
        val budgetExhausted = tried.size >= FIRST_ROUND_BUDGET
        return builtInExhausted || budgetExhausted
    }

    /** 只做空白/尾斜杠归一，不校验 */
    fun canonical(domain: String): String = domain.trim().trimEnd('/')

    /**
     * 2.1.1 / 11：某个缓存域名的 origin 是否仍在「当前允许候选集合」里
     * （内置 + 用户自定义 + 远程 sources + 当前白名单）。比较忽略大小写与尾斜杠。
     */
    fun isOriginAllowed(origin: String, allowedDomains: Collection<String>): Boolean {
        val normalizedOrigin = canonical(origin).lowercase()
        if (normalizedOrigin.isEmpty()) return false
        return allowedDomains.any { canonical(it).lowercase() == normalizedOrigin }
    }

    /**
     * 2.1.1 / 11：首轮候选的启动延迟（07 错峰）：首个候选立即发，其余候选至少等
     * [CmsDomainFailover.SECONDARY_STAGGER_MS]（500 ms），冷却地址再按地址级冷却延迟推后。
     * 白名单候选排在内置之后，所以内置 500 ms 内未成功时白名单会与内置并发请求；
     * 内置成功会取消尚未发出的白名单请求。
     */
    fun staggerDelayMs(index: Int, domainDelayMs: Long): Long =
        if (index == 0) 0L else maxOf(CmsDomainFailover.SECONDARY_STAGGER_MS, domainDelayMs)

    /**
     * 校验远程清单里的域名条目（用户自定义域名不走这里）：
     * 必须 `https://`、host 为合法域名或 IPv4、长度合理、不带路径/端口/用户信息。
     * 返回归一化后的地址（无尾斜杠）；不合法返回 null（调用方丢弃该条目）。
     */
    fun normalizeDomain(raw: String?): String? {
        val value = raw?.trim().orEmpty()
        if (value.length < MIN_URL_LENGTH || value.length > MAX_URL_LENGTH) return null
        if (!value.startsWith(SCHEME, ignoreCase = true)) return null
        val host = value.substring(SCHEME.length).trimEnd('/')
        if (host.isEmpty() || host.length > MAX_HOST_LENGTH) return null
        if (host.any { it.isWhitespace() }) return null
        if (host.any { it == '/' || it == '?' || it == '#' || it == '@' || it == ':' }) return null
        if (IPV4.matches(host)) {
            val parts = host.split('.').map { it.toIntOrNull() ?: -1 }
            if (parts.size != 4 || parts.any { it !in 0..255 }) return null
            return SCHEME + host
        }
        val labels = host.split('.')
        if (labels.size < 2) return null
        if (labels.any { it.length > 63 || !LABEL.matches(it) }) return null
        if (!TLD.matches(labels.last())) return null
        return SCHEME + host.lowercase()
    }

    /** 苹果CMS 接口的正常响应一定是 JSON 对象；挑战页/404 页面不是（先去掉 BOM） */
    fun looksLikeJsonObject(body: String): Boolean =
        body.trimStart('\uFEFF', ' ', '\n', '\r', '\t').startsWith("{")

    /**
     * 从绝对地址里取出「路径 + 查询」（如 `/api.php/provide/vod/?ac=detail&ids=1`），
     * 供换域名时复用同一请求；取不出来（非常规地址）返回 null，调用方按原样请求。
     */
    fun requestTarget(url: String): String? = try {
        val uri = URI(url.trim())
        val path = uri.rawPath.orEmpty()
        val query = uri.rawQuery.orEmpty()
        when {
            path.isEmpty() -> null
            query.isEmpty() -> path
            else -> "$path?$query"
        }
    } catch (e: Exception) {
        null
    }

    /**
     * 绝对地址的「协议 + 主机（+ 非默认端口）」，如 `https://hhzyapi.com`。
     * 相对地址/没有主机/非 http(s) 返回 null（2.1.1 / 09：带 ids 的详情请求只能发回它自己的域名）。
     */
    fun originOf(url: String): String? {
        return try {
            val uri = URI(url.trim())
            val scheme = uri.scheme?.lowercase() ?: return null
            if (scheme != "http" && scheme != "https") return null
            val host = uri.host?.lowercase() ?: return null
            if (host.isEmpty()) return null
            val port = uri.port
            if (port > 0) "$scheme://$host:$port" else "$scheme://$host"
        } catch (e: Exception) {
            null
        }
    }

    /**
     * 从地址的查询参数里取 `ids`（苹果CMS 的 vod_id）；非数字/缺失返回 null。
     * 2.1.1 / 09：详情编号只在它自己的域名有效——取出来是为了「只发回原域名」+ 核对返回的 vod_id。
     */
    fun idsOf(url: String): String? {
        val noFragment = url.trim().substringBefore('#')
        val q = noFragment.indexOf('?')
        if (q < 0 || q == noFragment.length - 1) return null
        for (part in noFragment.substring(q + 1).split('&')) {
            val idx = part.indexOf('=')
            if (idx <= 0) continue
            if (part.substring(0, idx).trim() != "ids") continue
            val value = part.substring(idx + 1).trim()
            if (value.isNotEmpty() && value.all(Char::isDigit)) return value
        }
        return null
    }
}
