package com.lanlinju.animius.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 动漫源域名保存规则（2.1.1 / 08）：空白 = 恢复默认；否则原样（trim 后）写入。 */
class SourceDomainSettingTest {

    @Test
    fun `blank input means restore default`() {
        assertNull(SourceDomainSetting.normalize(""))
        assertNull(SourceDomainSetting.normalize("   "))
        assertNull(SourceDomainSetting.normalize("\n\t"))
    }

    @Test
    fun `domain is trimmed and kept as typed`() {
        assertEquals("https://a.example.com", SourceDomainSetting.normalize("  https://a.example.com  "))
        assertEquals("https://b.example.com/", SourceDomainSetting.normalize("https://b.example.com/"))
    }
}
