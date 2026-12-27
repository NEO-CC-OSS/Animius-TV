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
 * 「默认播放源」偏好的真机写读往返（2.1.1 / 08）：
 * - 新用户（两个 key 都没有）→ 自动；
 * - `set(Bf)` → `specified()` 读回 Bf；`set(null)` 写 AUTO → 自动；
 * - 新 key 没写过时回退旧 `KEY_SOURCE_MODE`（老用户兼容），写了 AUTO 后不再看旧 key。
 *
 * 测试结束还原设备原有偏好。
 */
@RunWith(AndroidJUnit4::class)
class DefaultSourcePreferenceAndroidTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun setAndSpecifiedRoundTripWithLegacyFallback() {
        val prefs = context.preferences
        val originalNew = prefs.getString(KEY_DEFAULT_SOURCE_MODE, null)
        val originalLegacy = prefs.getString(KEY_SOURCE_MODE, null)
        try {
            // 新用户：两个 key 都没有 → 自动
            prefs.edit {
                remove(KEY_DEFAULT_SOURCE_MODE)
                remove(KEY_SOURCE_MODE)
            }
            assertNull(DefaultSourcePreference.specified())

            // set → specified 往返
            DefaultSourcePreference.set(SourceMode.Bf)
            assertEquals(SourceMode.Bf, DefaultSourcePreference.specified())
            assertEquals("Bf", prefs.getString(KEY_DEFAULT_SOURCE_MODE, null))

            // 选「自动」：写 AUTO，读回 null
            DefaultSourcePreference.set(null)
            assertNull(DefaultSourcePreference.specified())
            assertEquals(DefaultSourcePreference.AUTO, prefs.getString(KEY_DEFAULT_SOURCE_MODE, null))

            // 老用户兼容：新 key 没写过、旧 key = Bf → 指定 Bf
            prefs.edit {
                remove(KEY_DEFAULT_SOURCE_MODE)
                putString(KEY_SOURCE_MODE, "Bf")
            }
            assertEquals(SourceMode.Bf, DefaultSourcePreference.specified())

            // 新 key 写了 AUTO → 优先于旧 key，回到自动
            DefaultSourcePreference.set(null)
            assertNull(DefaultSourcePreference.specified())

            // 旧 key 是不可选的老源 → 自动
            prefs.edit {
                remove(KEY_DEFAULT_SOURCE_MODE)
                putString(KEY_SOURCE_MODE, "Skr")
            }
            assertNull(DefaultSourcePreference.specified())
        } finally {
            prefs.edit {
                if (originalNew == null) remove(KEY_DEFAULT_SOURCE_MODE) else putString(KEY_DEFAULT_SOURCE_MODE, originalNew)
                if (originalLegacy == null) remove(KEY_SOURCE_MODE) else putString(KEY_SOURCE_MODE, originalLegacy)
            }
        }
    }
}
