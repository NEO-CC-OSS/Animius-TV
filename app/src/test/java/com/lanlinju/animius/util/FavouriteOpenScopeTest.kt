package com.lanlinju.animius.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 收藏页打开「有元数据 id 的收藏」时的解析范围（2.1.1 / 09 QA P1）：
 * 只在该收藏的原源内解析，不跨源兜底。
 */
class FavouriteOpenScopeTest {

    @Test
    fun `bf favourite opens only in bf and excludes every other selectable source`() {
        val scope = FavouriteOpenScope.scopeFor(SourceMode.Bf)
        requireNotNull(scope)
        assertEquals(SourceMode.Bf, scope.preferred)
        assertEquals(
            setOf(SourceMode.Lz, SourceMode.Md, SourceMode.Silisili),
            scope.exclude,
        )
        // 原源自己不能被 exclude（否则候选为空）
        assertEquals(false, SourceMode.Bf in scope.exclude)
    }

    @Test
    fun `lz favourite excludes bf md and silisili`() {
        val scope = requireNotNull(FavouriteOpenScope.scopeFor(SourceMode.Lz))
        assertEquals(SourceMode.Lz, scope.preferred)
        assertEquals(setOf(SourceMode.Bf, SourceMode.Md, SourceMode.Silisili), scope.exclude)
    }

    @Test
    fun `a source that is no longer selectable yields no scope instead of crossing sources`() {
        // 旧收藏可能来自已停用的源（Skr/Agedm…）：不跨源兜底，按失败展示
        listOf(SourceMode.Skr, SourceMode.Agedm, SourceMode.Girigiri).forEach { old ->
            assertNull("${old.name} 已停用，不应给出解析范围", FavouriteOpenScope.scopeFor(old))
        }
    }
}
