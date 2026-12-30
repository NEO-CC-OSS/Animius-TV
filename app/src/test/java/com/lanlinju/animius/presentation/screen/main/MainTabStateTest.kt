package com.lanlinju.animius.presentation.screen.main

import androidx.compose.runtime.saveable.SaverScope
import com.lanlinju.animius.presentation.component.NavigationBarPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 2.1.1 / 13：主页页签状态（侧栏高亮与 pager 内容的唯一事实来源）。
 *
 * 覆盖：默认时间表、点击切换、越界忽略、pager 同步目标（pageToSync）、Saver 往返（进程重建/配置变化），
 * 以及 NavigationBarPath 下标与 MainScreen pager 页顺序（0=时间表 1=推荐 2=追番）的一致性。
 */
class MainTabStateTest {

    @Test
    fun `default selected tab is schedule`() {
        val state = MainTabState()
        assertEquals(0, state.selectedIndex)
        assertEquals(NavigationBarPath.RSlash.route, state.selectedDestination.route)
    }

    @Test
    fun `selecting a tab updates the single source of truth`() {
        val state = MainTabState()
        state.select(2)
        assertEquals(2, state.selectedIndex)
        assertEquals(NavigationBarPath.Favourite.route, state.selectedDestination.route)
        state.select(1)
        assertEquals(1, state.selectedIndex)
        assertEquals(NavigationBarPath.Home.route, state.selectedDestination.route)
    }

    @Test
    fun `out of range select is ignored`() {
        val state = MainTabState()
        state.select(1)
        state.select(-1)
        state.select(3)
        assertEquals(1, state.selectedIndex)
    }

    @Test
    fun `initial index is clamped to valid range`() {
        assertEquals(0, MainTabState(-5).selectedIndex)
        assertEquals(MainTabState.LAST_INDEX, MainTabState(99).selectedIndex)
    }

    @Test
    fun `pageToSync returns target only when pager differs`() {
        val state = MainTabState()
        state.select(2)
        // 返回后 pager 落在时间表（0）→ 必须同步回追番（2）
        assertEquals(2, state.pageToSync(0))
        // pager 已经在追番 → 不需要动
        assertNull(state.pageToSync(2))
        state.select(0)
        assertEquals(0, state.pageToSync(2))
    }

    @Test
    fun `saver round trips selected index`() {
        val state = MainTabState()
        state.select(2)
        val scope = SaverScope { true }
        val saved = with(MainTabState.Saver) { scope.save(state) }
        assertEquals(2, saved)
        val restored = MainTabState.Saver.restore(saved!!)
        assertEquals(2, restored?.selectedIndex)
    }

    @Test
    fun `pager page order matches navigation entries order`() {
        // MainScreen 的 when(page)：0 时间表、1 推荐、2 追番；侧栏 entries 顺序必须一致
        assertEquals(0, NavigationBarPath.entries.indexOf(NavigationBarPath.RSlash))
        assertEquals(1, NavigationBarPath.entries.indexOf(NavigationBarPath.Home))
        assertEquals(2, NavigationBarPath.entries.indexOf(NavigationBarPath.Favourite))
        assertEquals(3, NavigationBarPath.entries.size)
    }
}
