package com.lanlinju.animius.presentation.screen.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.lanlinju.animius.presentation.component.NavigationBarPath

/**
 * 主页三个页签（时间表 / 推荐 / 追番）的选中状态（2.1.1 / 13）。
 *
 * 之前「侧栏高亮」用 MainScreen 里的 `rememberSaveable` 存路由，而「内容」由
 * `rememberPagerState` 的当前页决定——两个独立状态在「从详情页返回」时可能对不上
 * （侧栏高亮追番、pager 却在时间表），用户看到返回错页；两页同时组合时各自的
 * 焦点恢复又会互相 `requestFocus`，画面抖动。
 *
 * 现在把它做成**唯一事实来源**，并且由 NavHost 之外的 `App` 持有（[rememberMainTabState]）：
 * 进详情页时 MainScreen 会离开组合，选中页签必须跨「进详情 → 返回」保留，
 * 不能依赖 NavHost 目的地的 saveable 恢复。侧栏高亮与 pager 都从 [selectedIndex] 派生，
 * 由 MainScreen 的 `LaunchedEffect(selectedIndex)` 把 pager 同步到同一页。
 */
@Stable
class MainTabState(initialIndex: Int = 0) {

    /** 当前选中的页签下标，与 `NavigationBarPath.entries` 一一对应（0=时间表 1=推荐 2=追番） */
    var selectedIndex by mutableIntStateOf(initialIndex.coerceIn(0, LAST_INDEX))
        private set

    val selectedDestination: NavigationBarPath
        get() = NavigationBarPath.entries[selectedIndex]

    /** 点击侧栏页签；越界忽略（不改变当前页签） */
    fun select(index: Int) {
        if (index in 0..LAST_INDEX) selectedIndex = index
    }

    /** 纯函数：给定选中下标，pager 应该停在哪一页（当前页不一致时返回目标页，一致返回 null） */
    fun pageToSync(currentPage: Int): Int? =
        if (currentPage == selectedIndex) null else selectedIndex

    companion object {
        val LAST_INDEX: Int
            get() = NavigationBarPath.entries.lastIndex

        /** 只存一个 Int 下标；进程重建/配置变化时也能恢复 */
        val Saver: Saver<MainTabState, Int> = Saver(
            save = { it.selectedIndex },
            restore = { MainTabState(it) },
        )
    }
}

/**
 * 记住主页页签状态（rememberSaveable，只存下标）。
 * 在 `App`（NavHost 之外）调用，MainScreen 离开组合再回来时选中页签不会丢。
 */
@Composable
fun rememberMainTabState(): MainTabState =
    rememberSaveable(saver = MainTabState.Saver) { MainTabState() }
