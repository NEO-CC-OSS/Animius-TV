package com.lanlinju.animius.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 风控信号判定（P1-3）：403/429 必须认（数字两侧不能是别的数字，URL 里的 `20240312` 不算），
 * 业务性失败（搜索无匹配/超时）永远不算风控。
 */
class SourceRiskSignalTest {

    @Test
    fun `http 403 and 429 are risk control`() {
        assertTrue(SourceRiskSignal.isRiskControl("HTTP 403 Forbidden"))
        assertTrue(SourceRiskSignal.isRiskControl("SilisiliSource：HTTP 403（疑似人机验证/限流）"))
        assertTrue(SourceRiskSignal.isRiskControl("Lz：HTTP 429"))
        assertTrue(SourceRiskSignal.isRiskControl("captcha required"))
        assertTrue(SourceRiskSignal.isRiskControl("challenge"))
    }

    @Test
    fun `digits inside a url or id are not a 403`() {
        assertFalse(SourceRiskSignal.isRiskControl("https://x/20240312/ep1.m3u8 取不到"))
        assertFalse(SourceRiskSignal.isRiskControl("id=14038 不存在"))
        assertFalse(SourceRiskSignal.isRiskControl("HTTP 503"))
    }

    @Test
    fun `business failures are never risk control`() {
        assertFalse(SourceRiskSignal.isRiskControl("搜索无匹配"))
        assertFalse(SourceRiskSignal.isRiskControl("详情无剧集"))
        assertFalse(SourceRiskSignal.isRiskControl("超时"))
        assertFalse(SourceRiskSignal.isRiskControl(null))
        assertFalse(SourceRiskSignal.isRiskControl(""))
    }

    /** 2.1.1 / 07：403/429 只认 HTTP 状态上下文；URL 里独立的 403 数字不算 */
    @Test
    fun `standalone 403 inside a url is not risk control`() {
        assertFalse(SourceRiskSignal.isRiskControl("https://x/403/ep1.m3u8 取不到"))
        assertFalse(SourceRiskSignal.isRiskControl("https://x/429/a.m3u8 取不到"))
        assertFalse(SourceRiskSignal.isRiskControl("Lz：取视频地址失败 https://x/403/1.m3u8"))
    }

    @Test
    fun `http status context 403 and 429 are risk control`() {
        assertTrue(SourceRiskSignal.isRiskControl("Lz：HTTP 403（疑似人机验证/限流）"))
        assertTrue(SourceRiskSignal.isRiskControl("status 429"))
        assertTrue(SourceRiskSignal.isRiskControl("code=403"))
        assertTrue(SourceRiskSignal.isRiskControl("返回（403）"))
    }

    /** 先判风控再判业务词：业务词 + 403 仍是风控（旧口径会被业务词压成非风控） */
    @Test
    fun `risk signal wins over business words`() {
        assertTrue(SourceRiskSignal.isRiskControl("搜索无匹配（HTTP 403）"))
        assertTrue(SourceRiskSignal.isRiskControl("Lz：HTTP 403（疑似人机验证/限流）；超时"))
        assertTrue(SourceRiskSignal.isRiskControl("超时：HTTP 429 Too Many Requests"))
    }

    /** 结构不符 / 站点改版 的文案不再含 403/验证码字样 → 不能被误记成风控 */
    @Test
    fun `structure mismatch is not risk control`() {
        assertFalse(SourceRiskSignal.isRiskControl("Lz：返回非 JSON 或结构不符（疑似站点改版）"))
        assertFalse(SourceRiskSignal.isRiskControl("Lz：返回非 JSON（疑似站点改版）"))
        assertFalse(SourceRiskSignal.isRiskControl("Bf：JSON 解析失败（Unexpected token）"))
    }

    @Test
    fun `structured risk flag is used for exceptions`() {
        val flagged = object : Exception("返回非 JSON 或结构不符（疑似站点改版）"), RiskControlFlag {
            override val riskControl: Boolean = true
        }
        assertTrue(SourceRiskSignal.isRiskControlError(flagged))
        val plain = IllegalStateException("Lz：返回非 JSON 或结构不符（疑似站点改版）")
        assertFalse(SourceRiskSignal.isRiskControlError(plain))
        val wrapped = IllegalStateException("外层", flagged)
        assertTrue(SourceRiskSignal.isRiskControlError(wrapped))
    }
}
