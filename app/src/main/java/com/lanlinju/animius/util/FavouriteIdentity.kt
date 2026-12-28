package com.lanlinju.animius.util

import com.lanlinju.animius.domain.matching.TitleMatcher

/**
 * 收藏的规范身份（2.1.1 / 09「元数据锚点」）：只认「源 + 作品锚点」，
 * **不含域名、不含 vod_id**。
 *
 * 为什么改：2026-12-28 实测，同一部番在不同 CMS 域名下 `vod_id` 完全不同
 * （战车椅子 hhzyapi 180183 / guangsuapi 220269 / apibdzy 51454；芙莉莲 S1 70389 / 176331 / 1111）。
 * 06 的「源 + ids」跨域名对不上——06 之后 A 还会换/加域名，问题会更频繁。
 *
 * key 格式：`<MODE>|<anchor>`
 * - `m:<metadataId>`：已知元数据（Bangumi id）——**首选**，跨域名/跨站点稳定；
 * - `t:<titleAnchor>`：拿不到元数据时的规范化标题锚（[titleAnchor]）；
 * - `u:<favouriteId>`：标题也规范不出东西时的最后兜底（迁移时按行号生成，保证非空且唯一）。
 *
 * 锚点里**不含 vod_id / 域名**：同一作品在「元数据入口」和「源站入口」都算得出同一个 key
 * （元数据入口有 metadataId；源站入口详情加载后按标题反查元数据得 metadataId；反查不到才退回标题锚）。
 *
 * 纯函数，不依赖 Android；`FavouriteIdentityTest` 钉死规则。
 */
object FavouriteIdentity {

    /** key 里「源」与「锚点」的分隔符（锚点内部用 `:`，所以分隔符不用 `:`） */
    const val SEPARATOR = "|"

    private const val PREFIX_METADATA = "m:"
    private const val PREFIX_TITLE = "t:"
    private const val PREFIX_UNKNOWN = "u:"

    /** 「最终季」哨兵（与 [TitleMatcher.seasonOf] 的返回值一致），锚点里写成 `|final` */
    private const val FINAL_SEASON = 99

    /** 采集站标题里的集数范围（`01-12`）与噪声后缀（`全集`/`无修`…）：归一前先去掉 */
    // 数字边界：`01-12` 是集数范围；`2024-2025` 这种年份范围不能被当成集数范围（否则「某番 2024-2025」会被误剥）
    private val RANGE_PATTERN = Regex("""(?<!\d)\d{1,3}\s*[-~～]\s*\d{1,3}(?!\d)""")
    private val YEAR_BRACKET = Regex("""[（(\[]\s*((?:19|20)\d{2})\s*[）)\]]""")
    private val YEAR_SPACED = Regex("""(?:\s|^)((?:19|20)\d{2})(?=\s|$)""")
    private val OVA_PATTERN = Regex("""(?i)(?<![a-z])(ova|oad)(?![a-z])""")
    private val REMAKE_PATTERN = Regex("重制|重製|remake", RegexOption.IGNORE_CASE)
    private val NOISE_WORDS = listOf("全集", "无修版", "无修", "完结版", "完结", "中字", "国语", "日语", "高清")

    // ------------------------------------------------------------ 锚点

    /**
     * 元数据锚：`m:<id>`；id <= 0 返回 null（没有元数据）。
     */
    fun metadataAnchor(metadataId: Long): String? =
        if (metadataId > 0) "$PREFIX_METADATA$metadataId" else null

    /**
     * 标题锚：`t:<归一化标题>|s<季>[|movie|final][|ova][|remake][|y<年份>]`。
     *
     * - 归一化复用 [TitleMatcher.normalize]（去标点/空格、转小写、去季标），**不另写一套**；
     * - 季标取自 [TitleMatcher.seasonOf]：第一季→`s1`、第二季/Season 2/S2/Ⅱ→`s2`、最终季→`final`；
     *   **没写季标 = 第一季**（`s1`），与 `TitleMatcher.seasonCompatible` 同一口径；
     * - 剧场版 `movie`、OVA/OAD `ova`、重制版 `remake`、标题里写了年份 `y<年>`：**带上标记**，
     *   这样「同名不同年份 / 剧场版 / OVA / 重制版」不合并；
     * - 归一前先去掉采集站常见的集数范围与噪声后缀（`01-12`、`全集`、`无修`…）；
     * - 归一化后为空（标题全是符号）返回 null——调用方走 `u:` 兜底或拒绝写入。
     */
    fun titleAnchor(title: String): String? {
        val raw = title.trim()
        if (raw.isEmpty()) return null
        val year = (YEAR_BRACKET.find(raw) ?: YEAR_SPACED.find(raw))?.groupValues?.get(1)
        val movie = TitleMatcher.isMovie(raw)
        val ova = OVA_PATTERN.containsMatchIn(raw)
        val remake = REMAKE_PATTERN.containsMatchIn(raw)
        var cleaned = raw.replace(RANGE_PATTERN, " ")
        NOISE_WORDS.forEach { cleaned = cleaned.replace(it, " ") }
        val base = TitleMatcher.normalize(cleaned)
        if (base.isEmpty()) return null
        val season = TitleMatcher.seasonOf(cleaned)
        val sb = StringBuilder(PREFIX_TITLE).append(base)
        when {
            movie -> sb.append("|movie")
            season == FINAL_SEASON -> sb.append("|final")
            season == null -> sb.append("|s1")
            else -> sb.append("|s").append(season)
        }
        if (ova) sb.append("|ova")
        if (remake) sb.append("|remake")
        if (year != null) sb.append("|y").append(year)
        return sb.toString()
    }

    /**
     * 规范身份：`<MODE>|<anchor>`。
     * 元数据已知（[metadataId] > 0）优先用元数据锚；否则用标题锚；都算不出返回空串（不得写入）。
     */
    fun canonicalKey(mode: SourceMode, metadataId: Long, title: String): String {
        val anchor = metadataAnchor(metadataId) ?: titleAnchor(title) ?: return ""
        return "${mode.name}$SEPARATOR$anchor"
    }

    /**
     * 同一个作品的**全部候选身份键**（2.1.1 / 09「读时双查」）：知道元数据 id 时给
     * `m:<id>` 键 + 标题锚键，不知道时只给标题锚键。去重、保持顺序（元数据键在前）。
     */
    fun candidateKeys(mode: SourceMode, metadataId: Long, title: String): List<String> {
        val keys = mutableListOf<String>()
        metadataAnchor(metadataId)?.let { keys += "${mode.name}$SEPARATOR$it" }
        titleAnchor(title)?.let { keys += "${mode.name}$SEPARATOR$it" }
        return keys.distinct()
    }

    /** 迁移兜底：标题也规范不出东西的旧收藏，用行号做唯一锚（非空且稳定） */
    fun unknownKey(mode: SourceMode, favouriteId: Long): String =
        "${mode.name}$SEPARATOR$PREFIX_UNKNOWN$favouriteId"

    // ------------------------------------------------------------ 解析 / 判断

    /** 取 key 的锚点部分；格式不对（源名不是已知 SourceMode）返回空串 */
    fun anchorOf(key: String): String {
        val idx = key.indexOf(SEPARATOR)
        if (idx <= 0 || idx == key.length - 1) return ""
        runCatching { SourceMode.valueOf(key.substring(0, idx)) }.getOrNull() ?: return ""
        return key.substring(idx + 1)
    }

    /** key 里的源；格式不对返回 null */
    fun modeOf(key: String): SourceMode? {
        val idx = key.indexOf(SEPARATOR)
        if (idx <= 0) return null
        return runCatching { SourceMode.valueOf(key.substring(0, idx)) }.getOrNull()
    }

    /** 元数据锚里的 Bangumi id；没有/不是元数据锚返回 null */
    fun metadataIdOf(key: String): Long? {
        val anchor = anchorOf(key)
        if (!anchor.startsWith(PREFIX_METADATA)) return null
        return anchor.removePrefix(PREFIX_METADATA).toLongOrNull()?.takeIf { it > 0 }
    }

    /** 是不是 09 新格式的 key（`<MODE>|<m:|t:|u:>`） */
    fun isAnchoredKey(key: String): Boolean {
        val anchor = anchorOf(key)
        return anchor.startsWith(PREFIX_METADATA) || anchor.startsWith(PREFIX_TITLE) || anchor.startsWith(PREFIX_UNKNOWN)
    }

    // ------------------------------------------------------------ 06 旧格式（只给迁移 / 旧 key 读取用）

    /**
     * 06 的旧身份：`<MODE>:ids:<编号>`（CMS）或 `<MODE>:path:<规范路径>`（其他源）。
     * 只在「4→5 迁移」「兼容旧 key 读取」时用，**不再写入新收藏**。
     */
    fun legacyKey(mode: SourceMode, detailUrl: String): String {
        val url = detailUrl.trim()
        if (url.isEmpty()) return ""
        if (isCms(mode)) {
            val ids = legacyCmsVodId(url)
            if (!ids.isNullOrEmpty()) return "${mode.name}:ids:$ids"
            return "${mode.name}:path:${normalizedPathWithQuery(url)}"
        }
        return "${mode.name}:path:${normalizedPath(url)}"
    }

    /** 是否 06 旧格式的 key（`Lz:ids:123` / `Lz:path:/...` / `Silisili:path:/...`） */
    fun isLegacyKey(key: String): Boolean =
        key.contains(":ids:") || key.contains(":path:")

    /** 当前在用的采集源（与 CmsSource 子类一一对应：Lz / Bf / Md） */
    private val CMS_MODES = setOf(SourceMode.Lz, SourceMode.Bf, SourceMode.Md)

    fun isCms(mode: SourceMode): Boolean = mode in CMS_MODES

    /** 06 旧 key 的编号提取（只给旧数据兼容用） */
    fun legacyCmsVodId(detailUrl: String): String? {
        val query = queryOf(detailUrl) ?: return null
        query.split('&').forEach { part ->
            val idx = part.indexOf('=')
            if (idx <= 0) return@forEach
            if (part.substring(0, idx).trim() != "ids") return@forEach
            val raw = part.substring(idx + 1)
            val value = runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw).trim()
            if (value.isNotEmpty() && value.all(Char::isDigit)) return value
        }
        return null
    }

    /** 去掉协议/域名/query/fragment 后的规范化路径（以 / 开头、无尾斜杠） */
    fun normalizedPath(url: String): String {
        val noFragment = url.trim().substringBefore('#')
        val noQuery = noFragment.substringBefore('?')
        return normalizeSlashes(stripAuthority(noQuery))
    }

    private fun normalizedPathWithQuery(url: String): String {
        val noFragment = url.trim().substringBefore('#')
        val pathAndQuery = stripAuthority(noFragment)
        val q = pathAndQuery.indexOf('?')
        val path = normalizeSlashes(if (q >= 0) pathAndQuery.substring(0, q) else pathAndQuery)
        val query = if (q >= 0) pathAndQuery.substring(q + 1).trimEnd('&') else ""
        return if (query.isEmpty()) path else "$path?$query"
    }

    private fun stripAuthority(url: String): String {
        val schemeIdx = url.indexOf("://")
        if (schemeIdx < 0) return url
        val start = schemeIdx + 3
        val slash = url.indexOf('/', start)
        return if (slash >= 0) url.substring(slash) else ""
    }

    private fun normalizeSlashes(raw: String): String {
        var path = raw.trim().replace(Regex("/{2,}"), "/")
        if (path.isEmpty() || path == "/") return "/"
        if (!path.startsWith("/")) path = "/$path"
        path = path.trimEnd('/')
        return path.ifEmpty { "/" }
    }

    private fun queryOf(url: String): String? {
        val noFragment = url.trim().substringBefore('#')
        val q = noFragment.indexOf('?')
        if (q < 0 || q == noFragment.length - 1) return null
        return noFragment.substring(q + 1)
    }
}
