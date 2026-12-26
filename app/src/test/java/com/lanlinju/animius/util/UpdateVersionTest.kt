package com.lanlinju.animius.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateVersionTest {

    @Test
    fun newerTvVersionIsDetected() {
        assertTrue(isNewerTvVersion("v1.3.5-tv.5", "1.3.5-tv.4"))
        assertTrue(isNewerTvVersion("v1.3.5-tv.10", "1.3.5-tv.9"))
        assertTrue(isNewerTvVersion("v1.3.6-tv.1", "1.3.5-tv.9"))
        assertTrue(isNewerTvVersion("v1.3.10-tv.1", "1.3.9-tv.9"))
    }

    @Test
    fun sameOrOlderVersionDoesNotPrompt() {
        assertFalse(isNewerTvVersion("v1.3.5-tv.4", "1.3.5-tv.4"))
        assertFalse(isNewerTvVersion("v1.3.5-tv.3", "1.3.5-tv.4"))
        assertFalse(isNewerTvVersion("v1.3.5-tv.1", "1.3.5-tv.4"))
        // 上游同基础版本没有 -tv 后缀：不提示（签名不同，装了也覆盖不了）
        assertFalse(isNewerTvVersion("v1.3.5", "1.3.5-tv.4"))
    }

    @Test
    fun plainSemverIsAcceptedAfterTvScheme() {
        // 2026-12-13 起版本号放宽：2.1.0 这类普通版本也能被更新检查识别
        assertTrue(isNewerTvVersion("v2.1.0", "2.0.0-tv.2"))
        assertTrue(isNewerTvVersion("2.1.0", "2.0.0-tv.2"))
        assertTrue(isNewerTvVersion("v2.1.1", "2.1.0"))
        assertFalse(isNewerTvVersion("v2.1.0", "2.1.0"))
        assertFalse(isNewerTvVersion("v2.0.9", "2.1.0"))
    }

    @Test
    fun malformedTagsAreIgnored() {
        assertFalse(isNewerTvVersion("", "1.3.5-tv.4"))
        assertFalse(isNewerTvVersion("v1.3.5-tv.x", "1.3.5-tv.4"))
        assertFalse(isNewerTvVersion("v1.3.5-tv.5", ""))
    }

    @Test
    fun autoCheckIntervalIsThreeDays() {
        val now = 10L * 24 * 3600 * 1000
        assertTrue(shouldAutoCheckUpdate(now, 0L))
        assertTrue(shouldAutoCheckUpdate(now, now - 3L * 24 * 3600 * 1000))
        assertFalse(shouldAutoCheckUpdate(now, now - 2L * 24 * 3600 * 1000))
        assertFalse(shouldAutoCheckUpdate(now, now))
    }
}
