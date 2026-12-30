package com.lanlinju.animius.presentation.screen.home

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import androidx.hilt.navigation.compose.hiltViewModel
import coil.compose.AsyncImage
import com.lanlinju.animius.R
import com.lanlinju.animius.domain.model.Anime
import com.lanlinju.animius.domain.model.Home
import com.lanlinju.animius.presentation.component.LoadingIndicator
import com.lanlinju.animius.presentation.component.MediaSmall
import com.lanlinju.animius.presentation.component.MediaSmallRow
import com.lanlinju.animius.presentation.component.StateHandler
import com.lanlinju.animius.presentation.component.TranslucentStatusBarLayout
import com.lanlinju.animius.util.log
import com.lanlinju.animius.presentation.component.WarningMessage
import com.lanlinju.animius.util.KEY_HOME_BACKGROUND_URI
import com.lanlinju.animius.util.KEY_USE_GRID_LAYOUT
import com.lanlinju.animius.util.Resource
import com.lanlinju.animius.util.SourceHolder
import com.lanlinju.animius.util.SourceMode
import com.lanlinju.animius.util.bannerParallax
import com.lanlinju.animius.util.isWideScreen
import com.lanlinju.animius.util.rememberPreference
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.lanlinju.animius.R as Res

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onNavigateToAnimeDetail: (detailUrl: String, mode: SourceMode) -> Unit,
    onNavigateToMetadataDetail: (metadataId: Long, title: String) -> Unit = { _, _ -> },
    // 2.1.1 / 13：本页是否是主页外层 pager 的当前页；邻页/预取组合时不做跨导航焦点恢复
    // （否则会把焦点抢到别的页，导致返回错页/画面抖动）。默认 true 兼容直接调用。
    isActivePage: () -> Boolean = { true },
) {
    val homeViewModel = hiltViewModel<HomeViewModel>()
    // 2026-10-22 设备统一：手机/平板与 TV 一样只吃轻包元数据三行
    val metadataState = homeViewModel.metadataState.collectAsState()
    val state = metadataState.value

    // 元数据就绪后，后台预取非可见行封面。
    // 用页面级 LaunchedEffect：离开首页（进详情/播放器）即取消，不会在播放时继续抢带宽。
    LaunchedEffect(metadataState.value.data) {
        metadataState.value.data?.let { rows -> homeViewModel.prefetchHiddenRowCovers(rows) }
    }

    Column(Modifier.fillMaxSize()) {
        StateHandler(
            state = state,
            onLoading = { LoadingIndicator() },
            onFailure = {
                WarningMessage(
                    // 不回退源站内容：没有可用数据时给明确提示 + 重试（设备统一后对所有设备生效）
                    textId = Res.string.home_metadata_unavailable,
                    onRetryClick = { homeViewModel.refresh() }
                )
            }
        ) { resource ->
            val context = LocalContext.current
            val scrollState = rememberScrollState()
            var useGridLayout by rememberPreference(KEY_USE_GRID_LAYOUT, false)
            val isWideScreen = isWideScreen(context)
            val homeBackgroundColor = getBlendedBackgroundColor()

            TranslucentStatusBarLayout(
                scrollState = scrollState,
            ) {
                Box(modifier = Modifier
                    .fillMaxSize()
                    .background(if (!isWideScreen) homeBackgroundColor else MaterialTheme.colorScheme.background)
                    .run { if (useGridLayout) this else verticalScroll(scrollState) }
                ) {

                    if (!isWideScreen) {
                        HomeBackground(
                            scrollState = scrollState,
                            useGridLayout = useGridLayout,
                            onSwitchLayout = { useGridLayout = it }
                        )
                    }

                    resource.data?.let { data ->
                        HomeContent(
                            // 只有元数据三行，不再拼接源站行（设备统一）
                            data = data,
                            metadataRowCount = data.size,
                            useGridLayout = useGridLayout,
                            isWideScreen = isWideScreen,
                            homeBackgroundColor = homeBackgroundColor,
                            isActivePage = isActivePage,
                            onItemClick = { anime ->
                                if (anime.metadataId > 0) {
                                    onNavigateToMetadataDetail(anime.metadataId, anime.title)
                                } else {
                                    onNavigateToAnimeDetail(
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
}

@Composable
private fun HomeContent(
    data: List<Home>,
    metadataRowCount: Int,
    useGridLayout: Boolean,
    isWideScreen: Boolean,
    homeBackgroundColor: Color,
    onItemClick: (Anime) -> Unit,
    modifier: Modifier = Modifier,
    isActivePage: () -> Boolean = { true },
) {
    Column(modifier = modifier) {
        HomeBackgroundSpacer(isWideScreen, useGridLayout)

        val padding = if (useGridLayout) 0.dp else dimensionResource(Res.dimen.medium_padding)

        Column(
            modifier = Modifier
                .background(if (!isWideScreen) homeBackgroundColor else MaterialTheme.colorScheme.background)
                .padding(vertical = padding),
            verticalArrangement = Arrangement.spacedBy(padding),
        ) {
            if (useGridLayout) {
                GridLayoutTabs(
                    data = data,
                    onItemClick = onItemClick,
                    isActivePage = isActivePage,
                )
            } else {
                // TV 焦点恢复（默认布局）：记录最后聚焦的行/卡片，从详情页返回时恢复
                // （focusRestorer 只管焦点在页内区块间往返，跨导航返回必须手动 requestFocus）
                val lastFocusedRow = rememberSaveable { mutableIntStateOf(-1) }
                val lastFocusedItem = rememberSaveable { mutableIntStateOf(-1) }
                val itemRequesters = remember { mutableMapOf<Long, FocusRequester>() }
                LaunchedEffect(Unit) {
                    delay(250) // 等列表完成首帧组合，requester 才有附着节点
                    // 2.1.1 / 13：外层页签不是本页（邻页/预取组合）时不抢焦点
                    if (!isActivePage()) return@LaunchedEffect
                    val row = lastFocusedRow.intValue
                    val item = lastFocusedItem.intValue
                    val requester = itemRequesters[row * 100000L + item]
                    "home-default row=$row item=$item mapSize=${itemRequesters.size} requester=${requester != null}"
                        .log("FocusRestore")
                    if (row >= 0 && item >= 0) { // -1 表示还没聚焦过；0/0 现在是「今日放送」第一张卡
                        requester?.let {
                            runCatching { it.requestFocus() }
                                .onFailure { e -> "home-default requestFocus失败: $e".log("FocusRestore") }
                                .onSuccess { "home-default requestFocus成功 row=$row item=$item".log("FocusRestore") }
                        }
                    }
                }
                data.forEachIndexed { index, home ->
                    HomeRow(
                        list = home.animeList,
                        title = home.title,
                        // 元数据行用 0..2，源站行从 100 开始：元数据行异步插入后行号仍然稳定
                        rowIndex = if (index < metadataRowCount) index else 100 + (index - metadataRowCount),
                        lastFocusedRow = lastFocusedRow,
                        lastFocusedItem = lastFocusedItem,
                        itemRequesters = itemRequesters,
                        onItemClicked = onItemClick
                    )
                }
            }

        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GridLayoutTabs(
    data: List<Home>,
    onItemClick: (Anime) -> Unit,
    isActivePage: () -> Boolean = { true },
) {
    val pagerState = rememberPagerState(pageCount = { data.size })
    val scope = rememberCoroutineScope()
    val tabs = remember(data) { data.map { it.title } }
    // 元数据行异步插入会让页签整体后移：按标题记住当前页，插入后回到同一页而不是错位
    var selectedTitle by rememberSaveable { mutableStateOf("") }
    var previousSize by remember { mutableIntStateOf(data.size) }
    LaunchedEffect(pagerState.currentPage) {
        if (data.size == previousSize) {
            data.getOrNull(pagerState.currentPage)?.let { selectedTitle = it.title }
        }
    }
    LaunchedEffect(data.size) {
        if (data.size != previousSize) {
            val target = data.indexOfFirst { it.title == selectedTitle }
            previousSize = data.size
            if (target >= 0 && target != pagerState.currentPage) {
                pagerState.scrollToPage(target)
            }
        }
    }
    PrimaryScrollableTabRow(
        selectedTabIndex = pagerState.currentPage,
        containerColor = Color.Unspecified,
        edgePadding = 0.dp,
        divider = { HorizontalDivider(thickness = 0.5.dp) }
    ) {
        tabs.forEachIndexed { index, title ->
            Tab(
                text = { title },
                selected = pagerState.currentPage == index,
                onClick = {
                    scope.launch { pagerState.scrollToPage(index) }
                },
            )
        }
    }

    HorizontalPager(
        state = pagerState,
        modifier = Modifier.fillMaxSize(),
        beyondViewportPageCount = 1,
    ) { page ->
        val context = LocalContext.current
        val isWideScreen = isWideScreen(context)
        // 判断使用的列数和布局宽度
        val columns = if (isWideScreen) {
            GridCells.Adaptive(minSize = dimensionResource(R.dimen.min_media_card_width))
        } else {
            GridCells.Fixed(3)
        }
        // TV 焦点恢复：记录本页最后聚焦的卡片，从详情页返回时焦点直接回到原卡片
        // （focusRestorer 只管焦点在页内区块间往返，跨导航返回必须手动 requestFocus）
        val lastFocusedIndex = rememberSaveable { mutableIntStateOf(-1) }
        val itemRequesters = remember { mutableMapOf<Int, FocusRequester>() }
        LaunchedEffect(Unit) {
            delay(250) // 等 grid 完成首帧组合，requester 才有附着节点
            // 2.1.1 / 13：外层页签不是本页时不抢焦点（邻页/预取组合）
            if (!isActivePage()) return@LaunchedEffect
            // 邻页也保持组合，多页同时恢复会互相抢焦点；只允许本页是当前显示页时恢复
            if (pagerState.currentPage != page) return@LaunchedEffect
            val saved = lastFocusedIndex.intValue
            val requester = itemRequesters[saved]
            "home-grid page=$page saved=$saved mapSize=${itemRequesters.size} requester=${requester != null}"
                .log("FocusRestore")
            if (saved >= 0) { // -1 表示还没聚焦过；0 现在是有效卡片
                requester?.let {
                    runCatching { it.requestFocus() }
                        .onFailure { e -> "home-grid requestFocus失败: $e".log("FocusRestore") }
                        .onSuccess { "home-grid requestFocus成功 -> index=$saved".log("FocusRestore") }
                }
            }
        }
        LazyVerticalGrid(
            // 返回本页时恢复离开前聚焦的卡片（容器级焦点恢复，不新增可聚焦目标）；
            // 左右边界卡住，防止焦点跳进 HorizontalPager 邻页（切 Tab 走上方 Tab 行）
            modifier = Modifier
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
            itemsIndexed(data[page].animeList) { index, homeItem ->
                val itemRequester = remember(index) { FocusRequester() }
                SideEffect { itemRequesters[index] = itemRequester }
                MediaSmall(
                    image = homeItem.img,
                    label = homeItem.title,
                    onClick = { onItemClick(homeItem) },
                    backupImage = homeItem.imgBackup,
                    fallbackImage = homeItem.imgFallback,
                    lqip = homeItem.lqip,
                    modifier = Modifier
                        .focusRequester(itemRequester)
                        .onFocusChanged {
                            if (it.isFocused) {
                                lastFocusedIndex.intValue = index
                                "home 记录聚焦 index=$index".log("FocusRestore")
                            }
                        }
                        .width(dimensionResource(Res.dimen.media_card_width))
                )
            }
        }
    }
}

@Composable
private fun Tab(
    selected: Boolean,
    text: @Composable () -> String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .padding(8.dp)
            .background(
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f),
                shape = RoundedCornerShape(11.dp)
            )
            .clip(RoundedCornerShape(11.dp))
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = text(),
//            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.align(Alignment.Center)
        )
    }
}

@Composable
fun getBlendedBackgroundColor(): Color {
    return Color(
        ColorUtils.blendARGB(
            MaterialTheme.colorScheme.background.toArgb(),
            MaterialTheme.colorScheme.primaryContainer.toArgb(),
            0.05f
        )
    )
}

private val BackgroundOffset = 48.dp

@Composable
private fun HomeBackgroundSpacer(isWideScreen: Boolean, useGridLayout: Boolean) {
    val size by animateDpAsState(
        targetValue = if (!isWideScreen) {
            if (useGridLayout)
                dimensionResource(Res.dimen.banner_height) - BackgroundOffset
            else
                dimensionResource(Res.dimen.banner_height)
        } else 0.dp,
        animationSpec = tween(400),
        label = "background_padding"
    )
    Spacer(Modifier.size(size))
}

@Composable
fun HomeBackground(
    scrollState: ScrollState,
    useGridLayout: Boolean,
    onSwitchLayout: (Boolean) -> Unit,
) {
    Box {
        val context = LocalContext.current
        var imageUri by rememberPreference(key = KEY_HOME_BACKGROUND_URI, defaultValue = "")

        val launcher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument()
        ) {
            it?.let { uri ->
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
                imageUri = uri.toString()
            }
        }

        AsyncImage(
            model = Uri.parse(imageUri),
            contentDescription = null,
            modifier = Modifier
                .fillMaxWidth()
                .height(dimensionResource(Res.dimen.banner_height))
                .bannerParallax(scrollState),
            contentScale = ContentScale.Crop,
            alignment = Alignment.TopCenter,
            error = painterResource(Res.drawable.background)
        )

        Box(
            modifier = Modifier
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Transparent,
                            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)
                        )
                    )
                )
                .fillMaxWidth()
                .height(dimensionResource(Res.dimen.banner_height))
        )

        val offsetY by animateDpAsState(
            targetValue = if (useGridLayout) -BackgroundOffset else 0.dp,
            animationSpec = tween(400),
            label = "hometile_offset"
        )
        HomeTile(
            modifier = Modifier
                .offset(y = offsetY)
                .align(Alignment.BottomStart),
            useGridLayout = useGridLayout,
            onSwitchGridLayout = onSwitchLayout
        ) {
            launcher.launch(arrayOf("image/*"))
        }
    }
}

/**
 * 首页左上角的标题块（2.1.1 / 08）。
 *
 * - 宽屏/TV：**什么都不显示**——原「当前源名」那行（还是个按了没反应的 clickable 空焦点项）已删，
 *   首页/周表/搜索内容都来自元数据，与源站无关；
 * - 手机非宽屏：保留「动漫」大字（点它选首页背景图）与布局切换按钮。
 */
@Composable
internal fun HomeTile(
    modifier: Modifier = Modifier,
    useGridLayout: Boolean,
    onSwitchGridLayout: (Boolean) -> Unit,
    onClick: () -> Unit = {},
) {
    val isWideScreen = isWideScreen(LocalContext.current)
    if (isWideScreen) return
    Row(
        modifier = modifier
            .fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .padding(
                    start = dimensionResource(Res.dimen.large_padding),
                    bottom = dimensionResource(Res.dimen.medium_padding)
                )
        ) {
            Text(
                text = stringResource(Res.string.lbl_anime),
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                style = MaterialTheme.typography.displayMedium,
                modifier = Modifier.clickable { onClick() }
            )
        }

        LayoutTypeSelector(
            modifier = Modifier
                .padding(end = 24.dp, bottom = 16.dp),
            checked = useGridLayout,
            onCheckedChange = { onSwitchGridLayout(it) }
        )
    }
}

@Composable
fun HomeRow(
    list: List<Anime?>,
    title: String,
    rowIndex: Int,
    lastFocusedRow: MutableState<Int>,
    lastFocusedItem: MutableState<Int>,
    itemRequesters: MutableMap<Long, FocusRequester>,
    onItemClicked: (Anime) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier.fillMaxWidth()) {
        Text(
            text = title,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier
                .padding(start = dimensionResource(Res.dimen.large_padding))
        )

        Spacer(Modifier.size(dimensionResource(Res.dimen.medium_padding)))

        MediaSmallRow(
            mediaList = list,
            content = { homeItem ->
                MediaSmall(
                    image = homeItem?.img,
                    label = homeItem?.title,
                    onClick = {
                        onItemClicked(homeItem!!)
                    },
                    backupImage = homeItem?.imgBackup,
                    fallbackImage = homeItem?.imgFallback,
                    lqip = homeItem?.lqip,
                    modifier = Modifier.width(dimensionResource(Res.dimen.media_card_width))
                )
            },
            contentIndexed = { index, homeItem ->
                val itemRequester = remember(index) { FocusRequester() }
                SideEffect { itemRequesters[rowIndex * 100000L + index] = itemRequester }
                MediaSmall(
                    image = homeItem?.img,
                    label = homeItem?.title,
                    onClick = {
                        onItemClicked(homeItem!!)
                    },
                    backupImage = homeItem?.imgBackup,
                    fallbackImage = homeItem?.imgFallback,
                    lqip = homeItem?.lqip,
                    modifier = Modifier
                        .testTag("home-item-$rowIndex-$index")
                        .focusRequester(itemRequester)
                        // 行首/行尾在卡片本身上取消左右焦点搜索；只挂在 LazyRow 上对子项无效
                        .focusProperties {
                            if (index == 0) left = FocusRequester.Cancel
                            if (index == list.lastIndex) right = FocusRequester.Cancel
                        }
                        .onFocusChanged {
                            if (it.isFocused) {
                                lastFocusedRow.value = rowIndex
                                lastFocusedItem.value = index
                                "home-default 记录 row=$rowIndex item=$index".log("FocusRestore")
                            }
                        }
                        .width(dimensionResource(Res.dimen.media_card_width))
                )
            }
        )
    }
}

@Composable
private fun LayoutTypeSelector(
    modifier: Modifier = Modifier,
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
) {
    Box(
        modifier = modifier
            .background(
                color = MaterialTheme.colorScheme.onBackground,
                shape = CircleShape
            )
    ) {
        val offset by animateDpAsState(
            targetValue = if (!checked) 0.dp else 40.dp,
            label = "media_switch"
        )

        Box(
            modifier = Modifier
                .padding(dimensionResource(Res.dimen.media_type_selector_padding))
                .size(dimensionResource(Res.dimen.media_type_choice_size))
                .offset { IntOffset(x = offset.roundToPx(), y = 0) }
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.background)
        )

        Row(
            modifier = Modifier
                .height(dimensionResource(Res.dimen.media_type_selector_height))
                .width(dimensionResource(Res.dimen.media_type_selector_width))
                .padding(dimensionResource(Res.dimen.media_type_selector_padding)),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            repeat(2) { index ->
                val selectedIndex = if (!checked) 0 else 1
                IconButton(
                    onClick = { if (selectedIndex != index) onCheckedChange?.invoke(!checked) },
                    modifier = Modifier.requiredWidth(dimensionResource(Res.dimen.media_type_choice_size))
                ) {
                    Icon(
                        imageVector = if (index == 0) Icons.Rounded.PlayArrow else ImageVector.vectorResource(
                            id = Res.drawable.manga
                        ),
                        tint = animateColorAsState(
                            targetValue = if (selectedIndex == index) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.background,
                            animationSpec = tween(400),
                            label = "icon_color"
                        ).value,
                        contentDescription = stringResource(
                            if (index == 0) Res.string.lbl_video else Res.string.lbl_manga
                        ),
                    )
                }
            }
        }
    }
}
