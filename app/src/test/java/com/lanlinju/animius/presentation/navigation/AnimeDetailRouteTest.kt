package com.lanlinju.animius.presentation.navigation

import com.lanlinju.animius.util.SourceMode
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * `Screen.AnimeDetail` 路由（2.1.1 / 09 QA P1）：收藏页打开「有元数据 id 的收藏」时
 * 通过 `restrictSource` 把收藏的原源带进详情页（只在该源内解析，不跨源兜底）。
 * 这里验证新增字段能随导航路由序列化往返（Compose Navigation 用的就是这份序列化）。
 */
class AnimeDetailRouteTest {

    @Test
    fun `restrictSource survives route serialization`() {
        val route = Screen.AnimeDetail(
            detailUrl = "",
            mode = SourceMode.Bf,
            metadataId = 180183,
            metadataTitle = "战车椅子",
            restrictSource = "Bf",
        )
        val json = Json.encodeToString<Screen.AnimeDetail>(route)
        val back = Json.decodeFromString<Screen.AnimeDetail>(json)
        assertEquals(route, back)
        assertEquals("Bf", back.restrictSource)
        assertEquals(SourceMode.Bf, back.mode)
        assertEquals(180183L, back.metadataId)
    }

    @Test
    fun `restrictSource defaults to empty for ordinary metadata entries`() {
        val route = Screen.AnimeDetail(detailUrl = "", mode = SourceMode.Lz, metadataId = 1, metadataTitle = "x")
        assertEquals("", route.restrictSource)
    }
}
