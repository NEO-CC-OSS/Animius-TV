package com.lanlinju.animius.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 「默认播放源」偏好解析（2.1.1 / 08）：自动（默认）/ 指定源，兼容旧 KEY_SOURCE_MODE。
 *
 * 纯函数 [DefaultSourcePreference.resolve]：newValue = 新 key 原值，legacyValue = 旧 key 原值。
 */
class DefaultSourcePreferenceTest {

    @Test
    fun `fresh install is auto`() {
        assertNull(DefaultSourcePreference.resolve(newValue = null, legacyValue = null))
    }

    @Test
    fun `explicit auto wins over the legacy choice`() {
        // 新 key 写过 AUTO → 即使旧 key 还在，也算自动（用户明确选了自动）
        assertNull(DefaultSourcePreference.resolve(newValue = DefaultSourcePreference.AUTO, legacyValue = "Bf"))
    }

    @Test
    fun `new key specified source is used`() {
        assertEquals(SourceMode.Bf, DefaultSourcePreference.resolve(newValue = "Bf", legacyValue = null))
        assertEquals(SourceMode.Lz, DefaultSourcePreference.resolve(newValue = "Lz", legacyValue = "Md"))
    }

    @Test
    fun `new key with unknown or non selectable source falls back to auto`() {
        assertNull(DefaultSourcePreference.resolve(newValue = "Nope", legacyValue = "Bf"))
        assertNull(DefaultSourcePreference.resolve(newValue = "Skr", legacyValue = "Bf"))
        assertNull(DefaultSourcePreference.resolve(newValue = "Agedm", legacyValue = null))
    }

    @Test
    fun `legacy source mode is honoured when the new key was never written`() {
        // 老用户以前在「切换动漫源」里选过 Bf → 升级后仍按指定源 Bf
        assertEquals(SourceMode.Bf, DefaultSourcePreference.resolve(newValue = null, legacyValue = "Bf"))
        // 老用户明确选过 Lz 也算指定源（有 key 才是「设过」）
        assertEquals(SourceMode.Lz, DefaultSourcePreference.resolve(newValue = null, legacyValue = "Lz"))
        assertEquals(
            SourceMode.Silisili,
            DefaultSourcePreference.resolve(newValue = null, legacyValue = "Silisili"),
        )
    }

    @Test
    fun `legacy source that is no longer selectable becomes auto`() {
        listOf("Skr", "Girigiri", "Gugufan", "Jzacg", "Agedm", "bogus").forEach { legacy ->
            assertNull(
                "旧偏好 $legacy 已不可选，应回落到自动",
                DefaultSourcePreference.resolve(newValue = null, legacyValue = legacy),
            )
        }
    }
}
