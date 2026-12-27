package com.lanlinju.animius.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 动漫源域名保存规则（2.1.1 / 08）：空白 = 恢复默认；否则 trim 后写入，末尾斜杠去掉
 * （Silisili 等源用 "$baseUrl/..." 拼接，带尾斜杠会拼出 `//`）；只写 scheme 视为无效。
 */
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
        assertEquals("https://b.example.com", SourceDomainSetting.normalize("https://b.example.com/"))
    }

    @Test
    fun `trailing slashes are removed so url concatenation does not double slash`() {
        assertEquals("https://c.example.com", SourceDomainSetting.normalize("https://c.example.com///"))
        assertEquals("https://d.example.com/path", SourceDomainSetting.normalize("https://d.example.com/path/"))
    }

    @Test
    fun `scheme only input is treated as invalid`() {
        assertNull(SourceDomainSetting.normalize("https://"))
        assertNull(SourceDomainSetting.normalize("http:///"))
    }
}
