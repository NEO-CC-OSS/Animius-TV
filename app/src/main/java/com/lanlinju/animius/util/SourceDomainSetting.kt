package com.lanlinju.animius.util

import android.content.Context
import androidx.core.content.edit
import com.lanlinju.animius.data.remote.parse.AnimeSource

/**
 * 「动漫源域名」设置（2.1.1 / 08）：从「默认设置 → 动漫源域名」进入，先选源再改域名。
 *
 * - 按**所选源**的 [AnimeSource.KEY_SOURCE_DOMAIN]（类名 + "Domain"）读写，不依赖被移除的切源入口，
 *   也不依赖 `SourceHolder.currentSource`；
 * - 空白 = 恢复默认（删掉偏好、`baseUrl` 回到 [AnimeSource.DEFAULT_DOMAIN]）；
 * - 保存时同步更新该源实例的 `baseUrl`：CMS 源每次请求读 prefs（立即生效），但
 *   `SilisiliSource.baseUrl` 只在对象初始化时读一次，只写 prefs 要重启才生效；
 * - 不影响自动选源逻辑：候选域名仍全部尝试（用户自定义域名只是「首选」之一）。
 */
object SourceDomainSetting {

    /**
     * 纯函数：要写入的域名；空白 → null（恢复默认）。
     *
     * 去掉首尾空白与**末尾斜杠**（Silisili 等源用 `"$baseUrl/..."` 拼接，带尾斜杠会拼出 `//`）；
     * 只写了 scheme（如 `https://`）视为无效 → null。
     */
    fun normalize(input: String): String? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null
        val domain = trimmed.trimEnd('/')
        if (domain.isBlank() || domain.endsWith(":")) return null
        return domain
    }

    /** 该源当前保存的自定义域名；没设过返回空串 */
    fun current(context: Context, source: AnimeSource): String =
        context.preferences.getString(source.KEY_SOURCE_DOMAIN, null).orEmpty()

    /** 保存：写偏好 + 同步实例 baseUrl（空白 = 恢复默认） */
    fun save(context: Context, source: AnimeSource, input: String) {
        val domain = normalize(input)
        if (domain == null) {
            context.preferences.edit { remove(source.KEY_SOURCE_DOMAIN) }
            source.baseUrl = source.DEFAULT_DOMAIN
        } else {
            context.preferences.edit { putString(source.KEY_SOURCE_DOMAIN, domain) }
            source.baseUrl = domain
        }
    }
}
