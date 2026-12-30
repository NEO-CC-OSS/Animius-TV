package com.lanlinju.animius.presentation.screen.week

import androidx.annotation.StringRes
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.lanlinju.animius.R
import com.lanlinju.animius.data.remote.bangumi.CalendarFreshness
import com.lanlinju.animius.domain.model.Anime
import com.lanlinju.animius.domain.model.UpdateState
import com.lanlinju.animius.presentation.component.LoadingIndicator
import com.lanlinju.animius.presentation.component.MediaSmall
import com.lanlinju.animius.presentation.component.StateHandler
import com.lanlinju.animius.presentation.component.WarningMessage
import com.lanlinju.animius.presentation.component.tvFocus
import com.lanlinju.animius.presentation.theme.padding
import com.lanlinju.animius.util.GITHUB_ADDRESS
import com.lanlinju.animius.util.GITHUB_RELEASE_ADDRESS
import com.lanlinju.animius.util.DefaultSourcePreference
import com.lanlinju.animius.util.KEY_AUTO_ORIENTATION_ENABLED
import com.lanlinju.animius.util.KEY_IS_AUTO_CHECK_UPDATE
import com.lanlinju.animius.util.KEY_USE_DOWNLOAD_DIRECTORY
import com.lanlinju.animius.util.Resource
import com.lanlinju.animius.util.SourceHolder
import com.lanlinju.animius.util.SourceDomainSetting
import com.lanlinju.animius.util.SOURCE_SUMMARY_UPDATED
import com.lanlinju.animius.util.SourceMode
import com.lanlinju.animius.util.TABS
import com.lanlinju.animius.util.isAndroidTV
import com.lanlinju.animius.util.isWideScreen
import com.lanlinju.animius.util.log
import com.lanlinju.animius.util.rememberPreference
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeekScreen(
    onNavigateToAnimeDetail: (detailUrl: String, mode: SourceMode) -> Unit,
    onNavigateToMetadataDetail: (metadataId: Long, title: String) -> Unit,
    onNavigateToSearchWithQuery: (String) -> Unit,
    onNavigateToHistory: () -> Unit,
    onNavigateToDownload: () -> Unit,
    onNavigateToSearch: () -> Unit,
    onNavigateToAppearance: () -> Unit,
    onNavigateToDanmakuSettings: () -> Unit,
    // 2.1.1 / 13：本页是否是主页外层 pager 的当前页；邻页/预取组合时不做跨导航焦点恢复
    // （否则会把焦点抢到别的页，导致返回错页/画面抖动）。默认 true 兼容直接调用。
    isActivePage: () -> Boolean = { true },
) {
    val viewModel = hiltViewModel<WeekViewModel>()
    val weekDataState by viewModel.weekDataMap.collectAsState()
    val metadataInfo by viewModel.metadataInfo.collectAsState()
    val isUpdateAvailable by viewModel.isUpdateAvailable.collectAsState()
    val isUpdateCheckInProgress by viewModel.isUpdateCheckInProgress.collectAsState()
    val updateState by viewModel.updateState.collectAsState()
    var showSettingsDialog by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val isTv = isAndroidTV(context)
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val dayOfWeek = remember { LocalDate.now().dayOfWeek.value - 1 }
    val pagerState = rememberPagerState(initialPage = dayOfWeek, pageCount = { TABS.size })

    Box(
        modifier = Modifier.background(MaterialTheme.colorScheme.background)
    ) {
        Column {
            TopAppBar(
                title = {
                    // 2.1.1 / 08：正常态不再可点（原来点了会弹「切换动漫源」）；只有失败/空态才可点重试
                    val canRetry =
                        metadataInfo.origin == WeekDataOrigin.Unavailable ||
                            metadataInfo.origin == WeekDataOrigin.Empty ||
                            weekDataState is Resource.Error
                    Column(
                        modifier = if (canRetry) {
                            Modifier
                                .tvFocus(shape = RoundedCornerShape(8.dp))
                                .clickable { viewModel.refresh() }
                        } else {
                            Modifier
                        }
                    ) {
                        Text(
                            text = stringResource(id = R.string.lbl_schedule),
                            style = MaterialTheme.typography.titleLarge
                        )
                        // 状态行是元数据链路的信息；2026-10-22 起手机/平板也走元数据，统一显示
                        Text(
                            text = weekStatusText(metadataInfo),
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                },
                actions = {
                    AppBarAction(
                        onCheckUpdate = { viewModel.checkVersionUpdate(context) },
                        onOpenGithub = { uriHandler.openUri(it) },
                        onDefaultSettingsClick = { showSettingsDialog = true },
                        onNavigateToHistory = onNavigateToHistory,
                        onNavigateToSearch = onNavigateToSearch,
                        onNavigateToDownload = onNavigateToDownload,
                        onNavigateToAppearance = onNavigateToAppearance,
                        onNavigateToDanmakuSettings = onNavigateToDanmakuSettings,
                    )
                }
            )

            TabRow(
                selectedTabIndex = pagerState.currentPage,
            ) {
                TABS.forEachIndexed { index, title ->
                    Tab(
                        modifier = Modifier.tvFocus(shape = RoundedCornerShape(8.dp)),
                        text = { Text(text = title) },
                        selected = pagerState.currentPage == index,
                        onClick = { scope.launch { pagerState.scrollToPage(index) } },
                    )
                }
            }

            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                beyondViewportPageCount = 1,
                userScrollEnabled = !isTv
            ) { page ->
                StateHandler(
                    state = weekDataState,
                    onLoading = { LoadingIndicator() },
                    onFailure = {
                        // 时间表不回退源站（设备统一后对所有设备生效）：没有可用数据时给明确提示 + 重试
                        WarningMessage(
                            textId = when {
                                metadataInfo.origin == WeekDataOrigin.Empty ->
                                    R.string.week_metadata_empty

                                else -> R.string.week_metadata_unavailable
                            },
                            onRetryClick = { viewModel.refresh() }
                        )
                    }
                ) { resource ->
                    resource.data?.let { weekDataMap ->
                        weekDataMap[page]?.let { list ->
                            WeekList(
                                list = list,
                                page = page,
                                pagerState = pagerState,
                                isActivePage = isActivePage,
                                onItemClicked = { anime ->
                                    val metadataShown =
                                        metadataInfo.origin == WeekDataOrigin.Metadata ||
                                            metadataInfo.origin == WeekDataOrigin.MetadataCache
                                    when {
                                        // 切片 2：元数据条目进元数据详情页，自动解析可用源
                                        anime.metadataId > 0 ->
                                            onNavigateToMetadataDetail(anime.metadataId, anime.title)

                                        metadataShown || anime.detailUrl.isBlank() ->
                                            // 旧缓存/异常数据没有 id：退回切片 1 的搜索页落点
                                            onNavigateToSearchWithQuery(anime.title)

                                        else -> onNavigateToAnimeDetail(
                                            anime.detailUrl,
                                            SourceHolder.currentSourceMode
                                        )
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }

        Dialogs(
            updateVersionName = { viewModel.updateVersionName },
            updateDescription = { viewModel.updateDescription },
            updateState = updateState,
            showVersionUpdateDialog = isUpdateAvailable,
            showLoadingIndicationDialog = isUpdateCheckInProgress,
            showSettingsDialog = showSettingsDialog,
            onDismissSettingsDialog = { showSettingsDialog = false },
            onDismissUpdateDialog = { viewModel.dismissVersionUpdateDialog() },
            onDismissLoadingIndicationDialog = { viewModel.dismissLoadingIndicationDialog() },
            onDownloadUpdate = { lifecycleOwner ->
                viewModel.downloadVersionUpdate(context, lifecycleOwner)
            },
            onCancelDownload = { viewModel.cancelUpdate(context) },
        )
    }

}

private val metadataTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")

private fun formatMetadataTime(instant: Instant): String =
    metadataTimeFormatter.format(instant.atZone(ZoneId.systemDefault()))

/** 顶部第二行：元数据更新时间 / 缓存提示 / 回退提示 */
@Composable
private fun weekStatusText(info: WeekMetadataInfo): String {
    val time = info.updatedAt?.let(::formatMetadataTime).orEmpty()
    return when (info.origin) {
        WeekDataOrigin.Loading -> stringResource(R.string.week_metadata_loading)
        WeekDataOrigin.Metadata -> {
            if (info.freshness == CalendarFreshness.STALE) {
                stringResource(R.string.week_metadata_stale, time)
            } else {
                stringResource(R.string.week_metadata_updated, time)
            }
        }
        WeekDataOrigin.MetadataCache -> {
            if (info.freshness == CalendarFreshness.STALE) {
                stringResource(R.string.week_metadata_cache, time)
            } else {
                stringResource(R.string.week_metadata_cached, time)
            }
        }
        WeekDataOrigin.SourceSite -> stringResource(R.string.week_metadata_fallback)
        WeekDataOrigin.Unavailable -> stringResource(R.string.week_metadata_unavailable)
        WeekDataOrigin.Empty -> stringResource(R.string.week_metadata_empty)
    }
}

@Composable
fun WeekList(
    list: List<Anime>,
    page: Int,
    pagerState: PagerState,
    onItemClicked: (Anime) -> Unit,
    modifier: Modifier = Modifier,
    isActivePage: () -> Boolean = { true },
) {
    val context = LocalContext.current
    val isWideScreen = isWideScreen(context)

    // 不再因"无封面"降级为文字卡片：无封面时 MediaSmall 显示占位底图（2026-10-14；
    // Age动漫 周表站点本身不提供图，改后与其它源视觉统一）
    val useWeekItem = list.isEmpty()

    // 判断使用的列数和布局宽度
    val columns = if (useWeekItem) {
        GridCells.Adaptive(minSize = dimensionResource(id = R.dimen.week_item_width))
    } else {
        if (isWideScreen) {
            GridCells.Adaptive(minSize = dimensionResource(R.dimen.min_media_card_width))
        } else {
            GridCells.Fixed(3)
        }
    }

    // TV 焦点恢复：记录本页最后聚焦的条目，从详情页返回时焦点直接回到原条目
    // （focusRestorer 只管焦点在页内区块间往返，跨导航返回必须手动 requestFocus）
    val lastFocusedIndex = rememberSaveable { mutableIntStateOf(-1) }
    val itemRequesters = remember { mutableMapOf<Int, FocusRequester>() }
    LaunchedEffect(Unit) {
        delay(250) // 等 grid 完成首帧组合，requester 才有附着节点
        // 2.1.1 / 13：外层页签不是本页（邻页/预取组合）时不抢焦点
        if (!isActivePage()) return@LaunchedEffect
        // 邻页（beyondViewportPageCount）也保持组合，多页同时恢复会互相抢焦点；
        // 只允许「本页是当前显示页」时恢复
        if (pagerState.currentPage != page) return@LaunchedEffect
        val saved = lastFocusedIndex.intValue
        val requester = itemRequesters[saved]
        "week page=$page saved=$saved mapSize=${itemRequesters.size} requester=${requester != null}".log("FocusRestore")
        // 0 是第一个条目，必须一起恢复；-1 才是「从没聚焦过」
        if (saved >= 0) {
            requester?.let {
                runCatching { it.requestFocus() }
                    .onFailure { e -> "week requestFocus失败: $e".log("FocusRestore") }
                    .onSuccess { "week requestFocus成功 -> index=$saved".log("FocusRestore") }
            }
        }
    }

    LazyVerticalGrid(
        // 返回本页时恢复离开前聚焦的条目（容器级焦点恢复，不新增可聚焦目标）；
        // 左右边界卡住，防止焦点跳进 HorizontalPager 邻页的封面（切星期走上方 Tab 行）
        modifier = modifier
            .fillMaxSize()
            .focusRestorer()
            .focusProperties {
                left = FocusRequester.Cancel
                right = FocusRequester.Cancel
            },
        columns = columns,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(8.dp)
    ) {
        if (useWeekItem) {
            itemsIndexed(list) { index, anime ->
                val itemRequester = remember(index) { FocusRequester() }
                SideEffect { itemRequesters[index] = itemRequester }
                WeekItem(
                    title = anime.title,
                    subtitle = anime.episodeName,
                    onClick = { onItemClicked(anime) },
                    modifier = Modifier
                        .focusRequester(itemRequester)
                        .onFocusChanged { if (it.isFocused) lastFocusedIndex.intValue = index }
                )
            }
        } else {
            itemsIndexed(list) { index, anime ->
                val itemRequester = remember(index) { FocusRequester() }
                SideEffect { itemRequesters[index] = itemRequester }
                MediaSmall(
                    image = anime.img,
                    label = anime.title,
                    onClick = { onItemClicked(anime) },
                    backupImage = anime.imgBackup,
                    fallbackImage = anime.imgFallback,
                    lqip = anime.lqip,
                    modifier = Modifier
                        .focusRequester(itemRequester)
                        .onFocusChanged { if (it.isFocused) lastFocusedIndex.intValue = index }
                )
            }
        }
    }
}

@Composable
fun WeekItem(
    modifier: Modifier = Modifier,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {

    ElevatedCard(
        modifier = modifier.height(80.dp),
        onClick = onClick,
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 0.5.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(8.dp)
        ) {
            Text(
                text = title,
                modifier = Modifier.align(Alignment.TopStart),
                style = MaterialTheme.typography.titleSmall
            )
            Text(
                text = subtitle,
                modifier = Modifier.align(Alignment.BottomEnd),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}

@Composable
private fun AppBarAction(
    onCheckUpdate: () -> Unit,
    onOpenGithub: (String) -> Unit,
    onDefaultSettingsClick: () -> Unit,
    onNavigateToHistory: () -> Unit,
    onNavigateToSearch: () -> Unit,
    onNavigateToDownload: () -> Unit,
    onNavigateToAppearance: () -> Unit,
    onNavigateToDanmakuSettings: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    AppBarNavigation(
        onNavigateToHistory = onNavigateToHistory,
        onNavigateToSearch = onNavigateToSearch,
        onNavigateToDownload = onNavigateToDownload
    )

    Box {
        IconButton(
            modifier = Modifier.tvFocus(shape = CircleShape),
            onClick = { menuExpanded = true }
        ) {
            Icon(
                imageVector = Icons.Rounded.MoreVert,
                contentDescription = stringResource(id = R.string.more)
            )
        }

        DropdownMenu(
            expanded = menuExpanded,
            onDismissMenu = { menuExpanded = false },
            onCheckUpdate = onCheckUpdate,
            onOpenGithub = onOpenGithub,
            onDefaultSettingsClick = onDefaultSettingsClick,
            onNavigateToAppearance = onNavigateToAppearance,
            onNavigateToDanmakuSettings = onNavigateToDanmakuSettings
        )
    }
}

@Composable
private fun AppBarNavigation(
    onNavigateToHistory: () -> Unit,
    onNavigateToSearch: () -> Unit,
    onNavigateToDownload: () -> Unit
) {
    IconButton(
        modifier = Modifier.tvFocus(shape = CircleShape),
        onClick = onNavigateToHistory
    ) {
        Icon(
            painter = painterResource(id = R.drawable.ic_history),
            contentDescription = stringResource(id = R.string.history)
        )
    }

    IconButton(
        modifier = Modifier.tvFocus(shape = CircleShape),
        onClick = onNavigateToSearch
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = stringResource(id = R.string.search)
        )
    }

    IconButton(
        modifier = Modifier.tvFocus(shape = CircleShape),
        onClick = onNavigateToDownload
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
            modifier = Modifier.rotate(90f),
            contentDescription = stringResource(id = R.string.download_list)
        )
    }
}

@Composable
internal fun DropdownMenu(
    expanded: Boolean,
    onDismissMenu: () -> Unit,
    onDefaultSettingsClick: () -> Unit,
    onNavigateToAppearance: () -> Unit,
    onNavigateToDanmakuSettings: () -> Unit,
    onCheckUpdate: () -> Unit,
    onOpenGithub: (String) -> Unit
) {
    val menuItems = listOf(
        MenuItemData(
            textId = R.string.appearance_settings,
            icon = Icons.Outlined.Palette,
            action = onNavigateToAppearance
        ),
        MenuItemData(
            textId = R.string.danmaku_settings,
            icon = Icons.Outlined.Subtitles,
            action = onNavigateToDanmakuSettings
        ),
        MenuItemData(
            textId = R.string.default_settings,
            icon = Icons.Outlined.Settings,
            action = onDefaultSettingsClick
        ),
        MenuItemData(
            textId = R.string.check_update,
            icon = Icons.AutoMirrored.Rounded.ArrowForward,
            iconRotation = -90f,
            action = onCheckUpdate
        ),
        MenuItemData(
            textId = R.string.github_repo,
            iconPainter = painterResource(id = R.drawable.ic_github),
            action = { onOpenGithub(GITHUB_ADDRESS) }
        )
    )
    DropdownMenu(expanded = expanded, onDismissRequest = onDismissMenu) {
        menuItems.forEach { item ->
            DropdownMenuItem(
                text = { Text(stringResource(id = item.textId)) },
                onClick = {
                    onDismissMenu()
                    item.action()
                },
                leadingIcon = {
                    item.icon?.let { icon ->
                        Icon(
                            imageVector = icon,
                            modifier = Modifier.rotate(item.iconRotation),
                            contentDescription = stringResource(id = item.textId)
                        )
                    }
                    item.iconPainter?.let { iconPainter ->
                        Icon(
                            modifier = Modifier.size(24.dp),
                            painter = iconPainter,
                            contentDescription = stringResource(id = item.textId)
                        )
                    }
                }
            )
        }
    }
}

private data class MenuItemData(
    @StringRes val textId: Int,
    val icon: ImageVector? = null,
    val iconPainter: Painter? = null,
    val iconRotation: Float = 0f,
    val action: () -> Unit
)

@Composable
fun Dialogs(
    updateVersionName: () -> String,
    updateDescription: () -> String,
    updateState: UpdateState,
    showSettingsDialog: Boolean,
    showVersionUpdateDialog: Boolean,
    showLoadingIndicationDialog: Boolean,
    onDismissSettingsDialog: () -> Unit,
    onDismissUpdateDialog: () -> Unit,
    onDismissLoadingIndicationDialog: () -> Unit,
    onDownloadUpdate: (LifecycleOwner) -> Unit,
    onCancelDownload: () -> Unit,
) {
    if (showSettingsDialog) {
        SettingsDialog(onDismissRequest = onDismissSettingsDialog)
    }
    // 下载阶段（updateState 非 Idle）也要保持对话框显示，直到完成或用户关闭
    if (showVersionUpdateDialog || updateState !is UpdateState.Idle) {
        VersionUpdateDialog(
            updateVersionName = updateVersionName(),
            updateDescription = updateDescription(),
            updateState = updateState,
            onDismissUpdateDialog = onDismissUpdateDialog,
            onDownloadUpdate = onDownloadUpdate,
            onCancelDownload = onCancelDownload,
        )
    }
    if (showLoadingIndicationDialog) {
        LoadingIndicationDialog(onDismissRequest = onDismissLoadingIndicationDialog)
    }
}

@Composable
fun VersionUpdateDialog(
    updateVersionName: String,
    updateDescription: String,
    updateState: UpdateState,
    onDismissUpdateDialog: () -> Unit,
    onDownloadUpdate: (LifecycleOwner) -> Unit,
    onCancelDownload: () -> Unit,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    // 下载阶段禁止误关（返回键/点击外部），避免用户不知道后台还在下载；完成或取消由调用方关闭
    val inProgress = updateState is UpdateState.Preparing ||
        updateState is UpdateState.Downloading ||
        updateState is UpdateState.Verifying ||
        updateState is UpdateState.Completed

    AlertDialog(
        onDismissRequest = { if (!inProgress) onDismissUpdateDialog() },
        properties = DialogProperties(
            dismissOnBackPress = !inProgress,
            dismissOnClickOutside = !inProgress,
        ),
        title = {
            Text(text = stringResource(id = R.string.software_updates))
        },
        text = {
            when (updateState) {
                is UpdateState.Idle -> UpdateDescriptionContent(updateVersionName, updateDescription)
                is UpdateState.Preparing -> UpdateProgressRow(text = stringResource(R.string.update_preparing))
                is UpdateState.Downloading -> UpdateDownloadProgress(updateState)
                is UpdateState.Verifying -> UpdateProgressRow(text = stringResource(R.string.update_verifying))
                is UpdateState.Failed -> {
                    val base = stringResource(updateFailReasonRes(updateState.reason))
                    val detail = updateState.detail
                    Text(text = if (detail.isNullOrBlank()) base else "$base\n\n$detail")
                }
                is UpdateState.Cancelled -> Text(text = stringResource(R.string.update_cancelled))
                is UpdateState.Completed -> UpdateProgressRow(text = stringResource(R.string.update_installing))
            }
        },
        confirmButton = {
            when (updateState) {
                is UpdateState.Idle, is UpdateState.Failed -> {
                    TextButton(onClick = { onDownloadUpdate(lifecycleOwner) }) {
                        Text(
                            text = stringResource(
                                if (updateState is UpdateState.Failed) R.string.retry else R.string.download_software
                            )
                        )
                    }
                }
                else -> {}
            }
        },
        dismissButton = {
            when (updateState) {
                is UpdateState.Idle -> {
                    TextButton(onClick = onDismissUpdateDialog) {
                        Text(text = stringResource(id = R.string.cancel))
                    }
                }
                is UpdateState.Preparing, is UpdateState.Downloading -> {
                    TextButton(onClick = onCancelDownload) {
                        Text(text = stringResource(id = R.string.cancel_download))
                    }
                }
                is UpdateState.Failed, is UpdateState.Cancelled -> {
                    TextButton(onClick = onDismissUpdateDialog) {
                        Text(text = stringResource(id = R.string.close))
                    }
                }
                else -> {}
            }
        }
    )
}

/** 版本说明（未开始下载时展示） */
@Composable
private fun UpdateDescriptionContent(versionName: String, description: String) {
    val uriHandler = LocalUriHandler.current
    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
        Text(text = versionName + "\n" + description)
        Text(
            text = stringResource(R.string.github_release_address),
            color = MaterialTheme.colorScheme.primary,
            textDecoration = TextDecoration.Underline,
            modifier = Modifier
                .padding(top = dimensionResource(id = R.dimen.small_padding))
                .clickable { uriHandler.openUri(GITHUB_RELEASE_ADDRESS) }
        )
    }
}

/** 下载进度：有总长度时显示百分比与确定进度条，否则显示已下载量（不确定进度） */
@Composable
private fun UpdateDownloadProgress(state: UpdateState.Downloading) {
    val percent = state.progress
    val speed = state.speedBytesPerSec
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = when {
                percent == null -> stringResource(
                    R.string.update_downloading_unknown,
                    state.downloadedBytes / 1024 / 1024,
                )
                state.downloadedBytes == 0L -> stringResource(R.string.update_connecting)
                else -> stringResource(R.string.update_downloading_percent, (percent * 100).toInt())
            }
        )
        if (speed != null && speed > 0) {
            Text(
                text = stringResource(R.string.update_speed, formatSpeed(speed)),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Spacer(modifier = Modifier.height(dimensionResource(id = R.dimen.small_padding)))
        if (percent != null && state.downloadedBytes > 0) {
            LinearProgressIndicator(progress = { percent }, modifier = Modifier.fillMaxWidth())
        } else {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
    }
}

private fun formatSpeed(bytesPerSec: Long): String = when {
    bytesPerSec >= 1024 * 1024 -> String.format(Locale.US, "%.1f MB/s", bytesPerSec / 1024.0 / 1024.0)
    bytesPerSec >= 1024 -> String.format(Locale.US, "%.0f KB/s", bytesPerSec / 1024.0)
    else -> "$bytesPerSec B/s"
}

/** 转圈 + 说明文字（准备中/校验中/调起安装） */
@Composable
private fun UpdateProgressRow(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = dimensionResource(id = R.dimen.small_padding)),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator()
        Spacer(modifier = Modifier.width(dimensionResource(id = R.dimen.small_padding)))
        Text(text = text)
    }
}

private fun updateFailReasonRes(reason: UpdateState.FailReason): Int = when (reason) {
    UpdateState.FailReason.Network -> R.string.update_download_failed
    UpdateState.FailReason.Checksum -> R.string.update_checksum_failed
    UpdateState.FailReason.Signature -> R.string.update_signature_failed
    UpdateState.FailReason.Install -> R.string.update_install_failed
    UpdateState.FailReason.Unknown -> R.string.download_software_failed
}

@Composable
private fun LoadingIndicationDialog(
    onDismissRequest: () -> Unit = {}
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Text(text = stringResource(id = R.string.checking_update))
        },
        text = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = dimensionResource(id = R.dimen.small_padding)),
                horizontalArrangement = Arrangement.Center
            ) {
                CircularProgressIndicator()
            }
        },
        confirmButton = {},
    )
}

/** 「默认设置」内部页面（2.1.1 / 08）：根 / 默认播放源 / 动漫源域名 */
private enum class SettingsPage { Root, PlaybackSource, SourceDomain }

/**
 * 「默认设置」对话框（2.1.1 / 08）。
 *
 * 新增两行入口（都是**单一焦点目标**：`tvFocus` + `clickable`，没有 Button 外套 focusable）：
 * - 「默认播放源」→ 子页选 自动（推荐）/ 指定源（Lz/Bf/Md/Silisili）；只影响详情选源排序，
 *   不改变首页/周表/搜索内容（那些来自元数据）；
 * - 「动漫源域名」→ 子页先选源再改域名（按所选源的 `KEY_SOURCE_DOMAIN` 读写，不依赖已移除的切源入口）。
 *
 * 子页在同一个 Dialog 内换内容（不叠第二个窗口）；子页里按返回键先回到根页。
 */
@Composable
internal fun SettingsDialog(
    onDismissRequest: () -> Unit,
) {
    var isAutoOrientation by rememberPreference(KEY_AUTO_ORIENTATION_ENABLED, true)
    var isAutoCheckUpdate by rememberPreference(KEY_IS_AUTO_CHECK_UPDATE, true)
    var isDownloadDirEnabled by rememberPreference(KEY_USE_DOWNLOAD_DIRECTORY, false)
    var page by remember { mutableStateOf(SettingsPage.Root) }
    var playbackMode by remember { mutableStateOf(DefaultSourcePreference.specified()) }

    if (page != SettingsPage.Root) {
        BackHandler { page = SettingsPage.Root }
    }

    Dialog(onDismissRequest = onDismissRequest) {
        Card(
            shape = MaterialTheme.shapes.extraLarge
        ) {
            Column(
                modifier = Modifier
                    .padding(MaterialTheme.padding.large)
                    .verticalScroll(rememberScrollState())
            ) {
                when (page) {
                    SettingsPage.Root -> {
                        Text(
                            text = stringResource(id = R.string.default_settings),
                            style = MaterialTheme.typography.titleLarge
                        )

                        SettingsItem(
                            text = stringResource(id = R.string.enable_auto_rotate_orientation),
                            checked = isAutoOrientation,
                            onCheckedChange = { isAutoOrientation = it }
                        )

                        SettingsItem(
                            text = stringResource(id = R.string.auto_check_update),
                            checked = isAutoCheckUpdate,
                            onCheckedChange = { isAutoCheckUpdate = it }
                        )

                        SettingsItem(
                            text = stringResource(R.string.use_download_directory),
                            checked = isDownloadDirEnabled,
                            onCheckedChange = { isDownloadDirEnabled = it }
                        )

                        SettingsEntry(
                            text = stringResource(id = R.string.default_playback_source),
                            value = playbackMode?.name
                                ?: stringResource(id = R.string.playback_source_auto),
                            onClick = { page = SettingsPage.PlaybackSource },
                        )

                        SettingsEntry(
                            text = stringResource(id = R.string.anime_source_domain),
                            value = stringResource(id = R.string.change),
                            onClick = { page = SettingsPage.SourceDomain },
                        )

                        TextButton(
                            modifier = Modifier
                                .tvFocus(shape = CircleShape)
                                .align(Alignment.End),
                            onClick = onDismissRequest
                        ) {
                            Text(stringResource(R.string.close))
                        }
                    }

                    SettingsPage.PlaybackSource -> PlaybackSourcePage(
                        initial = playbackMode,
                        onConfirm = {
                            playbackMode = it
                            page = SettingsPage.Root
                        },
                        onBack = { page = SettingsPage.Root },
                    )

                    SettingsPage.SourceDomain -> SourceDomainPage(
                        onBack = { page = SettingsPage.Root },
                    )
                }
            }
        }
    }
}

/** 「默认设置」里的一行入口：左边名字、右边当前值，整行一个焦点目标 */
@Composable
private fun SettingsEntry(
    text: String,
    value: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(dimensionResource(id = R.dimen.radio_button_height))
            .tvFocus(shape = RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = dimensionResource(id = R.dimen.small_padding)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SettingsItem(
    text: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(dimensionResource(id = R.dimen.radio_button_height)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
        )

        Switch(
            modifier = Modifier.tvFocus(shape = CircleShape),
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

/**
 * 「默认播放源」子页：自动（推荐）/ 指定源。
 *
 * 文案要让人明白「指定源只是播放时优先尝试它，其他源仍会试；不影响首页/周表/搜索内容」。
 */
@Composable
private fun PlaybackSourcePage(
    initial: SourceMode?,
    onConfirm: (SourceMode?) -> Unit,
    onBack: () -> Unit,
) {
    // 选择只放子页局部 state：点「返回」直接丢弃，不改根页显示的值、也不写偏好；
    // 只有「确认」才写偏好并回根页（2.1.1 / 08 QA 条件项：返回后根页曾显示未保存的值）。
    var selected by remember { mutableStateOf(initial) }

    Text(
        text = stringResource(id = R.string.default_playback_source),
        style = MaterialTheme.typography.titleLarge
    )
    Text(
        text = stringResource(id = R.string.default_playback_source_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 4.dp),
    )

    val options: List<SourceMode?> = remember {
        listOf<SourceMode?>(null) + SourceMode.entries.filter { it.selectable }
    }

    Column(modifier = Modifier.selectableGroup()) {
        options.forEach { mode ->
            val isSelected = mode == selected
            Row(
                Modifier
                    .tvFocus(shape = RoundedCornerShape(8.dp))
                    .fillMaxWidth()
                    .height(72.dp)
                    .selectable(
                        selected = isSelected,
                        onClick = { selected = mode },
                        role = Role.RadioButton
                    )
                    .padding(start = dimensionResource(id = R.dimen.large_padding)),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(
                    selected = isSelected,
                    onClick = null
                )
                Column(
                    modifier = Modifier.padding(start = dimensionResource(id = R.dimen.medium_padding))
                ) {
                    Text(
                        text = mode?.name ?: stringResource(id = R.string.playback_source_auto),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = mode?.summary
                            ?: stringResource(id = R.string.playback_source_auto_summary),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    Text(
        text = stringResource(id = R.string.source_summary_updated, SOURCE_SUMMARY_UPDATED),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp),
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        horizontalArrangement = Arrangement.End
    ) {
        TextButton(
            modifier = Modifier.tvFocus(shape = CircleShape),
            onClick = onBack
        ) {
            Text(stringResource(R.string.back))
        }
        TextButton(
            modifier = Modifier.tvFocus(shape = CircleShape),
            onClick = {
                DefaultSourcePreference.set(selected) // 立即生效：详情选源每次都直读偏好
                onConfirm(selected)
            }
        ) {
            Text(stringResource(R.string.confirm))
        }
    }
}

/**
 * 「动漫源域名」子页（2.1.1 / 08）：先选源，再改该源的域名。
 *
 * 按所选源的 `KEY_SOURCE_DOMAIN` 读写、placeholder 用所选源的 `DEFAULT_DOMAIN`；
 * 保存时同步更新该源实例的 `baseUrl`（Silisili 只在初始化读一次，必须同步，否则要重启才生效）；
 * 留空保存 = 恢复默认域名。
 */
@Composable
private fun SourceDomainPage(
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val selectableModes = remember { SourceMode.entries.filter { it.selectable } }
    // 初始选中：优先「默认播放源」指定的源（指定 Bf 后进域名页就是 Bf），否则沿用旧当前源
    var selected by remember {
        mutableStateOf(
            (DefaultSourcePreference.specified() ?: SourceHolder.currentSourceMode)
                .takeIf { it.selectable } ?: selectableModes.first()
        )
    }
    val source = remember(selected) { SourceHolder.getSource(selected) }
    var text by remember(selected) { mutableStateOf(SourceDomainSetting.current(context, source)) }
    val focusRequester = remember { FocusRequester() }
    val clipboardManager = LocalClipboardManager.current

    Text(
        text = stringResource(id = R.string.anime_source_domain),
        style = MaterialTheme.typography.titleLarge
    )
    Text(
        text = stringResource(id = R.string.anime_source_domain_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 4.dp),
    )

    Column(modifier = Modifier.selectableGroup()) {
        selectableModes.forEach { mode ->
            val isSelected = mode == selected
            Row(
                Modifier
                    .tvFocus(shape = RoundedCornerShape(8.dp))
                    .fillMaxWidth()
                    .height(56.dp)
                    .selectable(
                        selected = isSelected,
                        onClick = { selected = mode },
                        role = Role.RadioButton
                    )
                    .padding(start = dimensionResource(id = R.dimen.large_padding)),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(
                    selected = isSelected,
                    onClick = null
                )
                Text(
                    text = mode.name,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(start = dimensionResource(id = R.dimen.medium_padding)),
                )
            }
        }
    }

    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        label = {
            Text(text = stringResource(id = R.string.anime_source_domain))
        },
        placeholder = {
            Text(
                text = stringResource(id = R.string.default_domain, source.DEFAULT_DOMAIN),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.outline,
                maxLines = 1
            )
        },
        trailingIcon = {
            IconButton(onClick = {
                text = clipboardManager.getText()?.text.orEmpty()
            }) {
                Icon(
                    painterResource(id = R.drawable.ic_content_paste),
                    contentDescription = stringResource(id = R.string.paste)
                )
            }
        },
        singleLine = true,
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focusRequester)
    )

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        horizontalArrangement = Arrangement.End
    ) {
        TextButton(
            modifier = Modifier.tvFocus(shape = CircleShape),
            onClick = onBack
        ) {
            Text(stringResource(R.string.cancel))
        }
        TextButton(
            modifier = Modifier.tvFocus(shape = CircleShape),
            onClick = {
                SourceDomainSetting.save(context, source, text) // 写偏好 + 同步实例 baseUrl
                onBack()
            }
        ) {
            Text(stringResource(R.string.confirm))
        }
    }
}
