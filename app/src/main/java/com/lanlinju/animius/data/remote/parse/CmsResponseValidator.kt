package com.lanlinju.animius.data.remote.parse

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * 采集源域名成功判定（2.1.1 / 06）：不能只看响应以 `{` 开头。
 *
 * - 搜索：必须是 JSON 对象且含 `list` 数组；**空 list 是合法无匹配**，不算域名故障；
 * - 详情：必须是 JSON 对象且 `list` 非空、第一条是带非空 `vod_name` 的对象；
 *   空 list / 错误 JSON / 缺标题视为该域名失败，继续试下一个候选。
 */
internal object CmsResponseValidator {

    private val JSON = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun isSearchResponse(body: String): Boolean {
        val root = parseRoot(body) ?: return false
        return root["list"] is JsonArray
    }

    fun isDetailResponse(body: String): Boolean {
        val root = parseRoot(body) ?: return false
        val list = root["list"] as? JsonArray ?: return false
        val first = list.firstOrNull() as? JsonObject ?: return false
        val title = (first["vod_name"] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
        return title.isNotEmpty()
    }

    private fun parseRoot(body: String): JsonObject? {
        val trimmed = body.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        if (!trimmed.startsWith("{")) return null
        return runCatching { JSON.parseToJsonElement(trimmed) as? JsonObject }.getOrNull()
    }
}
