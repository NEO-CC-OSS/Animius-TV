package com.lanlinju.animius.util

import java.io.IOException
import java.net.SocketTimeoutException
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 失败分类与「主要错误」优先级（2.1.1 / 07）。
 */
class SourceFailureKindTest {

    private class Flagged(override val riskControl: Boolean, message: String) :
        Exception(message), RiskControlFlag

    @Test
    fun `business failures are not cooled down`() {
        assertEquals(
            SourceFailureKind.BUSINESS,
            SourceFailureKind.classify("搜索无匹配"),
        )
        assertEquals(SourceFailureKind.BUSINESS, SourceFailureKind.classify("详情无剧集"))
        assertEquals(SourceFailureKind.BUSINESS, SourceFailureKind.classify("没有第2集"))
        assertEquals(SourceFailureKind.BUSINESS, SourceFailureKind.classify("标题为空"))
        assertEquals(SourceFailureKind.BUSINESS, SourceFailureKind.classify("没有匹配条目"))
    }

    @Test
    fun `network timeouts and structure failures are normal failures`() {
        assertEquals(SourceFailureKind.NORMAL, SourceFailureKind.classify("超时"))
        assertEquals(
            SourceFailureKind.NORMAL,
            SourceFailureKind.classify("Lz：返回非 JSON 或结构不符（疑似站点改版）"),
        )
        assertEquals(SourceFailureKind.NORMAL, SourceFailureKind.classify("Lz：HTTP 500"))
        assertEquals(SourceFailureKind.NORMAL, SourceFailureKind.classify("缓存详情失效"))
        assertEquals(SourceFailureKind.NORMAL, SourceFailureKind.classify("连接失败"))
    }

    @Test
    fun `risk signals win over business words`() {
        assertEquals(SourceFailureKind.RISK, SourceFailureKind.classify("Lz：HTTP 403（疑似人机验证/限流）"))
        assertEquals(SourceFailureKind.RISK, SourceFailureKind.classify("搜索无匹配（HTTP 403）"))
        assertEquals(SourceFailureKind.RISK, SourceFailureKind.classify("HTTP 403 Forbidden；超时"))
    }

    @Test
    fun `budget exhaustion is not recorded`() {
        assertEquals(SourceFailureKind.NONE, SourceFailureKind.classify("总预算耗尽"))
    }

    @Test
    fun `structured risk flag beats text classification`() {
        // 文本看起来是普通失败（结构不符），但源层已用结构化标志说是风控 → 听结构化标志
        assertEquals(
            SourceFailureKind.RISK,
            SourceFailureKind.classify(Flagged(riskControl = true, message = "返回非 JSON 或结构不符（疑似站点改版）")),
        )
        // 结构化标志 false 时不能仅凭文本里的「403」误判风控（URL 中的数字）
        assertEquals(
            SourceFailureKind.NORMAL,
            SourceFailureKind.classify(Flagged(riskControl = false, message = "https://x/403/ep1.m3u8 取不到")),
        )
    }

    @Test
    fun `error classification for exceptions`() {
        assertEquals(SourceFailureKind.NORMAL, SourceFailureKind.classify(SocketTimeoutException("connect timed out")))
        assertEquals(SourceFailureKind.NORMAL, SourceFailureKind.classify(IOException("Connection reset")))
        assertEquals(SourceFailureKind.RISK, SourceFailureKind.classify(IllegalStateException("HTTP 429")))
    }
}

class SourceErrorPriorityTest {

    private class Flagged(override val riskControl: Boolean, message: String) :
        Exception(message), RiskControlFlag

    @Test
    fun `risk beats structure http5xx network and other`() {
        val risk = IllegalStateException("Lz：HTTP 403（疑似人机验证/限流）")
        val structure = IllegalStateException("Lz：返回非 JSON 或结构不符（疑似站点改版）")
        val http5xx = IllegalStateException("Lz：HTTP 500")
        val timeout = java.net.SocketTimeoutException("connect timed out")
        val other = IllegalStateException("奇怪错误")

        assertEquals(SourceErrorPriority.PRIORITY_RISK, SourceErrorPriority.priority(risk))
        assertEquals(SourceErrorPriority.PRIORITY_STRUCTURE, SourceErrorPriority.priority(structure))
        assertEquals(SourceErrorPriority.PRIORITY_HTTP_5XX, SourceErrorPriority.priority(http5xx))
        assertEquals(SourceErrorPriority.PRIORITY_NETWORK, SourceErrorPriority.priority(timeout))
        assertEquals(SourceErrorPriority.PRIORITY_OTHER, SourceErrorPriority.priority(other))
    }

    @Test
    fun `403 is not overridden by a later timeout or structure error`() {
        val risk = IllegalStateException("Lz：HTTP 403（疑似人机验证/限流）")
        val timeout = java.net.SocketTimeoutException("connect timed out")
        val structure = IllegalStateException("Lz：返回非 JSON 或结构不符（疑似站点改版）")
        val picked = SourceErrorPriority.pick(listOf(risk, timeout, structure))
        assertEquals(risk, picked)
    }

    @Test
    fun `same priority keeps the last one`() {
        val first = IllegalStateException("Lz：HTTP 500")
        val second = IllegalStateException("Bf：HTTP 502")
        assertEquals(second, SourceErrorPriority.pick(listOf(first, second)))
    }

    @Test
    fun `structured risk flag is respected`() {
        val flagged = Flagged(riskControl = true, message = "返回非 JSON 或结构不符（疑似站点改版）")
        assertEquals(SourceErrorPriority.PRIORITY_RISK, SourceErrorPriority.priority(flagged))
    }

    @Test
    fun `network error is also detected by exception type`() {
        assertEquals(
            SourceErrorPriority.PRIORITY_NETWORK,
            SourceErrorPriority.priority(java.io.IOException("boom")),
        )
    }
}
