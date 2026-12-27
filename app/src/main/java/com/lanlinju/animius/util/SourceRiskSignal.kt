package com.lanlinju.animius.util

/**
 * 源站「风控」信号判定（纯函数，便于 JVM 单测）。
 *
 * 只有 403/429/验证码/人机验证这类**站点主动拒绝**才算风控；「搜索无匹配」「详情无剧集」
 * 这类业务性失败（`NoMatchingSource`）不算。
 *
 * 2.1.1 / 07 改动：
 * - 403/429 只认 HTTP 状态上下文（`HTTP 403` / `status 403` / `code 403` / `（403）`）或结构化
 *   [RiskControlFlag] 标志，**不再**对任意文本里的独立数字 403/429 匹配（URL 里的 `/403/` 不误判）；
 * - **先判风控、再判业务词**：`搜索无匹配（HTTP 403）` 仍算风控（旧口径会被业务词压成非风控）；
 * - `结构不符/站点改版` 文案里不再含「403/验证码」字样，不再误记风控。
 */
object SourceRiskSignal {

    /** HTTP 状态上下文里的 403/429（URL 里的独立数字不算） */
    private val HTTP_RISK_PATTERNS = listOf(
        Regex("""(?i)\bhttp\s*[:：]?\s*(403|429)(?!\d)"""),
        Regex("""(?i)\b(?:status|code)\s*[:=：]?\s*(403|429)(?!\d)"""),
        Regex("""[(（]\s*(403|429)\s*[)）]"""),
    )

    /** 风控类失败的关键字（小写比较）；命中任一即视为风控 */
    private val KEYWORDS = listOf(
        "forbidden",
        "too many requests",
        "验证码",
        "人机验证",
        "captcha",
        "challenge",
    )

    /** 文本兜底：先判风控，再排除业务词 */
    fun isRiskControl(reason: String?): Boolean {
        val text = reason?.trim()?.lowercase().orEmpty()
        if (text.isEmpty()) return false
        if (HTTP_RISK_PATTERNS.any { it.containsMatchIn(text) }) return true
        if (KEYWORDS.any { it in text }) return true
        return false
    }

    /** 异常判定：结构化 [RiskControlFlag] 标志优先（含 cause 链），文本兜底 */
    fun isRiskControlError(error: Throwable?): Boolean {
        var current: Throwable? = error
        var depth = 0
        while (current != null && depth < 5) {
            (current as? RiskControlFlag)?.let { return it.riskControl }
            current = current.cause
            depth++
        }
        return isRiskControl(error?.message)
    }
}
