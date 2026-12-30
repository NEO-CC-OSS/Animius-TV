package com.lanlinju.animius.presentation.screen.main

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import com.lanlinju.animius.domain.model.UpdateState
import com.lanlinju.animius.presentation.component.AdaptiveNavigationBar
import com.lanlinju.animius.presentation.component.NavigationBarPath
import com.lanlinju.animius.presentation.screen.favourite.FavouriteScreen
import com.lanlinju.animius.presentation.screen.home.HomeScreen
import com.lanlinju.animius.presentation.screen.week.VersionUpdateDialog
import com.lanlinju.animius.presentation.screen.week.WeekScreen
import com.lanlinju.animius.util.SourceMode
import com.lanlinju.animius.util.isWideScreen
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MainScreen(
    onNavigateToAnimeDetail: (detailUrl: String, mode: SourceMode) -> Unit,
    onNavigateToMetadataDetail: (metadataId: Long, title: String) -> Unit,
    onNavigateToMetadataDetailInSource: (metadataId: Long, title: String, source: SourceMode) -> Unit,
    onNavigateToHistory: () -> Unit,
    onNavigateToDownload: () -> Unit,
    onNavigateToSearch: () -> Unit,
    onNavigateToSearchWithQuery: (String) -> Unit,
    onNavigateToAppearance: () -> Unit,
    onNavigateToDanmakuSettings: () -> Unit,
    // 2.1.1 / 13：主页页签的唯一事实来源（由 App 级持有，进详情页再返回不丢）；
    // 默认值只为兼容调用方/测试，AnimeNavHost 会传入 App 级实例。
    tabState: MainTabState = rememberMainTabState(),
) {
    val viewModel = hiltViewModel<MainViewModel>()
    val showVersionUpdateDialog by viewModel.showVersionUpdateDialog.collectAsState()
    val updateState by viewModel.updateState.collectAsState()
    // 2.1.1 / 13：页签状态（tabState）是唯一事实来源——侧栏高亮与 pager 内容都从它派生；
    // 启动默认落在时间表页（tabState 默认下标 0），从详情返回时 tabState 已被 App 级状态保留。
    val pagerState = rememberPagerState(initialPage = tabState.selectedIndex) {
        NavigationBarPath.entries.size
    }
    val scope = rememberCoroutineScope()

    // 选中页签与 pager 对齐：点击侧栏、或从详情返回（pager 自身的恢复可能落在别的页/初始页）时，
    // 都把 pager 同步回 tabState 的选中页 → 不再出现「高亮在追番、内容是时间表」。
    LaunchedEffect(tabState.selectedIndex) {
        tabState.pageToSync(pagerState.currentPage)?.let { target ->
            pagerState.scrollToPage(target)
        }
    }

    val configuration = LocalConfiguration.current // 屏幕方向改变会触发 recompose
    val context = LocalContext.current

    // 在屏幕方向变化时更新 isWideScreen
    val isWideScreen = remember(configuration.orientation) { isWideScreen(context) }

    val navigationBar: @Composable () -> Unit = {
        AdaptiveNavigationBar(
            destinations = NavigationBarPath.entries,
            currentDestination = tabState.selectedDestination.route,
            onNavigateToDestination = {
                tabState.select(it)
                scope.launch {
                    tabState.pageToSync(pagerState.currentPage)?.let { target ->
                        pagerState.scrollToPage(target)
                    }
                }
            },
            isWideScreen = isWideScreen,
        )
    }

    val pagerContent: @Composable (Modifier) -> Unit = { modifier ->
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = false,
            modifier = modifier
        ) { page ->
            when (page) {
                0 -> WeekScreen(
                    onNavigateToAnimeDetail = onNavigateToAnimeDetail,
                    onNavigateToMetadataDetail = onNavigateToMetadataDetail,
                    onNavigateToSearchWithQuery = onNavigateToSearchWithQuery,
                    onNavigateToSearch = onNavigateToSearch,
                    onNavigateToHistory = onNavigateToHistory,
                    onNavigateToDownload = onNavigateToDownload,
                    onNavigateToAppearance = onNavigateToAppearance,
                    onNavigateToDanmakuSettings = onNavigateToDanmakuSettings,
                    // 2.1.1 / 13：只有本页是外层当前页才允许做跨导航焦点恢复，
                    // 邻页/预取组合的页不能抢焦点（否则焦点被拉到别的页、画面抖动）。
                    isActivePage = { pagerState.currentPage == 0 },
                )

                1 -> HomeScreen(
                    onNavigateToAnimeDetail,
                    onNavigateToMetadataDetail,
                    isActivePage = { pagerState.currentPage == 1 },
                )
                2 -> FavouriteScreen(onNavigateToAnimeDetail, onNavigateToMetadataDetailInSource)
            }
        }
    }

    if (isWideScreen) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .displayCutoutPadding()
        ) {
            navigationBar()
            pagerContent(
                Modifier
                    .fillMaxHeight()
                    .weight(1f)
            )
        }
    } else {
        Column(modifier = Modifier.fillMaxSize()) {
            pagerContent(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
            )
            navigationBar()
        }
    }

    // 下载阶段（updateState 非 Idle）也要保持对话框显示，直到完成或用户关闭
    if (showVersionUpdateDialog || updateState !is UpdateState.Idle) {
        VersionUpdateDialog(
            updateVersionName = viewModel.updateVersionName,
            updateDescription = viewModel.updateDescription,
            updateState = updateState,
            onDismissUpdateDialog = viewModel::dismissUpdateDialog,
            onDownloadUpdate = { owner -> viewModel.downloadUpdate(context, owner) },
            onCancelDownload = { viewModel.cancelUpdate(context) },
        )
    }
}
