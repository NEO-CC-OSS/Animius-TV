package com.lanlinju.hlsfilter

import java.math.BigDecimal
import java.math.RoundingMode
import java.net.URI
import kotlin.math.abs

/**
 * m3u8 源站广告过滤核心（纯 Kotlin，无 Android/Media3 依赖）。
 *
 * 背景：部分采集源把贴片广告分片拼进 media playlist，用
 * `#EXT-X-DISCONTINUITY` 与正片隔开（片头/片中/片尾均可出现）。
 * 本模块在 playlist 文本层识别并删除广告组，播放端与下载端共用同一套规则。
 * 强信号来自 2026-12-12 对五源真实 playlist 的样本校准：
 * Lz 广告组带 `# ppvod-ad-injected v1` 注释、 Bf 广告走 `/video/adjump/` 路径、
 * Md 同一广告组在一集内逐字重复多次。
 *
 * 纯函数：[M3u8AdFilter.filter] 输入 playlist 文本、base URI 与策略，
 * 输出过滤后文本与诊断信息。只用 java.net.URI / java.math.BigDecimal 等
 * API 1 级别的 JDK 类，minSdk 24 可直接运行，无需 core library desugaring。
 *
 * 原则：宁可漏删，不可误杀正片；任何不确定整份放行原文
 * （[FilterResult.fallbackToOriginal] = true 且 text 为原文）。
 * URI 解析以 [URI.resolve] 为主、字符串拼接兜底，见 [resolveUri] 注释。
 */

data class AdFilterPolicy(
    val enabled: Boolean = true,
    val strongEnabled: Boolean = true,
    val heuristicEnabled: Boolean = true,
    val maxRemovedDurationRatio: Double = 0.15,
    val maxRemovedSegmentRatio: Double = 0.30,
    /** 源站已验证指纹：广告组首片时长集合（秒，容差 0.01）。 */
    val fingerprintFirstDurations: List<Double> = emptyList(),
    val adPathKeywords: List<String> = listOf("adjump"),
    /** 总时长低于此只跑强信号。 */
    val shortContentSeconds: Double = 300.0,
    /** 删除后剩余低于此触发保险丝（短片除外）。 */
    val minRemainingSeconds: Double = 300.0,
)

data class RemovedGroup(
    val group: Int,
    val segments: Int,
    /** 组总时长（秒，round 到 3 位，与 Python 版一致）。 */
    val duration: Double,
    val reasons: List<String>,
)

data class FilterResult(
    val text: String,
    val fallbackToOriginal: Boolean,
    /** 安全门槛命中原因（放行时）；过滤成功或保险丝触发时为空。 */
    val gate: String = "",
    val fuseTriggered: Boolean = false,
    val fuseReason: String = "",
    val removedGroups: List<RemovedGroup> = emptyList(),
    val removedDuration: Double = 0.0,
    val removedSegments: Int = 0,
    val totalDuration: Double = 0.0,
    val totalSegments: Int = 0,
)

object M3u8AdFilter {

    private val SUSPICIOUS_TLDS = listOf(".bet", ".casino", ".vip", ".top", ".xyz", ".buzz", ".click")
    private val AD_COMMENT_MARKERS = listOf("ad-injected", "ppvod-ad")

    private val KEY_METHOD_REGEX = Regex("""METHOD=([A-Za-z0-9-]+)""")
    private val KEY_IV_REGEX = Regex("""(?<![A-Za-z])IV=""")
    private val TRACKING_URI_REGEX = Regex("""\.(ts|m4s|mp4)(\?|$)""")

    // ---------------------------------------------------------------- 内部结构

    private class Segment(
        val index: Int,               // 全片序号（0 起）
        var group: Int,               // DISCONTINUITY 组序号
        val duration: Double,
        val durationRaw: String,      // EXTINF 原文（含逗号后标题）
        val uri: String,              // URI 原文
        val resolved: String,         // 相对 base 解析后的绝对 URI
        val pattern: String,          // host + 目录前缀（少数派判定用）
        val preTags: List<String>,    // 分片前标签原文（KEY/MAP/BYTERANGE 等）
        val keyState: String?,        // 生效中的 EXT-X-KEY 原文（null=无）
        val mapState: String?,        // 生效中的 EXT-X-MAP 原文
    )

    private class Group(var index: Int) {
        val segments = mutableListOf<Segment>()
        /** 组前注释行。 */
        val commentMarkers = mutableListOf<String>()

        val duration: Double get() = segments.sumOf { it.duration }

        /** 按时长加权的主导模式；并列时取先出现者（对齐 Python Counter.most_common）。 */
        val dominantPattern: String
            get() {
                val counter = LinkedHashMap<String, Double>()
                for (s in segments) counter[s.pattern] = (counter[s.pattern] ?: 0.0) + s.duration
                return counter.maxByOrNull { it.value }?.key ?: ""
            }
    }

    private class Parsed {
        /** 第一个分片前的头部标签（不含 DISCONTINUITY/KEY/MAP 状态行）。 */
        val headerTags = mutableListOf<String>()
        var groups: List<Group> = emptyList()
        val segments = mutableListOf<Segment>()
        var hasEndlist = false
        var playlistType = ""
        var isMaster = false
        var mediaSequence = 0
        var hasMediaSequence = false
    }

    // ---------------------------------------------------------------- URI 处理

    /**
     * 解析已解析 URI 的 host 与 path，语义对齐 Python `urlparse`：
     * hostname 小写、去 userinfo/端口/IPv6 方括号；path 保留原文
     * （百分号编码与中文均不解码）。不用 [URI.getHost]，因为它对下划线等
     * 非法 host 返回 null，而 urlparse 会原样给出。
     */
    private fun hostAndPath(resolvedUri: String): Pair<String, String> {
        var rest = resolvedUri
        val hashIdx = rest.indexOf('#')
        if (hashIdx >= 0) rest = rest.substring(0, hashIdx)
        val queryIdx = rest.indexOf('?')
        if (queryIdx >= 0) rest = rest.substring(0, queryIdx)
        val schemeMatch = SCHEME_REGEX.find(rest)
        if (schemeMatch != null) rest = rest.substring(schemeMatch.value.length)
        var host = ""
        var path = rest
        if (rest.startsWith("//")) {
            val afterSlashes = rest.substring(2)
            val slashIdx = afterSlashes.indexOf('/')
            val authority = if (slashIdx >= 0) afterSlashes.substring(0, slashIdx) else afterSlashes
            path = if (slashIdx >= 0) afterSlashes.substring(slashIdx) else ""
            var hostPort = authority.substringAfterLast('@')
            host = if (hostPort.startsWith("[")) {
                hostPort.substring(1).substringBefore(']')
            } else {
                hostPort.substringBefore(':')
            }.lowercase()
        }
        return host to path
    }

    private val SCHEME_REGEX = Regex("""^[A-Za-z][A-Za-z0-9+.-]*:""")

    /** pattern = host + 目录前缀（path 去掉最后一个 `/` 之后的部分；无 `/` 时目录即整个 path，与 Python rsplit 一致）。 */
    private fun patternOf(resolvedUri: String): String {
        val (host, path) = hostAndPath(resolvedUri)
        val directory = path.substringBeforeLast('/', missingDelimiterValue = path)
        // substringBeforeLast 在无分隔符时返回原串、分隔符在首位时返回 ""，与 Python rsplit("/",1)[0] 一致；
        // 但 path 以 "/" 结尾时 Python 目录为去掉尾斜杠的前缀，此处同样如此。
        return host + directory
    }

    /**
     * 相对 base 解析分片 URI，语义对齐 Python `urljoin(base, ref)`。
     *
     * 主路径用 [URI.resolve]；实测（JDK 17）它与 urljoin 的差异及处理：
     * - 绝对路径/相对路径中的 `.`/`..`：urljoin 会归一化，URI.resolve 对绝对路径
     *   不归一化（`/x/../y.ts` 原样保留）→ 对无 scheme、非协议相对的 ref 追加
     *   [URI.normalize]。绝对 URI 与协议相对 ref 两边都不归一化，不做处理。
     * - query-only ref（`?q=1`）：URI.resolve 会丢掉 base 文件名，urljoin 保留
     *   → 走字符串兜底。空 ref 同理（分片 URI 不会为空，仅为完整性）。
     * - 中文路径：URI 可直接解析（非 ASCII 字符不抛异常），Bf 复刻的
     *   「第001集」base 实测可 resolve；含空格、`|` 等非法字符时 URI 构造抛
     *   URISyntaxException → 走字符串兜底，绝不崩。
     */
    private fun resolveUri(baseUri: String, ref: String): String {
        if (ref.isEmpty() || ref.startsWith("?")) return resolveUriFallback(baseUri, ref)
        return try {
            val resolved = URI(baseUri).resolve(ref)
            val needsNormalize = SCHEME_REGEX.find(ref) == null && !ref.startsWith("//")
            (if (needsNormalize) resolved.normalize() else resolved).toString()
        } catch (e: Exception) {
            resolveUriFallback(baseUri, ref)
        }
    }

    /**
     * 字符串拼接兜底：复刻 urljoin 的合并规则（scheme/协议相对/绝对路径/
     * 相对路径/query-only），相对与绝对路径做 dot-segment 归一化，
     * 绝对 URI 与协议相对原样返回（与 urljoin 一致）。
     */
    private fun resolveUriFallback(baseUri: String, ref: String): String {
        if (SCHEME_REGEX.find(ref) != null) return ref
        val baseScheme = SCHEME_REGEX.find(baseUri)?.value?.dropLast(1) ?: ""
        if (ref.startsWith("//")) {
            return if (baseScheme.isNotEmpty()) "$baseScheme:$ref" else ref
        }
        // 拆 base：scheme://authority/path?query#frag
        var baseRest = if (baseScheme.isNotEmpty()) baseUri.substring(baseScheme.length + 1) else baseUri
        val baseHash = baseRest.indexOf('#')
        if (baseHash >= 0) baseRest = baseRest.substring(0, baseHash)
        var baseQuery: String? = null
        val baseQueryIdx = baseRest.indexOf('?')
        if (baseQueryIdx >= 0) {
            baseQuery = baseRest.substring(baseQueryIdx + 1)
            baseRest = baseRest.substring(0, baseQueryIdx)
        }
        var authority: String? = null
        var basePath = baseRest
        if (baseRest.startsWith("//")) {
            val afterSlashes = baseRest.substring(2)
            val slashIdx = afterSlashes.indexOf('/')
            authority = if (slashIdx >= 0) afterSlashes.substring(0, slashIdx) else afterSlashes
            basePath = if (slashIdx >= 0) afterSlashes.substring(slashIdx) else ""
        }
        // 拆 ref 的 path/query/fragment
        var refRest = ref
        var refFragment: String? = null
        val refHash = refRest.indexOf('#')
        if (refHash >= 0) {
            refFragment = refRest.substring(refHash + 1)
            refRest = refRest.substring(0, refHash)
        }
        var refQuery: String? = null
        val refQueryIdx = refRest.indexOf('?')
        if (refQueryIdx >= 0) {
            refQuery = refRest.substring(refQueryIdx + 1)
            refRest = refRest.substring(0, refQueryIdx)
        }
        val refPath = refRest

        val mergedPath: String
        val mergedQuery: String?
        when {
            refPath.isEmpty() -> {
                mergedPath = basePath
                mergedQuery = refQuery ?: baseQuery
            }
            refPath.startsWith("/") -> {
                mergedPath = removeDotSegments(refPath)
                mergedQuery = refQuery
            }
            else -> {
                val baseDir = when {
                    authority != null && basePath.isEmpty() -> "/"
                    else -> basePath.substringBeforeLast('/', missingDelimiterValue = "")
                        .let { if (it.isEmpty() && !basePath.contains('/')) "" else "$it/" }
                }
                mergedPath = removeDotSegments(baseDir + refPath)
                mergedQuery = refQuery
            }
        }
        return buildString {
            if (baseScheme.isNotEmpty()) append(baseScheme).append(':')
            if (authority != null) append("//").append(authority)
            append(mergedPath)
            if (mergedQuery != null) append('?').append(mergedQuery)
            if (refFragment != null) append('#').append(refFragment)
        }
    }

    /** RFC 3986 remove_dot_segments，与 urljoin 对相对/绝对路径的归一化结果一致。 */
    private fun removeDotSegments(path: String): String {
        var input = path
        val output = StringBuilder()
        while (input.isNotEmpty()) {
            when {
                input.startsWith("../") -> input = input.substring(3)
                input.startsWith("./") -> input = input.substring(2)
                input.startsWith("/./") -> input = "/" + input.substring(3)
                input == "/." -> input = "/"
                input.startsWith("/../") -> {
                    input = "/" + input.substring(4)
                    removeLastSegment(output)
                }
                input == "/.." -> {
                    input = "/"
                    removeLastSegment(output)
                }
                input == "." || input == ".." -> input = ""
                else -> {
                    val start = if (input.startsWith("/")) 1 else 0
                    val nextSlash = input.indexOf('/', start)
                    val end = if (nextSlash >= 0) nextSlash else input.length
                    output.append(input, 0, end)
                    input = input.substring(end)
                }
            }
        }
        return output.toString()
    }

    private fun removeLastSegment(output: StringBuilder) {
        val idx = output.lastIndexOf("/")
        output.setLength(if (idx >= 0) idx else 0)
    }

    // ---------------------------------------------------------------- 解析

    private fun parse(text: String, baseUri: String): Parsed {
        val parsed = Parsed()
        val lines = text.replace("\r\n", "\n").replace("\r", "\n").split("\n")
        val allGroups = mutableListOf(Group(0))
        var group = allGroups[0]
        var pendingTags = mutableListOf<String>()      // 待挂到下一个分片的标签
        var pendingComments = mutableListOf<String>()
        var keyState: String? = null
        var mapState: String? = null
        var seenSegment = false
        var extinfRaw: String? = null
        var extinfDur = 0.0

        for (raw in lines) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            when {
                line.startsWith("#EXT-X-STREAM-INF") || line.startsWith("#EXT-X-I-FRAME-STREAM-INF") -> {
                    parsed.isMaster = true
                }
                line.startsWith("#EXT-X-ENDLIST") -> parsed.hasEndlist = true
                line.startsWith("#EXT-X-PLAYLIST-TYPE:") -> {
                    parsed.playlistType = line.substringAfter(':').trim().uppercase()
                    if (!seenSegment) parsed.headerTags.add(line)
                }
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> {
                    line.substringAfter(':').trim().toIntOrNull()?.let {
                        parsed.mediaSequence = it
                        parsed.hasMediaSequence = true
                    }
                    // 重写时单独生成
                }
                line.startsWith("#EXT-X-DISCONTINUITY-SEQUENCE") -> {
                    // 重写时规范化生成（实际省略，见 filter 重写段注释）
                }
                line == "#EXT-X-DISCONTINUITY" -> {
                    if (group.segments.isNotEmpty() || seenSegment) {
                        group = Group(allGroups.size)
                        allGroups.add(group)
                    }
                    // 首组前的 DISCONTINUITY（Bf 样本）不产生空组。
                    // DISCONTINUITY 前的注释（如 Lz 的 # ppvod-ad-injected v1）属于紧随其后的组，保留待挂。
                }
                line.startsWith("#EXT-X-KEY") -> {
                    keyState = line
                    pendingTags.add(line)
                }
                line.startsWith("#EXT-X-MAP") -> {
                    mapState = line
                    pendingTags.add(line)
                }
                line.startsWith("#EXTINF:") -> {
                    extinfRaw = line
                    extinfDur = line.substring("#EXTINF:".length)
                        .substringBefore(',').toDoubleOrNull() ?: 0.0
                }
                line.startsWith("#") -> {
                    when {
                        line.startsWith("#EXT-X-CUE") || line.startsWith("#EXT-X-DATERANGE") ||
                            line.startsWith("#EXT-X-SCTE35") -> pendingTags.add(line) // 广告元数据，重写时丢弃
                        line.startsWith("#EXT") -> {
                            if (!seenSegment && extinfRaw == null) parsed.headerTags.add(line)
                            else pendingTags.add(line)
                        }
                        else -> pendingComments.add(line) // 注释（如 # ppvod-ad-injected v1）
                    }
                }
                else -> {
                    // 分片 URI 行；无 EXTINF 的裸 URI（master variant 等）不计入分片，
                    // 且不清除 pending 标签/注释（与 Python 一致）。
                    val rawExtinf = extinfRaw ?: continue
                    val resolved = resolveUri(baseUri, line)
                    val seg = Segment(
                        index = parsed.segments.size,
                        group = group.index,
                        duration = extinfDur,
                        durationRaw = rawExtinf,
                        uri = line,
                        resolved = resolved,
                        pattern = patternOf(resolved),
                        preTags = pendingTags.toList(),
                        keyState = keyState,
                        mapState = mapState,
                    )
                    if (pendingComments.isNotEmpty() && group.segments.isEmpty()) {
                        group.commentMarkers.addAll(pendingComments)
                    }
                    pendingTags = mutableListOf()
                    pendingComments = mutableListOf()
                    extinfRaw = null
                    seenSegment = true
                    group.segments.add(seg)
                    parsed.segments.add(seg)
                }
            }
        }

        parsed.groups = allGroups.filter { it.segments.isNotEmpty() }
        parsed.groups.forEachIndexed { i, g ->
            g.index = i
            g.segments.forEach { it.group = i }
        }
        return parsed
    }

    private fun keyMethod(keyLine: String?): String {
        if (keyLine.isNullOrEmpty()) return "NONE"
        return KEY_METHOD_REGEX.find(keyLine)?.groupValues?.get(1)?.uppercase() ?: "NONE"
    }

    private fun hasIv(keyLine: String?): Boolean =
        !keyLine.isNullOrEmpty() && KEY_IV_REGEX.containsMatchIn(keyLine)

    /** Python round(x, 3)：half-even。Math.rint 同为 half-even。 */
    private fun round3(value: Double): Double = Math.rint(value * 1000.0) / 1000.0

    /** Python f"{ratio:.1%}"：half-even 取 1 位小数后加 %。 */
    private fun formatPercent(ratio: Double): String =
        BigDecimal(ratio * 100.0).setScale(1, RoundingMode.HALF_EVEN).toPlainString() + "%"

    /** Python f"{value:.0f}"：half-even 取整。 */
    private fun formatWhole(value: Double): String =
        BigDecimal(value).setScale(0, RoundingMode.HALF_EVEN).toPlainString()

    // ---------------------------------------------------------------- 过滤主入口

    fun filter(
        text: String,
        baseUri: String,
        policy: AdFilterPolicy = AdFilterPolicy(),
    ): FilterResult {
        if (!policy.enabled || text.isEmpty() || !text.take(64).contains("#EXTM3U")) {
            return FilterResult(text = text, fallbackToOriginal = true, gate = "disabled-or-not-playlist")
        }

        val parsed = parse(text, baseUri)
        val totalSegments = parsed.segments.size
        val totalDuration = parsed.segments.sumOf { it.duration }

        fun fallback(gate: String) = FilterResult(
            text = text, fallbackToOriginal = true, gate = gate,
            totalDuration = totalDuration, totalSegments = totalSegments,
        )

        // ---- 安全门槛 ----
        if (parsed.isMaster || parsed.segments.isEmpty()) return fallback("master-or-no-segments")
        if (!parsed.hasEndlist && parsed.playlistType != "VOD") return fallback("live-no-endlist")
        for (seg in parsed.segments) {
            if (keyMethod(seg.keyState) == "AES-128" && !hasIv(seg.keyState)) {
                return fallback("aes128-no-iv")
            }
        }

        val groups = parsed.groups
        val totalDur = totalDuration
        val totalSegs = totalSegments

        // 全片模式分布（按时长加权）；并列取先出现者，对齐 Counter.most_common
        val patternDur = LinkedHashMap<String, Double>()
        for (s in parsed.segments) patternDur[s.pattern] = (patternDur[s.pattern] ?: 0.0) + s.duration
        val (majorityPattern, majorityDur) = patternDur.maxByOrNull { it.value }!!.toPair()
        val majorityShare = if (totalDur != 0.0) majorityDur / totalDur else 0.0
        // 全片分片时长众数（round 到 3 位后计数）
        val durCounter = LinkedHashMap<Double, Int>()
        for (s in parsed.segments) {
            val key = round3(s.duration)
            durCounter[key] = (durCounter[key] ?: 0) + 1
        }
        val (modalDur, modalCount) = durCounter.maxByOrNull { it.value }!!.toPair()
        val modalShare = if (totalSegs != 0) modalCount.toDouble() / totalSegs else 0.0

        // 逐字重复组检测：相同 URI 序列出现 >=2 次
        val uriSeqCount = HashMap<List<String>, Int>()
        for (g in groups) {
            val key = g.segments.map { it.uri }
            uriSeqCount[key] = (uriSeqCount[key] ?: 0) + 1
        }

        val longestGroupDur = groups.maxOf { it.duration }
        val groupSizes = groups.map { it.segments.size }.sorted()
        val medianGroupSize = if (groupSizes.isNotEmpty()) groupSizes[groupSizes.size / 2] else 0

        val shortContent = totalDur < policy.shortContentSeconds

        fun isMinority(g: Group): Boolean {
            if (majorityShare < 0.5) return false // 无多数派，少数派信号不可用
            val share = if (totalDur != 0.0) (patternDur[g.dominantPattern] ?: 0.0) / totalDur else 0.0
            return g.dominantPattern != majorityPattern && share < 0.10
        }

        fun strongReasons(g: Group): List<String> {
            val reasons = mutableListOf<String>()
            if (!policy.strongEnabled) return reasons
            // ad-injected 注释标记（Lz 实证）
            if (g.commentMarkers.any { c -> AD_COMMENT_MARKERS.any { it in c.lowercase() } }) {
                reasons.add("ad-injected-comment")
            }
            // 广告路径词段（Bf adjump 实证）；关键词按原文匹配（path 已小写化，与 Python 一致）
            if (g.segments.any { s ->
                    val path = hostAndPath(s.resolved).second.lowercase()
                    policy.adPathKeywords.any { it in path }
                }
            ) {
                reasons.add("ad-path-keyword")
            }
            // 逐字重复的短少数派组（Md 实证）
            if ((uriSeqCount[g.segments.map { it.uri }] ?: 0) >= 2 &&
                g.duration <= 90 && g.segments.size <= 15 && isMinority(g)
            ) {
                reasons.add("repeated-identical-group")
            }
            // 源站指纹首片时长 + 少数派
            if (g.segments.isNotEmpty() && policy.fingerprintFirstDurations.isNotEmpty() && isMinority(g)) {
                val first = g.segments[0].duration
                if (policy.fingerprintFirstDurations.any { abs(first - it) <= 0.01 }) {
                    reasons.add("source-fingerprint")
                }
            }
            // 外来域名 + 可疑 TLD + 少数派
            if (g.segments.any { s ->
                    val host = hostAndPath(s.resolved).first
                    host.isNotEmpty() && SUSPICIOUS_TLDS.any { host.endsWith(it) } && isMinority(g)
                }
            ) {
                reasons.add("foreign-suspicious-tld")
            }
            return reasons
        }

        fun trackingSegments(g: Group): Boolean =
            // 极短追踪分片：<0.5s 且不是正常 ts/fMP4 形态
            g.segments.any { it.duration < 0.5 && !TRACKING_URI_REGEX.containsMatchIn(it.uri) }

        fun heuristicReasons(g: Group): List<String> {
            if (!policy.heuristicEnabled || shortContent) return emptyList()
            // 硬条件
            if (g.duration < 3 || g.duration > 90) return emptyList()
            if (g.segments.size > 15) return emptyList()
            if (g.duration >= longestGroupDur) return emptyList()
            val signals = mutableListOf<String>()
            val minority = isMinority(g)
            if (minority) signals.add("minority-pattern")
            // 时长指纹异常
            var fingerprint = false
            if (g.segments.isNotEmpty() && policy.fingerprintFirstDurations.isNotEmpty()) {
                if (policy.fingerprintFirstDurations.any { abs(g.segments[0].duration - it) <= 0.01 }) {
                    fingerprint = true
                }
            }
            val groupDurCounter = LinkedHashMap<Double, Int>()
            for (s in g.segments) {
                val key = round3(s.duration)
                groupDurCounter[key] = (groupDurCounter[key] ?: 0) + 1
            }
            val groupModal = groupDurCounter.maxByOrNull { it.value }!!.key
            val integerGroup = if (g.segments.size > 1) {
                g.segments.dropLast(1).all { abs(it.duration - Math.rint(it.duration)) < 1e-6 }
            } else {
                false
            }
            val fractionalContent = abs(modalDur - Math.rint(modalDur)) > 1e-6
            if (fingerprint || (integerGroup && fractionalContent) ||
                (modalShare > 0.6 && abs(groupModal - modalDur) > 0.01)
            ) {
                signals.add("duration-fingerprint")
                fingerprint = true
            }
            // 位置异常（OP/ED 保护：首尾组 60-120s 需强信号或少数派+指纹）
            val isEdge = g.index == 0 || g.index == groups.size - 1
            if (isEdge && g.duration >= 60 && g.duration <= 120) {
                if (!(minority && fingerprint)) return emptyList()
            }
            if (isEdge || g.duration < 30) signals.add("position")
            // 组规模异常
            if (medianGroupSize >= 20 && g.segments.size < 0.25 * medianGroupSize) {
                signals.add("group-size")
            }
            return if (signals.size >= 2) signals else emptyList()
        }

        // ---- 判定 ----
        if (groups.size == 1 && groups.none { strongReasons(it).isNotEmpty() || trackingSegments(it) }) {
            return fallback("single-group-no-strong-signal")
        }

        val removed = LinkedHashMap<Int, List<String>>()
        for (g in groups) {
            val strong = strongReasons(g)
            if (strong.isNotEmpty()) {
                removed[g.index] = strong
                continue
            }
            if (trackingSegments(g) && groups.size > 1 && g.duration <= 90) {
                removed[g.index] = listOf("tracking-segment")
                continue
            }
            val heuristic = heuristicReasons(g)
            if (heuristic.isNotEmpty()) removed[g.index] = heuristic
        }

        if (removed.isEmpty()) return fallback("no-ad-group-detected")
        if (removed.size == groups.size) return fallback("all-groups-flagged")

        val removedDuration = removed.keys.sumOf { groups[it].duration }
        val removedSegments = removed.keys.sumOf { groups[it].segments.size }
        val removedGroups = removed.keys.sorted().map { i ->
            RemovedGroup(
                group = i,
                segments = groups[i].segments.size,
                duration = round3(groups[i].duration),
                reasons = removed[i]!!,
            )
        }

        fun fuseFallback(reason: String) = FilterResult(
            text = text, fallbackToOriginal = true,
            fuseTriggered = true, fuseReason = reason,
            removedGroups = removedGroups,
            removedDuration = removedDuration, removedSegments = removedSegments,
            totalDuration = totalDuration, totalSegments = totalSegments,
        )

        // ---- 保险丝 ----
        val fuse = when {
            totalDur != 0.0 && removedDuration / totalDur > policy.maxRemovedDurationRatio ->
                "removed-duration-ratio ${formatPercent(removedDuration / totalDur)}"
            totalSegs != 0 && removedSegments.toDouble() / totalSegs > policy.maxRemovedSegmentRatio ->
                "removed-segment-ratio ${formatPercent(removedSegments.toDouble() / totalSegs)}"
            !shortContent && (totalDur - removedDuration) < policy.minRemainingSeconds ->
                "remaining ${formatWhole(totalDur - removedDuration)}s < ${formatWhole(policy.minRemainingSeconds)}s"
            else -> ""
        }
        if (fuse.isNotEmpty()) return fuseFallback(fuse)

        // ---- 重写 ----
        val kept = groups.filter { it.index !in removed }
        var headRemovedSegs = 0
        for (g in groups) {
            if (g.index in removed && kept.all { it.index > g.index }) {
                headRemovedSegs += g.segments.size
            } else {
                break
            }
        }

        val out = mutableListOf("#EXTM3U")
        for (tag in parsed.headerTags) {
            if (tag == "#EXTM3U") continue
            out.add(tag)
        }
        if (parsed.hasMediaSequence) {
            out.add("#EXT-X-MEDIA-SEQUENCE:${parsed.mediaSequence + headRemovedSegs}")
        }
        // DISCONTINUITY-SEQUENCE：被删组在保留组之前造成的序号偏移无法精确还原时省略该标签，
        // 播放器按 0 处理；无加密/显式 IV 场景下可接受。

        var emittedKey: String? = null
        var emittedMap: String? = null
        var firstKeptGroup = true
        for (g in kept) {
            if (!firstKeptGroup) out.add("#EXT-X-DISCONTINUITY")
            firstKeptGroup = false
            for (seg in g.segments) {
                // KEY/MAP 状态重建：只在生效状态变化处发标签
                if (seg.keyState != emittedKey) {
                    when {
                        seg.keyState != null -> out.add(seg.keyState)
                        emittedKey != null && keyMethod(emittedKey) != "NONE" ->
                            out.add("#EXT-X-KEY:METHOD=NONE")
                    }
                    emittedKey = seg.keyState
                }
                if (seg.mapState != emittedMap) {
                    if (seg.mapState != null) out.add(seg.mapState)
                    emittedMap = seg.mapState
                }
                for (tag in seg.preTags) {
                    if (tag.startsWith("#EXT-X-KEY") || tag.startsWith("#EXT-X-MAP")) {
                        continue // 已按状态重建
                    }
                    if (tag.startsWith("#EXT-X-CUE") || tag.startsWith("#EXT-X-DATERANGE") ||
                        tag.startsWith("#EXT-X-SCTE35")
                    ) {
                        continue // 广告元数据残留丢弃
                    }
                    out.add(tag)
                }
                out.add(seg.durationRaw)
                out.add(seg.uri)
            }
        }
        if (parsed.hasEndlist) out.add("#EXT-X-ENDLIST")

        val newText = out.joinToString("\n") + "\n"
        // 结构校验
        val check = parse(newText, baseUri)
        if (check.segments.isEmpty() || check.segments.sumOf { it.duration } <= 0) {
            return fuseFallback("rewrite-validation-failed")
        }
        if (check.segments.map { it.uri } != kept.flatMap { g -> g.segments.map { it.uri } }) {
            return fuseFallback("rewrite-order-mismatch")
        }

        return FilterResult(
            text = newText, fallbackToOriginal = false,
            removedGroups = removedGroups,
            removedDuration = removedDuration, removedSegments = removedSegments,
            totalDuration = totalDuration, totalSegments = totalSegments,
        )
    }
}
