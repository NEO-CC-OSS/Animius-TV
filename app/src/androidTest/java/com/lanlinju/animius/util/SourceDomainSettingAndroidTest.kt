package com.lanlinju.animius.util

import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 「动漫源域名」保存（2.1.1 / 08，真机/模拟器上的 SharedPreferences）：
 * - 按所选源的 KEY_SOURCE_DOMAIN 写入；
 * - **Silisili 保存后立即生效**：同步更新实例 baseUrl（它只在对象初始化时读一次偏好）；
 * - 另一个源的域名不受影响；
 * - 留空保存 = 恢复默认域名。
 */
@RunWith(AndroidJUnit4::class)
class SourceDomainSettingAndroidTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun savingDomainAppliesImmediatelyAndBlankRestoresDefault() {
        val silisili = SourceHolder.getSource(SourceMode.Silisili)
        val lz = SourceHolder.getSource(SourceMode.Lz)
        val originalBaseUrl = silisili.baseUrl
        val originalSilisiliDomain = context.preferences.getString(silisili.KEY_SOURCE_DOMAIN, null)
        val originalLzDomain = context.preferences.getString(lz.KEY_SOURCE_DOMAIN, null)
        try {
            SourceDomainSetting.save(context, silisili, "  https://my.silisili.example  ")
            assertEquals(
                "https://my.silisili.example",
                context.preferences.getString(silisili.KEY_SOURCE_DOMAIN, null),
            )
            assertEquals("保存后 Silisili 实例 baseUrl 立即生效", "https://my.silisili.example", silisili.baseUrl)
            // 另一个源的域名不受影响
            assertEquals(
                "改 Silisili 不该动 Lz 的域名",
                originalLzDomain,
                context.preferences.getString(lz.KEY_SOURCE_DOMAIN, null),
            )

            // 留空保存 = 恢复默认
            SourceDomainSetting.save(context, silisili, "   ")
            assertNull(context.preferences.getString(silisili.KEY_SOURCE_DOMAIN, null))
            assertEquals(silisili.DEFAULT_DOMAIN, silisili.baseUrl)

            // 按源读写：Lz 的 key 与 Silisili 的不同
            assertEquals("LzSourceDomain", lz.KEY_SOURCE_DOMAIN)
            assertEquals("SilisiliSourceDomain", silisili.KEY_SOURCE_DOMAIN)
        } finally {
            if (originalSilisiliDomain == null) {
                context.preferences.edit { remove(silisili.KEY_SOURCE_DOMAIN) }
            } else {
                context.preferences.edit { putString(silisili.KEY_SOURCE_DOMAIN, originalSilisiliDomain) }
            }
            silisili.baseUrl = originalBaseUrl
        }
    }
}
