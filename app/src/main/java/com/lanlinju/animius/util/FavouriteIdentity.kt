package com.lanlinju.animius.util

import java.net.URLDecoder

/**
 * 收藏的规范身份（2.1.1 / 06）：只认「源 + 番剧编号」，域名不进身份。
 *
 * - 采集源（Lz/Bf/Md）：取 detailUrl 查询参数里的 `ids`（苹果CMS 的 vod_id）；
 *   同一源 A/B 域名下同一 `ids` → 同一个 key；
 * - 非采集源（Silisili 等）：源 + 去掉协议/域名后的规范化路径；
 * - detail_url 只当「上次可用地址 / 展示链接」，不再参与判重、删除、心形判定。
 *
 * 纯函数，便于 JVM 单测；不依赖 Android。
 */
object FavouriteIdentity {

    /**
     * 当前在用的采集源（与 CmsSource 子类一一对应：LzSource / BfSource / MdSource）。
     *
     * ⚠️ 新增 CmsSource 子类时必须同步加到这里，否则新源会退化成「路径身份」——
     * 同一部番在 A/B 域名下会被认成两条收藏。`FavouriteIdentityTest` 会把在用源的分类
     * 期望钉死，改动这里时单测会提醒同步。
     */
    private val CMS_MODES = setOf(SourceMode.Lz, SourceMode.Bf, SourceMode.Md)

    fun isCms(mode: SourceMode): Boolean = mode in CMS_MODES

    /** 规范身份；detailUrl 为空返回空串（调用方不得写入空身份） */
    fun canonicalKey(mode: SourceMode, detailUrl: String): String {
        val url = detailUrl.trim()
        if (url.isEmpty()) return ""
        if (isCms(mode)) {
            val ids = cmsVodId(url)
            if (!ids.isNullOrEmpty()) return "${mode.name}:ids:$ids"
            // 解析不到 ids：用去掉域名但保留 query 的地址兜底，避免误合并
            return "${mode.name}:path:${normalizedPathWithQuery(url)}"
        }
        return "${mode.name}:path:${normalizedPath(url)}"
    }

    /** 从 detailUrl 的查询参数里取 ids（苹果CMS 的 vod_id）；非数字/缺失返回 null */
    fun cmsVodId(detailUrl: String): String? {
        val query = queryOf(detailUrl) ?: return null
        query.split('&').forEach { part ->
            val idx = part.indexOf('=')
            if (idx <= 0) return@forEach
            if (part.substring(0, idx).trim() != "ids") return@forEach
            val raw = part.substring(idx + 1)
            val value = runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw).trim()
            if (value.isNotEmpty() && value.all(Char::isDigit)) return value
        }
        return null
    }

    /**
     * 收藏页打开时用的请求地址：CMS 用源 + 编号直接拼规范接口路径（不含域名），
     * 其他源用去掉协议/域名的规范路径。请求时由源层按候选域名重试。
     */
    fun requestTarget(mode: SourceMode, canonicalKey: String, storedDetailUrl: String): String {
        if (isCms(mode)) {
            val id = canonicalKey.substringAfter(":ids:", "")
                .takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
                ?: cmsVodId(storedDetailUrl)
            if (!id.isNullOrEmpty()) return "/api.php/provide/vod/?ac=detail&ids=$id"
        }
        return normalizedPath(storedDetailUrl).ifEmpty { "/" }
    }

    /** 去掉协议/域名/query/fragment 后的规范化路径（以 / 开头、无尾斜杠） */
    fun normalizedPath(url: String): String {
        val noFragment = url.trim().substringBefore('#')
        val noQuery = noFragment.substringBefore('?')
        return normalizeSlashes(stripAuthority(noQuery))
    }

    /** 保留 query 的兜底路径（CMS 解析不到 ids 时避免把同路径不同参数误合并） */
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
