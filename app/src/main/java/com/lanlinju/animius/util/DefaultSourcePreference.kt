package com.lanlinju.animius.util

import com.lanlinju.animius.application.AnimeApplication

/**
 * 「默认播放源」偏好（2.1.1 / 08）：自动（默认）/ 指定源（Lz / Bf / Md / Silisili）。
 *
 * - 自动（缺省）：**不带用户偏好**——详情选源的 `preferredMode = null`，候选从内置
 *   `FALLBACK_ORDER` 起按「健康度 + 缓存快速路径 + 内置顺序」排（07 的冷却/错峰/缓存逻辑不变）；
 * - 指定源：只把该源在详情选源里排在前面（健康时最前），**其他源仍会试**，不是「只用它/更快」；
 *   不改变首页/周表/搜索内容（那些都来自元数据，与源站无关）。
 *
 * 这是独立偏好，**不是** `Screen.AnimeDetail.mode`（条目所属源，收藏身份 `favouriteKeyFor()` 依赖它），
 * 也不是 `SourceHolder.currentSourceMode`（保留给旧偏好/内部：cookie key、调试、无元数据旧条目回退）。
 *
 * 旧偏好兼容（旧版「切换动漫源」对话框写的是 [KEY_SOURCE_MODE]，只有用户手动选过才有这个键）：
 * - 新 key 有值 → 以新 key 为准（`AUTO` = 自动；不可选/未知的名字 → 自动）；
 * - 新 key 没写过、旧 key 也没 → 自动（没切过源的老用户不能算成「指定 Lz」）；
 * - 新 key 没写过、旧 key 存在且仍是 selectable → 沿用为「指定源」；
 * - 新 key 没写过、旧 key 存在但已不可选（Skr/Girigiri/Gugufan/Jzacg/Agedm）→ 自动。
 */
object DefaultSourcePreference {

    /** 新 key 的「自动」取值：写过它就不再回退旧 key */
    const val AUTO = "AUTO"

    /**
     * 纯函数：把「新 key 原值 + 旧 KEY_SOURCE_MODE 原值」解析成用户指定的播放源。
     * 返回 null = 自动（不带偏好）。
     */
    fun resolve(newValue: String?, legacyValue: String?): SourceMode? {
        if (newValue != null) {
            if (newValue == AUTO) return null
            return SourceMode.entries.firstOrNull { it.name == newValue && it.selectable }
        }
        if (legacyValue == null) return null
        return SourceMode.entries.firstOrNull { it.name == legacyValue && it.selectable }
    }

    /** 当前指定的默认播放源；null = 自动 */
    fun specified(): SourceMode? {
        val prefs = prefs() ?: return null
        val newValue = runCatching { prefs.getString(KEY_DEFAULT_SOURCE_MODE, null) }.getOrNull()
        val legacy = runCatching { prefs.getString(KEY_SOURCE_MODE, null) }.getOrNull()
        return resolve(newValue, legacy)
    }

    /** 写入新 key：null = 自动（写 [AUTO]，从此不再看旧 key）；写失败不影响主流程 */
    fun set(mode: SourceMode?) {
        val prefs = prefs() ?: return
        runCatching {
            prefs.edit().putString(KEY_DEFAULT_SOURCE_MODE, mode?.name ?: AUTO).apply()
        }
    }

    private fun prefs() = runCatching { AnimeApplication.getInstance().preferences }.getOrNull()
}
