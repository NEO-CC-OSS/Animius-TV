package com.lanlinju.animius.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 详情选源源级健康记忆（2.1.1 / 07）：风控 2 小时 / 普通失败 10 分钟 / 快速路径跳过 10 分钟，
 * 成功清除；延迟 0 / 1.5 s / 3 s；排序：健康 → 普通冷却 → 风控（当前源健康时排最前）。
 */
class SourceHealthStoreTest {

    private val t0 = 1_000_000L

    @Test
    fun `healthy source has no delay`() {
        val store = SourceHealthStore(SourceSchedule(), { t0 })
        assertEquals(SourceHealth.HEALTHY, store.health(SourceMode.Lz))
        assertEquals(0L, store.delayMs(SourceMode.Lz))
        assertFalse(store.isFastPathSkipped(SourceMode.Lz))
    }

    @Test
    fun `normal failure cools down for ten minutes with a one and a half second delay`() {
        var now = t0
        val store = SourceHealthStore(SourceSchedule(), { now })
        store.markNormalFailure(SourceMode.Bf)
        assertEquals(SourceHealth.NORMAL_COOLDOWN, store.health(SourceMode.Bf))
        assertEquals(1_500L, store.delayMs(SourceMode.Bf))
        now = t0 + 10 * 60 * 1000L - 1
        assertEquals(SourceHealth.NORMAL_COOLDOWN, store.health(SourceMode.Bf))
        now = t0 + 10 * 60 * 1000L
        assertEquals(SourceHealth.HEALTHY, store.health(SourceMode.Bf))
    }

    @Test
    fun `risk control cools down for two hours with a three second delay`() {
        var now = t0
        val store = SourceHealthStore(SourceSchedule(), { now })
        store.markRisk(SourceMode.Lz)
        assertEquals(SourceHealth.RISK, store.health(SourceMode.Lz))
        assertEquals(3_000L, store.delayMs(SourceMode.Lz))
        now = t0 + 2 * 60 * 60 * 1000L - 1
        assertEquals(SourceHealth.RISK, store.health(SourceMode.Lz))
        now = t0 + 2 * 60 * 60 * 1000L
        assertEquals(SourceHealth.HEALTHY, store.health(SourceMode.Lz))
    }

    @Test
    fun `risk wins over a normal cooldown when both exist`() {
        val store = SourceHealthStore(SourceSchedule(), { t0 })
        store.markNormalFailure(SourceMode.Lz)
        store.markRisk(SourceMode.Lz)
        assertEquals(SourceHealth.RISK, store.health(SourceMode.Lz))
    }

    @Test
    fun `fast path skip lasts ten minutes`() {
        var now = t0
        val store = SourceHealthStore(SourceSchedule(), { now })
        store.markFastPathFailure(SourceMode.Silisili)
        assertTrue(store.isFastPathSkipped(SourceMode.Silisili))
        now = t0 + 10 * 60 * 1000L - 1
        assertTrue(store.isFastPathSkipped(SourceMode.Silisili))
        now = t0 + 10 * 60 * 1000L
        assertFalse(store.isFastPathSkipped(SourceMode.Silisili))
    }

    @Test
    fun `success clears risk normal cooldown and fast path skip`() {
        val store = SourceHealthStore(SourceSchedule(), { t0 })
        store.markRisk(SourceMode.Lz)
        store.markFastPathFailure(SourceMode.Lz)
        store.markNormalFailure(SourceMode.Lz)
        store.clear(SourceMode.Lz)
        assertEquals(SourceHealth.HEALTHY, store.health(SourceMode.Lz))
        assertFalse(store.isFastPathSkipped(SourceMode.Lz))
    }

    @Test
    fun `memory of one source does not leak to another`() {
        val store = SourceHealthStore(SourceSchedule(), { t0 })
        store.markRisk(SourceMode.Lz)
        assertEquals(SourceHealth.HEALTHY, store.health(SourceMode.Bf))
        assertEquals(SourceHealth.HEALTHY, store.health(SourceMode.Md))
        assertEquals(SourceHealth.HEALTHY, store.health(SourceMode.Silisili))
    }

    @Test
    fun `order puts healthy first normal middle risk last and keeps current first when healthy`() {
        val all = listOf(SourceMode.Lz, SourceMode.Bf, SourceMode.Md, SourceMode.Silisili)
        val health = mapOf(
            SourceMode.Lz to SourceHealth.RISK,
            SourceMode.Bf to SourceHealth.NORMAL_COOLDOWN,
            SourceMode.Md to SourceHealth.HEALTHY,
            SourceMode.Silisili to SourceHealth.HEALTHY,
        )
        val ordered = SourceHealthOrder.order(all, { health.getValue(it) }, current = SourceMode.Lz)
        // 当前源 Lz 在风控里 → 不当首选、排最后；健康源在前（保持原顺序）→ 普通 → 风控
        assertEquals(listOf(SourceMode.Md, SourceMode.Silisili, SourceMode.Bf, SourceMode.Lz), ordered)
    }

    @Test
    fun `current source stays first when healthy`() {
        val all = listOf(SourceMode.Lz, SourceMode.Bf, SourceMode.Md, SourceMode.Silisili)
        val health = mapOf(
            SourceMode.Lz to SourceHealth.HEALTHY,
            SourceMode.Bf to SourceHealth.HEALTHY,
            SourceMode.Md to SourceHealth.HEALTHY,
            SourceMode.Silisili to SourceHealth.NORMAL_COOLDOWN,
        )
        val ordered = SourceHealthOrder.order(all, { health.getValue(it) }, current = SourceMode.Md)
        assertEquals(listOf(SourceMode.Md, SourceMode.Lz, SourceMode.Bf, SourceMode.Silisili), ordered)
    }
}
