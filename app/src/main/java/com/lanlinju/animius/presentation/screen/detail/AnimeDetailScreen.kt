package com.lanlinju.animius.presentation.screen.detail

import android.content.res.Configuration
import android.graphics.Bitmap
import android.text.Html
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.lanlinju.animius.R
import com.lanlinju.animius.domain.model.Anime
import com.lanlinju.animius.domain.model.AnimeDetail
import com.lanlinju.animius.domain.model.Download
import com.lanlinju.animius.domain.model.DownloadDetail
import com.lanlinju.animius.domain.model.Episode
import com.lanlinju.animius.domain.model.Favourite
import com.lanlinju.animius.presentation.component.LoadingIndicator
import com.lanlinju.animius.presentation.component.MediaSmall
import com.lanlinju.animius.presentation.component.MediaSmallRow
import com.lanlinju.animius.presentation.component.ScrollableText
import com.lanlinju.animius.presentation.component.StateHandler
import com.lanlinju.animius.presentation.component.TranslucentStatusBarLayout
import com.lanlinju.animius.presentation.component.WarningMessage
import com.lanlinju.animius.presentation.component.tvFocus
import com.lanlinju.animius.presentation.navigation.PlayerParameters
import com.lanlinju.animius.util.CROSSFADE_DURATION
import com.lanlinju.animius.util.KEY_DYNAMIC_IMAGE_COLOR
import com.lanlinju.animius.util.SettingsPreferences
import com.lanlinju.animius.util.SourceHolder
import com.lanlinju.animius.util.SourceMode
import com.lanlinju.animius.util.bannerParallax
import com.lanlinju.animius.util.dynamicColorOf
import com.lanlinju.animius.util.isAndroidTV
import com.lanlinju.animius.util.isWideScreen
import com.lanlinju.animius.util.rememberPreference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import com.lanlinju.animius.R as Res

@Composable
fun AnimeDetailScreen(
    viewModel: AnimeDetailViewModel = hiltViewModel(),
    onBackClick: () -> Unit,
    onRelatedAnimeClick: (detailUrl: String, mode: SourceMode) -> Unit,
    onNavigateToMetadataDetail: (metadataId: Long, title: String) -> Unit,
    onNavigateToVideoPlay: (parameters: String) -> Unit,
    onNavigateToSearchWithQuery: (String) -> Unit = {},
) {
    val scrollState = rememberScrollState()
    val bannerHeight = dimensionResource(Res.dimen.banner_height)

    val animeDetailState by viewModel.metadataDetailState.collectAsStateWithLifecycle()
    val isFavourite by viewModel.isFavourite.collectAsStateWithLifecycle()
    val sourceInfo by viewModel.sourceInfo.collectAsStateWithLifecycle()
    // 显式骨架标志（M2）：不再用 episodes.isEmpty() 推断骨架——源站入口/手机的零剧集详情
    // （Age 的 PV-only 线路、通道全空）也会是空剧集，那时必须保持原有剧集区逻辑
    val isSkeleton by viewModel.isSkeleton.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // 按「有没有骨架内容」分支：
    // - 有骨架（TV 元数据详情）→ state 是 Success，下面直接渲染整页 + 剧集区占位；
    // - 无骨架（源站入口 / 手机平板）→ 仍是 Loading 转圈 / Error 警告，行为与 tv.6 一致。
    StateHandler(
        state = animeDetailState,
        onLoading = { ResolvingIndicator(sourceInfo) },
        onFailure = {
            val resolveFailed = viewModel.isMetadataDetail && sourceInfo is SourceInfoState.Failed
            val detailText = when (val info = sourceInfo) {
                is SourceInfoState.Failed ->
                    stringResource(Res.string.source_resolve_failed_detail, info.attempts) +
                        "：" + info.reason

                else -> it.error?.message ?: stringResource(id = R.string.unknown_error)
            }
            WarningMessage(
                textId = if (resolveFailed) {
                    Res.string.source_resolve_failed
                } else {
                    Res.string.txt_empty_result
                },
                extraText = detailText,
                onRetryClick = { viewModel.retry() },
                secondaryTextId = if (resolveFailed) {
                    Res.string.source_search_manually
                } else {
                    null
                },
                onSecondaryClick = if (resolveFailed) {
                    { onNavigateToSearchWithQuery(viewModel.searchTitle) }
                } else {
                    null
                },
            )
        }
    ) { resource ->
        resource.data?.let { animeDetail ->
            TranslucentStatusBarLayout(
                scrollState = scrollState,
                distanceUntilAnimated = bannerHeight
            ) {
                var reverseList by rememberSaveable { mutableStateOf(false) }
                var showBottomSheet by remember { mutableStateOf(false) }
                var showChannelSelectorDialog by remember { mutableStateOf(false) }
                var showDownloadBottomSheet by remember { mutableStateOf(false) }
                // 1000+ 集分段（海贼王这类）：每段 100 集，默认定位到续播位置所在段
                var segmentIndex by rememberSaveable { mutableIntStateOf(0) }
                var segmentInitialized by rememberSaveable { mutableStateOf(false) }
                var showSegmentDialog by remember { mutableStateOf(false) }
                val segmentSize = 100
                val episodeCount = animeDetail.episodes.size
                val segmentCount = if (episodeCount <= 0) 1 else (episodeCount + segmentSize - 1) / segmentSize
                val segmentStart = segmentIndex.coerceIn(0, segmentCount - 1) * segmentSize
                val segmentLabel = if (segmentCount > 1) {
                    stringResource(
                        Res.string.episode_segment_summary,
                        segmentStart + 1,
                        minOf(segmentStart + segmentSize, episodeCount),
                        episodeCount,
                    )
                } else {
                    null
                }
                LaunchedEffect(episodeCount, animeDetail.lastPosition) {
                    if (!segmentInitialized && episodeCount > 0) {
                        val position = animeDetail.lastPosition.coerceAtLeast(0)
                        segmentIndex = (position / segmentSize).coerceIn(0, segmentCount - 1)
                        segmentInitialized = true
                    }
                }

                val background = Color(
                    ColorUtils.blendARGB(
                        MaterialTheme.colorScheme.background.toArgb(),
                        MaterialTheme.colorScheme.primaryContainer.toArgb(),
                        0.05f
                    )
                )

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(background)
                        .verticalScroll(scrollState)
                ) {

                    val isDynamicImageColor by rememberPreference(
                        key = KEY_DYNAMIC_IMAGE_COLOR,
                        defaultValue = true
                    )

                    AnimeBanner(
                        imageUrl = animeDetail.img,
                        tintColor = { Color(0).copy(alpha = 0.25f) },
                        modifier = Modifier
                            .height(bannerHeight)
                            .fillMaxWidth()
                            .bannerParallax(scrollState)
                    )

                    val isTv = remember { isAndroidTV(context) }

                    // 骨架态 detailUrl 还空着：此时收藏会写入 detailUrl="" 的 Favourite（从收藏页
                    // 点开只带空地址 → metadataId=0、标题空 → 永久 Error），下载 sheet 也是空的。
                    // 所以两个入口在骨架态禁用（灰显、位置不变），完整态行为不变。
                    val canUseSourceActions =
                        !isSkeleton && AnimeDetailState.canUseSourceActions(viewModel.detailUrl)

                    // TV 上进详情页：焦点落在"上次看的那集"按钮（无历史=第 1 集），
                    // 按确定即可直接续播；但焦点会把整页拖到剧集行，所以延迟把整页
                    // 滚回顶部——标题/封面信息照常可见，焦点位置不变（P2-2 用户方案）。
                    // 剧集从空变非空时再滚一次：AnimeEpisodes 的 requestFocus 会 bringIntoView
                    // 把页面从顶部拉到剧集行，不补这一下就会"先到顶部、几秒后又跳下去"。
                    val hasEpisodes = animeDetail.episodes.isNotEmpty()
                    LaunchedEffect(isTv, hasEpisodes) {
                        if (!isTv) return@LaunchedEffect
                        delay(500) // 等剧集按钮完成聚焦与 bringIntoView 滚动
                        runCatching { scrollState.scrollTo(0) }
                    }

                    TopAppBar(
                        detailUrl = viewModel.detailUrl,
                        baseUrl = SourceHolder.getSource(viewModel.mode).baseUrl,
                        canDownload = canUseSourceActions,
                        onBackClick = onBackClick,
                        onSearchClick = { onNavigateToSearchWithQuery(viewModel.searchTitle) },
                        onDownloadClick = { showDownloadBottomSheet = true }
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(top = bannerHeight)
                            .background(background),
                        verticalArrangement = Arrangement.spacedBy(dimensionResource(Res.dimen.large_padding))
                    ) {
                        AnimeDetails(
                            title = animeDetail.title,
                            description = Html
                                .fromHtml(animeDetail.desc, Html.FROM_HTML_MODE_COMPACT)
                                .toString(),
                            sourceLabel = sourceLabel(sourceInfo),
                            modifier = Modifier
                                .padding(
                                    start = dimensionResource(Res.dimen.large_padding)
                                            + dimensionResource(Res.dimen.media_card_width)
                                            + dimensionResource(Res.dimen.large_padding),
                                    top = dimensionResource(Res.dimen.medium_padding),
                                    end = dimensionResource(Res.dimen.large_padding)
                                )
                                .height(
                                    WindowInsets.statusBars
                                        .asPaddingValues()
                                        .calculateTopPadding()
                                            + dimensionResource(Res.dimen.media_card_top_padding)
                                            + dimensionResource(Res.dimen.media_card_height)
                                            - dimensionResource(Res.dimen.banner_height)
                                            - dimensionResource(Res.dimen.medium_padding)
                                )
                        )

                        AnimeGenres(
                            genres = animeDetail.tags,
                            contentPadding = PaddingValues(
                                start = dimensionResource(Res.dimen.large_padding) + if (
                                    LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
                                ) {
                                    WindowInsets.displayCutout.asPaddingValues()
                                        .calculateLeftPadding(LayoutDirection.Ltr)
                                } else 0.dp,
                                end = dimensionResource(Res.dimen.large_padding)
                            ),
                            color = MaterialTheme.colorScheme.inversePrimary
                        )

                        Box {
                            // M2：只认显式骨架标志。零剧集详情（源站入口 / 手机）episodes 也是空的，
                            // 但那时不是骨架，必须继续走原剧集区（线路/反转/更多 不能消失）
                            val showPlaceholder = AnimeDetailState.isEpisodePlaceholder(
                                skeleton = isSkeleton,
                                hasDetail = animeDetailState.data != null,
                            )
                            if (showPlaceholder) {
                                // 骨架态 / 选源失败：剧集区用可聚焦占位承接焦点，
                                // 避免遥控器焦点落到返回按钮（用户 2026-10-21 的误触问题）
                                EpisodeMatchPlaceholder(
                                    state = sourceInfo,
                                    contentPadding = PaddingValues(
                                        start = dimensionResource(Res.dimen.large_padding) + if (
                                            LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
                                        ) {
                                            WindowInsets.displayCutout.asPaddingValues()
                                                .calculateLeftPadding(LayoutDirection.Ltr)
                                        } else 0.dp,
                                        end = dimensionResource(Res.dimen.large_padding)
                                    ),
                                    onRetryClick = { viewModel.retry() },
                                    onSearchClick = { onNavigateToSearchWithQuery(viewModel.searchTitle) },
                                )
                            } else if (animeDetail.episodes.isEmpty()) {
                                // 该源条目没有可播剧集（例如所有线路都是分享页）：
                                // 给明确提示 + 去搜索，避免出现「空剧集区、只剩控制条」让人以为卡住
                                WarningMessage(
                                    textId = Res.string.source_no_episodes,
                                    onRetryClick = { viewModel.retry() },
                                    secondaryTextId = Res.string.source_search_manually,
                                    onSecondaryClick = {
                                        onNavigateToSearchWithQuery(viewModel.searchTitle)
                                    },
                                )
                            } else {
                                AnimeEpisodes(
                                    episodes = animeDetail.episodes,
                                    lastPosition = animeDetail.lastPosition,
                                    contentPadding = PaddingValues(
                                        start = dimensionResource(Res.dimen.large_padding) + if (
                                            LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
                                        ) {
                                            WindowInsets.displayCutout.asPaddingValues()
                                                .calculateLeftPadding(LayoutDirection.Ltr)
                                        } else 0.dp,
                                        end = dimensionResource(Res.dimen.large_padding)
                                    ),
                                    reverseList = reverseList,
                                    segmentStart = segmentStart,
                                    segmentSize = segmentSize,
                                    onEpisodeClick = { index, episode ->
                                        handleEpisodeSelection(
                                            index, episode, animeDetail,
                                            viewModel, scope, reverseList, onNavigateToVideoPlay
                                        )
                                    }
                                )

                                EpisodeListControl(
                                    modifier = Modifier.align(Alignment.BottomEnd),
                                    channelIndex = animeDetail.channelIndex,
                                    isShowChannel = animeDetail.channels.size > 1,
                                    onReverseClick = {
                                        reverseList = !reverseList
                                        // 反转后显示顺序变了：回到第 1 段，避免段号语义混乱
                                        segmentIndex = 0
                                        segmentInitialized = true
                                    },
                                    onMoreClick = { showBottomSheet = true },
                                    onChannelClick = { showChannelSelectorDialog = true },
                                    segmentLabel = segmentLabel,
                                    onSegmentClick = if (segmentCount > 1) {
                                        { showSegmentDialog = true }
                                    } else {
                                        null
                                    },
                                    onLatestClick = if (segmentCount > 1) {
                                        { segmentIndex = segmentCount - 1 }
                                    } else {
                                        null
                                    },
                                )
                            }
                        }

                        // 元数据相关推荐点进同一条元数据链路；源站相关推荐保持原行为
                        if (animeDetail.relatedAnimes.isNotEmpty()) {
                            AnimeRelated(
                                animes = animeDetail.relatedAnimes,
                                contentPadding = PaddingValues(horizontal = dimensionResource(Res.dimen.large_padding)),
                                onRelatedAnimeClick = {
                                    if (it.metadataId > 0) {
                                        onNavigateToMetadataDetail(it.metadataId, it.title)
                                    } else {
                                        onRelatedAnimeClick(it.detailUrl, viewModel.mode)
                                    }
                                }
                            )
                        }
                    }

                    // 集数分段选择（1000+ 集：海贼王这类按 100 集一段跳转）
                    if (showSegmentDialog) {
                        EpisodeSegmentDialog(
                            episodeCount = episodeCount,
                            segmentSize = segmentSize,
                            currentIndex = segmentIndex,
                            onSelect = { index ->
                                segmentIndex = index
                                showSegmentDialog = false
                            },
                            onDismiss = { showSegmentDialog = false },
                        )
                    }

                    Box(
                        modifier = Modifier
                            .statusBarsPadding()
                            .padding(
                                top = dimensionResource(Res.dimen.media_card_top_padding),
                                start = dimensionResource(Res.dimen.large_padding),
                                end = dimensionResource(Res.dimen.large_padding)
                            )
                    ) {
                        MediaSmall(
                            image = animeDetail.img,
                            label = null,
                            onClick = {},
                            enabled = false,
                            backupImage = animeDetail.imgBackup,
                            fallbackImage = animeDetail.imgFallback,
                            lqip = animeDetail.imgLqip,
                            modifier = Modifier.width(dimensionResource(Res.dimen.media_card_width)),
                            onSuccess = { bitmap ->
                                if (isDynamicImageColor) {
                                    scope.launch {
                                        val newBitmap =
                                            bitmap.copy(Bitmap.Config.ARGB_8888, true)
                                        dynamicColorOf(newBitmap)?.let {
                                            SettingsPreferences.applyImageColor(it.toArgb())
                                        }
                                    }
                                }
                            }
                        )

                        FavouriteIcon(
                            isFavourite = isFavourite,
                            animeDetail = animeDetail,
                            viewModel = viewModel,
                            // 骨架态 detailUrl 为空：写入的是坏收藏（点开进死路）→ 禁用但保留位置
                            enabled = canUseSourceActions,
                        )
                    }

                    if (showBottomSheet) {
                        EpisodeBottomSheet(
                            episodes = animeDetail.episodes,
                            reverseList = reverseList,
                            lastPosition = animeDetail.lastPosition,
                            onDismissRequest = { showBottomSheet = false },
                            onEpisodeClick = { index, episode ->
                                handleEpisodeSelection(
                                    index, episode, animeDetail,
                                    viewModel, scope, reverseList, onNavigateToVideoPlay
                                )
                            }
                        )
                    }

                    if (showDownloadBottomSheet) {
                        val episodes =
                            viewModel.handleDownloadedEpisode(animeDetail.episodes)
                                .collectAsState(emptyList())
                        DownloadBottomSheet(
                            episodes = episodes.value,
                            reverseList = reverseList,
                            lastPosition = animeDetail.lastPosition,
                            onDismissRequest = { showDownloadBottomSheet = false },
                            onDownloadClick = { index, episode ->

                                val path =
                                    viewModel.getDefaultDownloadPath(
                                        animeDetail.title,
                                        episode.name,
                                        context
                                    )

                                val downloadDetail = DownloadDetail(
                                    title = episode.name,
                                    imgUrl = animeDetail.img,
                                    dramaNumber = index,
                                    path = path,
                                    downloadUrl = "" // 在viewModel中获取视频下载地址
                                )
                                val download = Download(
                                    title = animeDetail.title,
                                    detailUrl = viewModel.detailUrl,
                                    imgUrl = animeDetail.img,
                                    downloadDetails = listOf(downloadDetail),
                                    sourceMode = viewModel.mode
                                )
                                viewModel.addDownload(download, episode.url, File(path))
                            }
                        )
                    }

                    if (showChannelSelectorDialog) {
                        ChannelSelectorDialog(
                            onDismissRequest = { showChannelSelectorDialog = false },
                            onChannelClick = { i, l ->
                                showChannelSelectorDialog = false
                                viewModel.onChannelClick(i, l)
                            },
                            channels = animeDetail.channels,
                            channelIndex = animeDetail.channelIndex,
                        )
                    }
                }
            }
        }
    }
}

/** 元数据详情加载中：显示「正在查找可用源（n/6）」 */
@Composable
private fun ResolvingIndicator(state: SourceInfoState) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        LoadingIndicator()
        if (state is SourceInfoState.Resolving) {
            Spacer(Modifier.height(12.dp))
            val text = if (state.total > 0) {
                stringResource(
                    Res.string.source_resolving,
                    state.index,
                    state.total,
                    state.mode?.name.orEmpty(),
                )
            } else {
                stringResource(Res.string.source_resolving_start)
            }
            Text(
                text = text,
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/**
 * 「播放源：X · 站点标题：Y」。
 *
 * 站点标题始终显示（用户 2026-10-22）：这是判断「匹配的是不是同一部番」最直观的信息，
 * 不能因为和元数据标题一样就藏起来。
 */
@Composable
private fun sourceLabel(state: SourceInfoState): String? = when (state) {
    is SourceInfoState.Ready -> {
        val siteTitle = state.siteTitle
        if (siteTitle.isNotBlank()) {
            stringResource(Res.string.source_label_with_site_title, state.mode.name, siteTitle)
        } else {
            stringResource(Res.string.source_label, state.mode.name)
        }
    }

    else -> null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TopAppBar(
    detailUrl: String = "",
    baseUrl: String = "",
    canDownload: Boolean = true,
    onBackClick: () -> Unit,
    onSearchClick: () -> Unit,
    onDownloadClick: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    TopAppBar(
        title = { },
        navigationIcon = {
            IconButton(
                modifier = Modifier.tvFocus(shape = CircleShape),
                onClick = onBackClick
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(id = R.string.back),
                    tint = Color.White.copy(alpha = 0.85f)
                )
            }
        },
        actions = {
            // 文字按钮比图标直观（用户 2026-10-22）：匹配错了/想换片源时点这里，
            // 带着当前标题进聚合搜索；成功/失败两种状态都保留这个入口
            TextButton(
                modifier = Modifier.tvFocus(shape = CircleShape),
                onClick = onSearchClick
            ) {
                Text(
                    text = stringResource(id = R.string.detail_search_hint),
                    color = Color.White.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            Box {
                IconButton(
                    modifier = Modifier.tvFocus(shape = CircleShape),
                    onClick = { expanded = true }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = stringResource(id = R.string.more),
                        tint = Color.White.copy(alpha = 0.85f)
                    )
                }

                DropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false }
                ) {
                    DropdownMenuItem(
                        // 骨架态没有 detailUrl：下载条目灰显不可点，避免打开空的下载 sheet
                        enabled = canDownload,
                        text = { Text(stringResource(id = R.string.download)) },
                        onClick = {
                            expanded = false
                            onDownloadClick()
                        },
                        leadingIcon = {
                            Icon(
                                Icons.AutoMirrored.Rounded.ArrowForward,
                                modifier = Modifier
                                    .size(24.dp)
                                    .rotate(90f),
                                contentDescription = stringResource(id = R.string.download)
                            )
                        }
                    )
                    val uriHandler = LocalUriHandler.current
                    DropdownMenuItem(
                        text = { Text(stringResource(id = R.string.website_address)) },
                        onClick = {
                            expanded = false
                            // 详情请求成功后会回写实际可用域名到 detailUrl（含 http）；
                            // 未回写（如源不支持）时用当前详情源的 baseUrl 拼相对路径
                            val url =
                                if (detailUrl.contains("http")) detailUrl
                                else "${baseUrl.trimEnd('/')}/${detailUrl.trimStart('/')}"
                            uriHandler.openUri(url)
                        },
                        leadingIcon = {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_domain),
                                contentDescription = stringResource(id = R.string.website_address)
                            )
                        }
                    )
                }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
    )
}

@Composable
private fun FavouriteIcon(
    isFavourite: Boolean,
    animeDetail: AnimeDetail,
    viewModel: AnimeDetailViewModel,
    enabled: Boolean = true,
) {
    val context = LocalContext.current
    val msg = stringResource(
        id = if (!isFavourite) Res.string.add_favourite else Res.string.remove_favourite
    )

    IconButton(
        enabled = enabled,
        modifier = Modifier.tvFocus(shape = CircleShape),
        colors = IconButtonDefaults.iconButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(
                alpha = if (enabled) 0.45f else 0.2f
            )
        ),
        onClick = {
            val favourite = Favourite(
                animeDetail.title,
                viewModel.detailUrl,
                animeDetail.img,
                sourceMode = viewModel.mode
            )
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            viewModel.favourite(favourite)
        }) {
        Icon(
            if (isFavourite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            contentDescription = stringResource(id = Res.string.favourite),
            tint = if (enabled) {
                MaterialTheme.colorScheme.primary
            } else {
                // 骨架态灰显：保留位置不跳动，但明显不可点
                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
            },
        )
    }
}

@Composable
fun AnimeBanner(
    imageUrl: String?,
    tintColor: () -> Color,
    modifier: Modifier = Modifier
) {
    if (!imageUrl.isNullOrEmpty()) {
        AsyncImage(
            model = ImageRequest.Builder(LocalContext.current)
                .data(imageUrl)
                .crossfade(CROSSFADE_DURATION)
                .build(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            error = painterResource(Res.drawable.background),
            modifier = modifier
                .blur(if (isWideScreen(LocalContext.current)) 24.dp else 0.dp),
            alignment = Alignment.Center,
            colorFilter = ColorFilter.tint(
                color = tintColor(),
                blendMode = BlendMode.SrcAtop
            )
        )
    } else {
        Image(
            painter = painterResource(Res.drawable.background),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = modifier,
            alignment = Alignment.TopCenter,
            colorFilter = ColorFilter.tint(
                color = tintColor(),
                blendMode = BlendMode.SrcAtop
            )
        )
    }
}

@Composable
fun AnimeDetails(
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    sourceLabel: String? = null,
) {
    Column(modifier) {
        Text(
            text = title,
            color = MaterialTheme.colorScheme.onBackground,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis
        )

        if (!sourceLabel.isNullOrBlank()) {
            Text(
                text = sourceLabel,
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(vertical = 4.dp),
            )
        }

        ScrollableText(text = description)
    }
}


@Composable
fun AnimeGenres(
    genres: List<String>,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues,
    color: Color = MaterialTheme.colorScheme.primaryContainer
) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(
            dimensionResource(Res.dimen.medium_padding)
        ),
        contentPadding = contentPadding,
        modifier = modifier
    ) {
        items(genres) { genre ->
            SuggestionChip(
                modifier = Modifier.tvFocus(shape = CircleShape),
                label = {
                    Text(
                        text = genre.uppercase(),
                        color = MaterialTheme.colorScheme.onBackground,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(
                            vertical = dimensionResource(Res.dimen.small_padding)
                        )
                    )
                },
                onClick = { },
                shape = CircleShape,
                colors = SuggestionChipDefaults.suggestionChipColors(
                    containerColor = color.copy(alpha = 0.25f)
                ),
                border = SuggestionChipDefaults.suggestionChipBorder(
                    enabled = true,
                    borderColor = Color.Transparent
                ),
            )
        }
    }
}

/**
 * 剧集区占位（骨架态 / 选源失败）。
 *
 * 骨架态先渲染元数据页面，剧集还没到——此时页面上若没有可聚焦元素，TV 焦点会落到
 * `TopAppBar` 的返回按钮上，用户下意识按 OK 会直接退出详情页（2026-10-21 用户提出）。
 * 所以这里放一个**真正的 Button**：它内部的 clickable 本身就是焦点目标，按 OK 不导航、
 * 不收藏，只把进度文案刷新一下（短暂高亮）。
 *
 * 红线：Button 内部不得再挂 `focusable`，否则双焦点、第一下确定被吞。
 * 高度与真实剧集行一致（同样的 FilledTonalButton + bodyMedium + 垂直 small_padding），
 * 剧集出现时页面不跳动；剧集出现后本占位消失，由 `AnimeEpisodes` 按 `lastPosition` 聚焦。
 */
@Composable
private fun EpisodeMatchPlaceholder(
    state: SourceInfoState,
    contentPadding: PaddingValues,
    onRetryClick: () -> Unit,
    onSearchClick: () -> Unit,
) {
    val context = LocalContext.current
    val isTv = remember { isAndroidTV(context) }
    val failed = state is SourceInfoState.Failed
    val focusRequester = remember { FocusRequester() }

    // 骨架态焦点必须落在剧集区；失败态换到「重试」按钮上，同样不停在返回按钮
    LaunchedEffect(failed) {
        if (!isTv) return@LaunchedEffect
        delay(100)
        runCatching { focusRequester.requestFocus() }
    }

    if (failed) {
        Column(
            modifier = Modifier.padding(contentPadding),
            verticalArrangement = Arrangement.spacedBy(dimensionResource(Res.dimen.small_padding)),
        ) {
            Text(
                text = stringResource(
                    Res.string.source_matching_placeholder_failed,
                    (state as SourceInfoState.Failed).reason,
                ),
                color = MaterialTheme.colorScheme.onBackground,
                style = MaterialTheme.typography.bodyMedium,
                // 卡 §5-6：每个源的原因都要能看到。6 个源（如「Skr: 搜索无匹配；…」）在
                // 电视上约 3 行，原来 maxLines=3 会被省略号截掉后几个源
                maxLines = 6,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(dimensionResource(Res.dimen.small_padding)),
            ) {
                TextButton(
                    modifier = Modifier
                        .tvFocus(shape = CircleShape)
                        .focusRequester(focusRequester),
                    onClick = onRetryClick,
                ) {
                    Text(text = stringResource(Res.string.retry))
                }
                TextButton(
                    modifier = Modifier.tvFocus(shape = CircleShape),
                    onClick = onSearchClick,
                ) {
                    Text(text = stringResource(Res.string.source_search_manually))
                }
            }
        }
    } else {
        var flash by remember { mutableStateOf(false) }
        LaunchedEffect(flash) {
            if (flash) {
                delay(600)
                flash = false
            }
        }

        val label = when (state) {
            is SourceInfoState.ResolvingConcurrent -> stringResource(
                Res.string.source_resolving_concurrent,
                state.concurrency,
                state.tried,
                state.total,
            )

            is SourceInfoState.Resolving -> if (state.total > 0) {
                stringResource(Res.string.source_matching_placeholder, state.index, state.total)
            } else {
                stringResource(Res.string.source_matching_placeholder_start)
            }

            else -> stringResource(Res.string.source_matching_placeholder_start)
        }

        Row(modifier = Modifier.padding(contentPadding)) {
            FilledTonalButton(
                // 按 OK 只刷新进度文案（短暂高亮），不导航、不收藏
                onClick = { flash = true },
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(
                        alpha = if (flash) 0.85f else 0.5f
                    )
                ),
                modifier = Modifier.run {
                    if (isTv) {
                        tvFocus(shape = CircleShape)
                            .clip(CircleShape)
                            .focusRequester(focusRequester)
                    } else this
                }
            ) {
                Text(
                    text = label,
                    color = MaterialTheme.colorScheme.onBackground,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(
                        vertical = dimensionResource(Res.dimen.small_padding)
                    )
                )
            }
        }
    }
}

@Composable
fun AnimeEpisodes(
    episodes: List<Episode>,
    lastPosition: Int,
    modifier: Modifier = Modifier,
    reverseList: Boolean,
    contentPadding: PaddingValues,
    color: Color = MaterialTheme.colorScheme.secondaryContainer,
    /** 分段：只渲染 [segmentStart, segmentStart + segmentSize) 这一段（1000+ 集用） */
    segmentStart: Int = 0,
    segmentSize: Int = Int.MAX_VALUE,
    onEpisodeClick: (index: Int, episode: Episode) -> Unit
) {
    val display = if (!reverseList) episodes else episodes.reversed()
    val visible = display.drop(segmentStart).take(segmentSize)

    val scrollState = rememberLazyListState(
        initialFirstVisibleItemIndex = if (lastPosition < 3) 0 else lastPosition,
        initialFirstVisibleItemScrollOffset = if (lastPosition < 3) 0 else -200
    )

    // 切换分段后回到段首；续播位置落在当前段时定位到那一集
    LaunchedEffect(segmentStart, reverseList) {
        val target = if (lastPosition in segmentStart until segmentStart + segmentSize) {
            lastPosition - segmentStart
        } else {
            0
        }
        runCatching { scrollState.scrollToItem(target.coerceIn(0, (visible.size - 1).coerceAtLeast(0))) }
    }

    val isAndroidTV = isAndroidTV(LocalContext.current)

    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(dimensionResource(Res.dimen.medium_padding)),
        contentPadding = contentPadding,
        modifier = modifier,
        state = scrollState
    ) {
        itemsIndexed(visible) { localIndex, episode ->
            val focusRequester = remember { FocusRequester() }
            FilledTonalButton(
                onClick = { onEpisodeClick(segmentStart + localIndex, episode) },
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = color.copy(0.5f)),
                modifier = Modifier.run {
                    if (isAndroidTV) {
                        // TV 分支不得再手挂 indication/hoverable/focusable：
                        // Button 内部 clickable 本身就是焦点目标，重复挂会造出第二个
                        // "只有焦点、没有点击"的节点，把第一下确定吃掉（方案 P1-5）
                        tvFocus(shape = CircleShape)
                            .clip(CircleShape)
                            .focusRequester(focusRequester)
                    } else this
                }
            ) {
                Text(
                    text = episode.name,
                    color = if (episode.isPlayed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(
                        vertical = dimensionResource(Res.dimen.small_padding)
                    )
                )
            }

            LaunchedEffect(Unit) {
                if (segmentStart + localIndex == lastPosition && isAndroidTV) {
                    focusRequester.requestFocus()
                }
            }
        }
    }
}

private fun handleEpisodeSelection(
    index: Int,
    episode: Episode,
    animeDetail: AnimeDetail,
    viewModel: AnimeDetailViewModel,
    scope: CoroutineScope,
    reverseList: Boolean,
    onNavigateToVideoPlay: (String) -> Unit
) {
    with(animeDetail) {
        // 创建并立即添加历史记录
        viewModel.addHistory(animeDetail, episode)

        scope.launch {
            PlayerParameters.serialize(
                title = title,
                episodeIndex = index,
                episodes = episodes.conditionalReverse(reverseList),
                mode = viewModel.mode,
                // 元数据点播：取不到播放地址时自动换源；源站入口保持原行为
                autoSource = viewModel.isMetadataDetail,
                originalTitle = viewModel.originalTitle,
                aliases = viewModel.aliases,
                metadataId = viewModel.metadataId,
            ).let(onNavigateToVideoPlay)
        }
    }
}

// 扩展函数：根据条件反转列表
private fun List<Episode>.conditionalReverse(reverse: Boolean) =
    if (reverse) reversed() else this

@Composable
private fun EpisodeListControl(
    modifier: Modifier = Modifier,
    channelIndex: Int,
    isShowChannel: Boolean,
    onReverseClick: () -> Unit,
    onMoreClick: () -> Unit,
    onChannelClick: () -> Unit,
    segmentLabel: String? = null,
    onSegmentClick: (() -> Unit)? = null,
    onLatestClick: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .offset(y = dimensionResource(id = Res.dimen.large_padding) + 6.dp)
            .padding(
                top = dimensionResource(id = Res.dimen.small_padding),
                end = dimensionResource(id = Res.dimen.small_padding)
            ),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isShowChannel) {
            Text(
                modifier = Modifier
                    .tvFocus(shape = CircleShape)
                    .clickable(onClick = onChannelClick),
                text = stringResource(Res.string.channel_number, channelIndex + 1),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelMedium
            )

            Spacer(modifier = Modifier.size(12.dp))
        }
        Text(
            modifier = Modifier
                .tvFocus(shape = CircleShape)
                .clickable(onClick = onReverseClick),
            text = stringResource(id = Res.string.reverse_list),
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.labelMedium
        )

        // 1000+ 集（海贼王这类）：直接跳到最后一集 / 按 100 集分段，省得一路翻
        if (onLatestClick != null) {
            Spacer(modifier = Modifier.size(12.dp))
            Text(
                modifier = Modifier
                    .tvFocus(shape = CircleShape)
                    .clickable(onClick = onLatestClick),
                text = stringResource(id = Res.string.jump_latest_episode),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelMedium
            )
        }

        if (onSegmentClick != null && segmentLabel != null) {
            Spacer(modifier = Modifier.size(12.dp))
            Text(
                modifier = Modifier
                    .tvFocus(shape = CircleShape)
                    .clickable(onClick = onSegmentClick),
                text = segmentLabel,
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelMedium
            )
        }

        Spacer(modifier = Modifier.size(12.dp))

        Row(
            modifier = Modifier
                .tvFocus(shape = CircleShape)
                .clickable(onClick = onMoreClick),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(id = Res.string.more_episodes),
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelMedium
            )
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = stringResource(id = Res.string.more_episodes),
                tint = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
fun AnimeRelated(
    animes: List<Anime>,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
    onRelatedAnimeClick: (Anime) -> Unit
) {
    Column(modifier) {
        Text(
            text = stringResource(Res.string.lbl_related_anime),
            color = MaterialTheme.colorScheme.onBackground,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier
                .padding(contentPadding)
        )

        Spacer(Modifier.size(dimensionResource(Res.dimen.medium_padding)))

        MediaSmallRow(
            mediaList = animes
        ) { anime ->
            MediaSmall(
                image = anime.img,
                label = anime.title,
                onClick = { onRelatedAnimeClick(anime) },
                backupImage = anime.imgBackup,
                fallbackImage = anime.imgFallback,
                lqip = anime.lqip,
                modifier = Modifier.width(dimensionResource(Res.dimen.media_card_width))
            )
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun EpisodeBottomSheet(
    episodes: List<Episode>,
    reverseList: Boolean,
    lastPosition: Int,
    onDismissRequest: () -> Unit,
    onEpisodeClick: (index: Int, episode: Episode) -> Unit,
    isDownload: Boolean = false,
    onDownloadClick: (index: Int, episode: Episode) -> Unit = { _, _ -> },
) {
    val sheetState = rememberModalBottomSheetState()

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            horizontalArrangement = Arrangement.spacedBy(dimensionResource(id = Res.dimen.small_padding)),
            contentPadding = PaddingValues(horizontal = dimensionResource(id = Res.dimen.small_padding)),
            state = rememberLazyGridState(initialFirstVisibleItemIndex = lastPosition, -100)
        ) {
            if (isDownload) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(stringResource(id = R.string.download_episode))
                }
            }
            itemsIndexed(
                items = if (!reverseList) episodes else episodes.reversed(),
                key = { _, e -> e.url }) { index, episode ->
                SuggestionChip(
                    modifier = Modifier.tvFocus(shape = CircleShape),
                    onClick = {
                        when {
                            isDownload -> onDownloadClick(index, episode)
                            else -> onEpisodeClick(index, episode)
                        }
                    },
                    label = {

                        val isPrimaryColor =
                            if (isDownload) episode.isDownloaded else episode.isPlayed

                        Text(
                            modifier = Modifier
                                .padding(end = dimensionResource(id = Res.dimen.small_padding))
                                .fillMaxWidth(),
                            text = episode.name,
                            color = if (isPrimaryColor) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = TextAlign.Center
                        )

                    }
                )
            }
        }
    }
}

@Composable
private fun DownloadBottomSheet(
    episodes: List<Episode>,
    reverseList: Boolean,
    lastPosition: Int,
    onDownloadClick: (index: Int, episode: Episode) -> Unit,
    onDismissRequest: () -> Unit,
) {
    EpisodeBottomSheet(
        episodes = episodes,
        reverseList = reverseList,
        lastPosition = lastPosition,
        isDownload = true,
        onDownloadClick = onDownloadClick,
        onDismissRequest = onDismissRequest,
        onEpisodeClick = { _, _ -> }
    )
}

@Composable
fun ChannelSelectorDialog(
    onDismissRequest: () -> Unit,
    channelIndex: Int,
    channels: Map<Int, List<Episode>>,
    onChannelClick: (index: Int, episodes: List<Episode>) -> Unit,
    modifier: Modifier = Modifier,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Text(text = stringResource(Res.string.channel_selection))
        },
        text = {
            // 显示所有剧集线路；按真实 key 排序，兼容非连续线路（如 {1,2}）
            val channelKeys = channels.keys.sorted()
            LazyColumn(
                modifier = modifier,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(channelKeys.size) { position ->
                    val key = channelKeys[position]
                    Text(
                        // 与剧集区的「线路 N」保持同一口径：N = 线路 key + 1
                        text = stringResource(Res.string.channel_number, key + 1),
                        color = if (key == channelIndex) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.small)
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable {
                                onChannelClick(key, channels[key].orEmpty())
                            }
                            .padding(16.dp)
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text(text = stringResource(id = R.string.cancel))
            }
        },
        confirmButton = {
            TextButton(onClick = onDismissRequest) {
                Text(text = stringResource(id = R.string.confirm))
            }
        }
    )
}

/**
 * 集数分段选择（1000+ 集：海贼王这类）。
 *
 * 每段 [segmentSize] 集，列出「第 1-100 集」这样的范围，选中后主列表只渲染该段；
 * 段数不多时直接全部列出，段很多时 LazyColumn 自己滚动。
 */
@Composable
private fun EpisodeSegmentDialog(
    episodeCount: Int,
    segmentSize: Int,
    currentIndex: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val segmentCount = (episodeCount + segmentSize - 1) / segmentSize
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(Res.string.select_episode_segment)) },
        text = {
            LazyColumn(
                modifier = Modifier.heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(segmentCount) { index ->
                    val start = index * segmentSize
                    val end = minOf((index + 1) * segmentSize, episodeCount)
                    Text(
                        text = stringResource(Res.string.episode_segment_range, start + 1, end),
                        color = if (index == currentIndex) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.small)
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable { onSelect(index) }
                            .padding(16.dp)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(id = R.string.cancel))
            }
        },
    )
}