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
}
