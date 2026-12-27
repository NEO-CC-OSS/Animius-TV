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
    fun `clear forgets domain`() {
        val memory = CmsDomainMemory(ttlMs = 300_000L, now = { 1_000L })
        memory.remember("https://b.example.com")
        memory.clear()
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
}
