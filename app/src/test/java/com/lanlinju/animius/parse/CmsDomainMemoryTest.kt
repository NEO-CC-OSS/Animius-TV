package com.lanlinju.animius.parse

import com.lanlinju.animius.data.remote.parse.CmsDomainMemory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 上次成功域名只是短期提示（2.1.1 / 06）：过期重轮、失败立即降级/清除。
 */
class CmsDomainMemoryTest {

    @Test
    fun `remembered domain is preferred within ttl`() {
        var now = 1_000L
        val memory = CmsDomainMemory(ttlMs = 300_000L, now = { now })
        memory.remember("https://b.example.com/")
        assertEquals("https://b.example.com", memory.preferred())
        now += 299_999L
        assertEquals("https://b.example.com", memory.preferred())
    }

    @Test
    fun `expired domain is cleared and no longer preferred`() {
        var now = 1_000L
        val memory = CmsDomainMemory(ttlMs = 300_000L, now = { now })
        memory.remember("https://b.example.com")
        now += 300_000L
        assertNull(memory.preferred())
        // 过期清除后仍为 null，不会自己复活
        assertNull(memory.preferred())
    }

    @Test
    fun `invalidateIf clears matching domain only`() {
        val memory = CmsDomainMemory(ttlMs = 300_000L, now = { 1_000L })
        memory.remember("https://b.example.com")
        memory.invalidateIf("https://other.example.com")
        assertEquals("https://b.example.com", memory.preferred())
        memory.invalidateIf("https://b.example.com")
        assertNull(memory.preferred())
    }

    @Test
    fun `clearPreferred forgets domain`() {
        val memory = CmsDomainMemory(ttlMs = 300_000L, now = { 1_000L })
        memory.remember("https://b.example.com")
        memory.clearPreferred()
        assertNull(memory.preferred())
    }

    @Test
    fun `clock going backwards treats entry as expired`() {
        var now = 10_000L
        val memory = CmsDomainMemory(ttlMs = 300_000L, now = { now })
        memory.remember("https://b.example.com")
        now = 1_000L
        assertNull(memory.preferred())
    }

    // ---------------------------------------------------------------- 2.1.1 / 07 地址级冷却

    @Test
    fun `normal address failure cools down for two minutes with a one and a half second delay`() {
        var now = 1_000L
        val memory = CmsDomainMemory(ttlMs = 300_000L, now = { now })
        memory.markFailure("https://a.example.com", risk = false)
        assertEquals(
            CmsDomainMemory.AddressHealth.NORMAL_COOLDOWN,
            memory.healthOf("https://a.example.com"),
        )
        assertEquals(1_500L, memory.delayMs("https://a.example.com"))
        now += 2 * 60 * 1000L - 1
        assertEquals(
            CmsDomainMemory.AddressHealth.NORMAL_COOLDOWN,
            memory.healthOf("https://a.example.com"),
        )
        now += 1
        assertEquals(CmsDomainMemory.AddressHealth.HEALTHY, memory.healthOf("https://a.example.com"))
        assertEquals(0L, memory.delayMs("https://a.example.com"))
    }

    @Test
    fun `risk address failure cools down for ten minutes with a three second delay`() {
        var now = 1_000L
        val memory = CmsDomainMemory(ttlMs = 300_000L, now = { now })
        memory.markFailure("https://a.example.com", risk = true)
        assertEquals(CmsDomainMemory.AddressHealth.RISK, memory.healthOf("https://a.example.com"))
        assertEquals(3_000L, memory.delayMs("https://a.example.com"))
        now += 10 * 60 * 1000L - 1
        assertEquals(CmsDomainMemory.AddressHealth.RISK, memory.healthOf("https://a.example.com"))
        now += 1
        assertEquals(CmsDomainMemory.AddressHealth.HEALTHY, memory.healthOf("https://a.example.com"))
    }

    @Test
    fun `a failing address only affects itself`() {
        val memory = CmsDomainMemory(ttlMs = 300_000L, now = { 1_000L })
        memory.markFailure("https://a.example.com", risk = true)
        assertEquals(CmsDomainMemory.AddressHealth.HEALTHY, memory.healthOf("https://b.example.com"))
        assertEquals(0L, memory.delayMs("https://b.example.com"))
    }

    @Test
    fun `order puts healthy addresses first then normal cooldown then risk`() {
        val memory = CmsDomainMemory(ttlMs = 300_000L, now = { 1_000L })
        memory.markFailure("https://a.example.com", risk = true)
        memory.markFailure("https://b.example.com", risk = false)
        val ordered = memory.orderCandidates(
            listOf("https://a.example.com", "https://b.example.com", "https://c.example.com"),
        )
        assertEquals(
            listOf("https://c.example.com", "https://b.example.com", "https://a.example.com"),
            ordered,
        )
    }

    @Test
    fun `success clears the address failure and all candidates are kept`() {
        val memory = CmsDomainMemory(ttlMs = 300_000L, now = { 1_000L })
        memory.markFailure("https://a.example.com", risk = true)
        memory.remember("https://a.example.com")
        assertEquals(CmsDomainMemory.AddressHealth.HEALTHY, memory.healthOf("https://a.example.com"))
        // 仍全试不剔除
        assertEquals(
            listOf("https://a.example.com", "https://b.example.com"),
            memory.orderCandidates(listOf("https://a.example.com", "https://b.example.com")),
        )
    }

    // ------------------------------------------- 2.1.1 / 07 QA 复审 P1：清提示不能连地址冷却一起清

    @Test
    fun `invalidating the preferred address keeps its risk cooldown`() {
        val memory = CmsDomainMemory(ttlMs = 300_000L, now = { 1_000L })
        memory.remember("https://a.example.com")
        memory.markFailure("https://a.example.com", risk = true)
        memory.invalidateIf("https://a.example.com")

        assertNull(memory.preferred())
        assertEquals(CmsDomainMemory.AddressHealth.RISK, memory.healthOf("https://a.example.com"))
        assertEquals(3_000L, memory.delayMs("https://a.example.com"))
        // 下次请求该地址排在健康地址之后（最后），但仍在候选里
        assertEquals(
            listOf("https://b.example.com", "https://a.example.com"),
            memory.orderCandidates(listOf("https://a.example.com", "https://b.example.com")),
        )
    }

    @Test
    fun `address failure callback records cooldown and only drops the preferred hint`() {
        val memory = CmsDomainMemory(ttlMs = 300_000L, now = { 1_000L })
        memory.remember("https://a.example.com")
        // CmsSource.onDomainFailure 走的就是这个方法：先记地址冷却，再清提示
        memory.onAddressFailure("https://a.example.com", risk = true)

        assertNull(memory.preferred())
        assertEquals(CmsDomainMemory.AddressHealth.RISK, memory.healthOf("https://a.example.com"))
        assertEquals(3_000L, memory.delayMs("https://a.example.com"))
        assertEquals(
            listOf("https://b.example.com", "https://a.example.com"),
            memory.orderCandidates(listOf("https://a.example.com", "https://b.example.com")),
        )
    }

    @Test
    fun `normal address failure callback keeps its normal cooldown`() {
        val memory = CmsDomainMemory(ttlMs = 300_000L, now = { 1_000L })
        memory.remember("https://a.example.com")
        memory.onAddressFailure("https://a.example.com", risk = false)

        assertNull(memory.preferred())
        assertEquals(
            CmsDomainMemory.AddressHealth.NORMAL_COOLDOWN,
            memory.healthOf("https://a.example.com"),
        )
        assertEquals(1_500L, memory.delayMs("https://a.example.com"))
    }

    @Test
    fun `expiring the preferred hint keeps address cooldowns`() {
        var now = 1_000L
        val memory = CmsDomainMemory(
            ttlMs = 300_000L,
            now = { now },
            normalCooldownMs = 1_000_000L,
        )
        memory.remember("https://a.example.com")
        memory.markFailure("https://b.example.com", risk = false)
        now += 300_000L
        assertNull(memory.preferred())
        assertEquals(
            CmsDomainMemory.AddressHealth.NORMAL_COOLDOWN,
            memory.healthOf("https://b.example.com"),
        )
    }
}
