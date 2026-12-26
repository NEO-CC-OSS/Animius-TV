package com.lanlinju.animius.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateTimeoutTest {

    @Test
    fun `direct channel keeps short connect timeout`() {
        assertEquals(6_000L, updateConnectTimeoutMs(0))
        assertEquals(10_000L, UPDATE_DIRECT_SOCKET_TIMEOUT_MS)
        assertTrue(updateConnectTimeoutMs(0) <= 10_000L)
    }

    @Test
    fun `mirror channels connect timeout is capped at ten seconds`() {
        assertEquals(10_000L, updateConnectTimeoutMs(1))
        assertEquals(10_000L, updateConnectTimeoutMs(2))
        assertTrue(updateConnectTimeoutMs(1) <= 10_000L)
        assertTrue(updateConnectTimeoutMs(2) <= 10_000L)
    }
}
