package com.lanlinju.animius.util

import java.io.IOException

/**
 * 采集源多地址全失败时的「主要错误」判定（2.1.1 / 07）。
 *
 * 优先级：风控 > 非 JSON/结构不符/站点改版 > HTTP 5xx > 连接/DNS/超时 > 其他；
 * 同优先级取最后一条。这样 403 不会被后面的超时或结构错误覆盖。
 */
object SourceErrorPriority {

    const val PRIORITY_RISK = 4
    const val PRIORITY_STRUCTURE = 3
    const val PRIORITY_HTTP_5XX = 2
    const val PRIORITY_NETWORK = 1
    const val PRIORITY_OTHER = 0

    private val HTTP_5XX = Regex("""(?i)\bhttp\s*[:：]?\s*5\d\d(?!\d)""")

    private val STRUCTURE_WORDS = listOf(
        "非 json",
        "结构不符",
        "json 解析失败",
        "json 根节点",
        "根节点不是对象",
        "站点改版",
    )

    private val NETWORK_WORDS = listOf(
        "timeout",
        "timed out",
        "超时",
        "connect",
        "连接",
        "unknownhost",
        "dns",
        "reset",
        "socket",
        "unreachable",
        "ssl",
        "握手",
        "network",
        "网络",
        "refused",
        "eof",
    )

    fun priority(error: Throwable?): Int {
        if (error == null) return -1
        val message = (error.message ?: "").lowercase()
        return when {
            SourceRiskSignal.isRiskControlError(error) -> PRIORITY_RISK
            STRUCTURE_WORDS.any { it in message } -> PRIORITY_STRUCTURE
            HTTP_5XX.containsMatchIn(message) -> PRIORITY_HTTP_5XX
            NETWORK_WORDS.any { it in message } || error is IOException -> PRIORITY_NETWORK
            else -> PRIORITY_OTHER
        }
    }

    /** 同优先级取最后一条 */
    fun pick(errors: List<Throwable?>): Throwable? {
        var picked: Throwable? = null
        var best = -1
        for (error in errors) {
            if (error == null) continue
            val p = priority(error)
            if (p >= best) {
                picked = error
                best = p
            }
        }
        return picked
    }
}
