package com.lanlinju.animius.presentation.screen.videoplayer

import android.annotation.SuppressLint
import android.app.Activity
import android.content.pm.ActivityInfo
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColor
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.anime.danmaku.api.DanmakuEvent
import com.anime.danmaku.api.DanmakuPresentation
import com.anime.danmaku.api.DanmakuSession
import com.anime.danmaku.ui.DanmakuHost
import com.anime.danmaku.ui.rememberDanmakuHostState
import com.lanlinju.animius.R
import com.lanlinju.animius.domain.model.DanmakuResult
import com.lanlinju.animius.domain.model.Episode
import com.lanlinju.animius.domain.model.Video
import com.lanlinju.animius.presentation.component.Forward85
import com.lanlinju.animius.presentation.component.StateHandler
import com.lanlinju.animius.presentation.component.tvFocus
import com.lanlinju.animius.presentation.screen.settings.DanmakuConfigData
import com.lanlinju.animius.presentation.theme.AnimeTheme
import com.lanlinju.animius.presentation.theme.padding
import com.lanlinju.animius.util.KEY_AUTO_CONTINUE_PLAY_ENABLED
import com.lanlinju.animius.util.KEY_AUTO_ORIENTATION_ENABLED
import com.lanlinju.animius.util.KEY_DANMAKU_CONFIG_DATA
import com.lanlinju.animius.util.adFilterPolicyFor
import com.lanlinju.animius.util.isAndroidTV
import com.lanlinju.animius.util.isTabletDevice
import com.lanlinju.animius.util.isWideScreen
import com.lanlinju.animius.util.openExternalPlayer
import com.lanlinju.animius.util.rememberPreference
import com.lanlinju.videoplayer.AdaptiveTextButton
import com.lanlinju.videoplayer.ResizeMode
import com.lanlinju.videoplayer.VideoPlayer
import com.lanlinju.videoplayer.VideoPlayerControl
import com.lanlinju.videoplayer.VideoPlayerState
import com.lanlinju.videoplayer.prettyVideoTimestamp
import com.lanlinju.videoplayer.rememberVideoPlayerState
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val Speeds = arrayOf(
    "0.5X" to 0.5f,
    "0.75X" to 0.75f,
    "1.0X" to 1.0f,
    "1.25X" to 1.25f,
    "1.5X" to 1.5f,
    "2.0X" to 2.0f
)

private val Resizes = arrayOf(
    "适应" to ResizeMode.Fit,
    "拉伸" to ResizeMode.Fill,
    "填充" to ResizeMode.Full,
    "16:9" to ResizeMode.FixedRatio_16_9,
    "4:3" to ResizeMode.FixedRatio_4_3,
)

/* 屏幕方向改变会导致丢失状态 */
@Composable
fun VideoPlayScreen(
    viewModel: VideoPlayerViewModel = hiltViewModel(),
    onBackClick: () -> Unit,
    onNavigateToSearchWithQuery: (String) -> Unit = {},
) {
    val animeVideoState by viewModel.videoState.collectAsStateWithLifecycle()
    val danmakuEnabled by viewModel.danmakuEnabled.collectAsStateWithLifecycle()
    val adFilterEnabled by viewModel.adFilterEnabled.collectAsStateWithLifecycle()
    val adFilterHeuristicEnabled by viewModel.adFilterHeuristicEnabled.collectAsStateWithLifecycle()
    // 逃生口：本集关闭去广告（按集 URL 记，换集自动恢复）
    var adFilterDisabledEpisodeUrl by remember { mutableStateOf<String?>(null) }
    val danmakuSession by viewModel.danmakuSession.collectAsStateWithLifecycle()
    val danmakuStatus by viewModel.danmakuStatus.collectAsStateWithLifecycle()
    val sourceNotice by viewModel.sourceNotice.collectAsStateWithLifecycle()
    val view = LocalView.current
    val activity = LocalActivity.current ?: LocalActivity.current as Activity
    val isAutoOrientation by rememberPreference(KEY_AUTO_ORIENTATION_ENABLED, true)
    var isAutoContinuePlayEnabled by rememberPreference(KEY_AUTO_CONTINUE_PLAY_ENABLED, false)

    // Handle screen orientation and screen-on state
    ManageScreenState(view, activity)

    StateHandler(
        state = animeVideoState,
        onLoading = { ShowLoadingPage(sourceNotice) },
        onFailure = { resource ->
            val sourceFailure = viewModel.canAutoSwitchSource
            ShowFailurePage(
                viewModel = viewModel,
                onBackClick = onBackClick,
                errorMessage = if (sourceFailure) resource.error?.message else null,
                onSearchClick = if (sourceFailure && viewModel.currentTitle.isNotBlank()) {
                    { onNavigateToSearchWithQuery(viewModel.currentTitle) }
                } else {
                    null
                },
                resolveFailed = sourceFailure,
            )
        }
    ) { resource ->
        resource.data?.let { video ->

            val playerState = rememberVideoPlayerState(isAutoOrientation = isAutoOrientation)
            val context = LocalContext.current
            val isTv = remember { isAndroidTV(context) }
            val containerFocusRequester = remember { FocusRequester() }
            val playPauseFocusRequester = remember { FocusRequester() }

            // TV 直控模式：双击返回退出（防误退）与快进/快退 15s 提示的状态。
            // 仅 TV 使用；手机端 handleBackPress/tvRemoteControlHandler 不走这些分支
            val lastBackPressAtMs = remember { mutableLongStateOf(0L) }
            var backHintVisible by remember { mutableStateOf(false) }
            var seekHint by remember { mutableStateOf<SeekHintState?>(null) }
            // 淡出动画期间气泡仍需显示最后一次内容，单独留存
            var lastSeekHint by remember { mutableStateOf<SeekHintState?>(null) }
            val seekHintKey = remember { mutableIntStateOf(0) }

            // TV 焦点闭环：控制栏显示 → 焦点给「播放/暂停」按钮；控制栏与所有侧边
            // 面板（选集/倍速/比例）都关闭 → 焦点还给容器回到直控模式。面板打开期间
            // 不抢焦点（面板自身会把焦点交给选中项）
            LaunchedEffect(
                playerState.isControlUiVisible.value,
                playerState.isEpisodeUiVisible.value,
                playerState.isSpeedUiVisible.value,
                playerState.isResizeUiVisible.value
            ) {
                if (!isTv) return@LaunchedEffect
                withFrameNanos { }
                runCatching {
                    val anyPanelOpen = playerState.isEpisodeUiVisible.value ||
                        playerState.isSpeedUiVisible.value ||
                        playerState.isResizeUiVisible.value
                    when {
                        playerState.isControlUiVisible.value ->
                            playPauseFocusRequester.requestFocus()
                        !anyPanelOpen -> containerFocusRequester.requestFocus()
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .adaptiveSize(playerState.isFullscreen.value, view, activity),
                contentAlignment = Alignment.Center
            ) {

                // Video player composable
                VideoPlayer(
                    url = video.url,
                    videoPosition = video.lastPlayPosition,
                    playerState = playerState,
                    headers = video.headers,
                    adFilterPolicy = adFilterPolicyFor(
                        mode = viewModel.currentSourceMode,
                        enabled = adFilterEnabled &&
                            adFilterDisabledEpisodeUrl != video.episodeUrl,
                        heuristicEnabled = adFilterHeuristicEnabled,
                    ),
                    adFilterLabel = viewModel.currentSourceName.orEmpty(),
                    // TV 直控模式：进播放器不自动唤起控制栏（用户要求），手机端保持原行为
                    showControllerOnStart = !isTv,
                    onBackPress = { handleBackPress(playerState, onBackClick, view, activity, lastBackPressAtMs, { backHintVisible = true }) },
                    modifier = Modifier
                        .focusRequester(containerFocusRequester)
                        .focusable()
                        .tvRemoteControlHandler(
                            playerState = playerState,
                            onNextClick = { viewModel.playNextEpisode(playerState.player.currentPosition) },
                            onPrevClick = {
                                video.episodes.getOrNull(video.currentEpisodeIndex - 1)?.let { prev ->
                                    playerState.control.pause()
                                    playerState.setLoading(true)
                                    viewModel.getVideo(
                                        prev.url,
                                        prev.name,
                                        video.currentEpisodeIndex - 1,
                                        playerState.player.currentPosition
                                    )
                                }
                            },
                            onSeekHint = { state ->
                                lastSeekHint = state
                                seekHint = state
                                seekHintKey.intValue++
                            }
                        )
                ) {
                    VideoPlayerControl(
                        state = playerState,
                        title = buildString {
                            append(video.title).append('-').append(video.episodeName)
                            // TV 上显示最终使用的源；手机端保持原标题不变
                            if (isTv) {
                                viewModel.currentSourceName?.let { append(" · ").append(it) }
                            }
                        },
                        danmakuEnabled = danmakuEnabled,
                        onBackClick = { handleBackPress(playerState, onBackClick, view, activity, lastBackPressAtMs, { backHintVisible = true }) },
                        onNextClick = {
                            playerState.control.pause()
                            playerState.setLoading(true)
                            viewModel.playNextEpisode(playerState.player.currentPosition)
                        },
                        optionsContent = {
                            OptionsContent(
                                video = video,
                                isAutoContinuePlayEnabled = isAutoContinuePlayEnabled,
                                onAutoContinuePlayClick = { isAutoContinuePlayEnabled = it },
                                onForwardClick = { playerState.control.skip(85000) },
                                adFilterEnabled = adFilterEnabled,
                                onAdFilterClick = { viewModel.setAdFilterEnabled(it) },
                                adFilterHeuristicEnabled = adFilterHeuristicEnabled,
                                onAdFilterHeuristicClick = {
                                    viewModel.setAdFilterHeuristicEnabled(it)
                                },
                                onDisableAdFilterThisEpisodeClick = {
                                    adFilterDisabledEpisodeUrl = video.episodeUrl
                                },
                            )
                        },
                        onDanmakuClick = { viewModel.setEnabledDanmaku(it) },
                        playPauseFocusRequester = if (isTv) playPauseFocusRequester else null
                    )
                }

                // Danmaku and additional UI components
                DanmakuHost(playerState, danmakuSession, danmakuEnabled)
                DanmakuStatusMessage(danmakuStatus)

                // 自动换源提示（"正在切换播放源…" / "已切换到 X"），2.5 秒后自动消失
                sourceNotice?.let { notice ->
                    LaunchedEffect(notice) {
                        delay(2500)
                        viewModel.clearSourceNotice()
                    }
                    FloatingMessageIndicator(
                        text = notice,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }

                // TV 直控：返回退出确认提示（屏幕居中，2 秒无操作自动淡出）
                AnimatedVisibility(
                    visible = backHintVisible,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    FloatingMessageIndicator(text = stringResource(R.string.player_back_hint))
                }
                LaunchedEffect(backHintVisible) {
                    if (backHintVisible) {
                        delay(BACK_HINT_DURATION_MS)
                        backHintVisible = false
                    }
                }

                // TV 直控：快进/快退 15s 提示（屏幕中央：动作+新时间点+迷你进度条；1 秒无操作
                // 淡出；连续按键由 seekHintKey 变化重置计时。淡出动画期间用 lastSeekHint 保持最后内容）
                AnimatedVisibility(
                    visible = seekHint != null,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    lastSeekHint?.let { hint ->
                        SeekHintBubble(hint)
                    }
                }
                LaunchedEffect(seekHintKey.intValue) {
                    if (seekHint != null) {
                        delay(SEEK_HINT_DURATION_MS)
                        seekHint = null
                    }
                }

                VideoStateMessage(playerState, viewModel, isAutoContinuePlayEnabled)
                VolumeBrightnessIndicator(playerState)
                VideoSideSheet(video, playerState, viewModel)
                RegisterPlaybackStateListener(playerState, viewModel, isAutoContinuePlayEnabled)

                // Save video position on dispose
                DisposableEffect(Unit) {
                    onDispose {
                        viewModel.saveVideoPosition(playerState.player.currentPosition)
                    }
                }
            }
        }
    }
}

// Helper to manage screen state and orientation
@Composable
private fun ManageScreenState(view: View, activity: Activity) {
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        requestLandscapeOrientation(view, activity)
        onDispose {
            view.keepScreenOn = false
            requestPortraitOrientation(view, activity)
        }
    }
}

// Loading screen composable
@Composable
private fun ShowLoadingPage(notice: String? = null) {
    Box(
        modifier = Modifier
            .background(Color.Black)
            .fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            if (!notice.isNullOrBlank()) {
                Spacer(Modifier.height(16.dp))
                Text(
                    text = notice,
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

// Failure screen composable
@Composable
private fun ShowFailurePage(
    viewModel: VideoPlayerViewModel,
    onBackClick: () -> Unit,
    errorMessage: String? = null,
    onSearchClick: (() -> Unit)? = null,
    resolveFailed: Boolean = false,
) {
    val context = LocalContext.current
    val isTv = remember { isAndroidTV(context) }
    val retryFocusRequester = remember { FocusRequester() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.Info,
            tint = Color.White,
            contentDescription = ""
        )
        Spacer(modifier = Modifier.padding(vertical = 8.dp))
        Text(
            text = stringResource(
                id = if (resolveFailed) R.string.source_resolve_failed else R.string.txt_empty_result
            ),
            color = Color.White,
            style = MaterialTheme.typography.bodyMedium
        )
        if (!errorMessage.isNullOrBlank()) {
            Spacer(modifier = Modifier.padding(vertical = 4.dp))
            Text(
                text = errorMessage,
                color = Color.White.copy(alpha = 0.8f),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 5,
                modifier = Modifier.padding(horizontal = 32.dp)
            )
        }
        Spacer(modifier = Modifier.padding(vertical = 8.dp))
        OutlinedButton(
            onClick = onBackClick,
            modifier = Modifier.tvFocus(shape = CircleShape)
        ) {
            Text(text = stringResource(id = R.string.back), color = Color.White)
        }
        if (onSearchClick != null) {
            Spacer(modifier = Modifier.padding(vertical = 4.dp))
            OutlinedButton(
                onClick = onSearchClick,
                modifier = Modifier.tvFocus(shape = CircleShape)
            ) {
                Text(
                    text = stringResource(id = R.string.source_search_manually),
                    color = Color.White
                )
            }
        }
        Spacer(modifier = Modifier.padding(vertical = 8.dp))
        OutlinedButton(
            onClick = { viewModel.retry() },
            modifier = Modifier
                .focusRequester(retryFocusRequester)
                .tvFocus(shape = CircleShape)
        ) {
            Text(
                text = stringResource(id = R.string.retry),
                color = MaterialTheme.colorScheme.primary
            )
        }
    }

    // TV 上主动把焦点给「重试」，否则出错页是焦点死区（P0-3）
    LaunchedEffect(isTv) {
        if (!isTv) return@LaunchedEffect
        withFrameNanos { }
        runCatching { retryFocusRequester.requestFocus() }
    }
}

// Back press handler
private fun handleBackPress(
    playerState: VideoPlayerState,
    onBackClick: () -> Unit,
    view: View,
    activity: Activity,
    lastBackPressAtMs: MutableLongState,
    onBackHint: () -> Unit
) {
    // TV：控制栏显示时返回只收起控制栏（总表"返回=逐层退出"），再按一次才退出播放器。
    // 手机/平板保持原行为不变
    if (isAndroidTV(activity) && playerState.isControlUiVisible.value) {
        playerState.hideControlUi()
        return
    }
    // TV 直控模式：第一次返回只弹提示不退出，2 秒内再按才真正退出（防误触）。
    // 选集等侧边面板打开时有自己的 BackHandler 先关面板，不会走到这里
    if (isAndroidTV(activity)) {
        val now = SystemClock.uptimeMillis()
        if (now - lastBackPressAtMs.longValue >= BACK_EXIT_CONFIRM_INTERVAL_MS) {
            lastBackPressAtMs.longValue = now
            onBackHint()
            return
        }
    }
    // 由于在竖屏模式下返回会导致SystemBars的Padding丢失，所以调用hideSystemBars()临时解决
    if (!playerState.isFullscreen.value) {
        hideSystemBars(view, activity)
    }
    onBackClick()
}

private const val BACK_EXIT_CONFIRM_INTERVAL_MS = 2000L
private const val BACK_HINT_DURATION_MS = 2000L
private const val SEEK_HINT_DURATION_MS = 1000L

/** TV 直控快进/快退提示内容：动作文案 + seek 后进度比例（0..1）+ 新时间点/总时长 */
private data class SeekHintState(
    val label: String,
    val progress: Float,
    val timestamp: String,
)

@Composable
private fun DanmakuHost(
    playerState: VideoPlayerState,
    session: DanmakuSession?,
    enabled: Boolean
) {
    if (!enabled) return
    val danmakuConfigData by rememberPreference(
        KEY_DANMAKU_CONFIG_DATA,
        DanmakuConfigData(),
        DanmakuConfigData.serializer()
    )
    val danmakuHostState =
        rememberDanmakuHostState(danmakuConfig = danmakuConfigData.toDanmakuConfig())
    if (session != null) {
        DanmakuHost(state = danmakuHostState)
    }

    LaunchedEffect(playerState.isPlaying.value) {
        if (playerState.isPlaying.value) {
            danmakuHostState.play()
        } else {
            danmakuHostState.pause()
        }
    }

    val isPlayingFlow = remember { snapshotFlow { playerState.isPlaying.value } }
    LaunchedEffect(session) {
        danmakuHostState.clearPresentDanmaku()
        session?.at(
            curTimeMillis = { playerState.player.currentPosition.milliseconds },
            isPlayingFlow = isPlayingFlow,
        )?.collect { danmakuEvent ->
            when (danmakuEvent) {
                is DanmakuEvent.Add -> {
                    danmakuHostState.trySend(
                        DanmakuPresentation(
                            danmakuEvent.danmaku,
                            false
                        )
                    )
                }
                // 快进/快退
                is DanmakuEvent.Repopulate -> danmakuHostState.repopulate(
                    // 把 session 发来的目标时间窗内已到期弹幕补上屏（C-4：原来只清空不回填）
                    list = danmakuEvent.list.map { DanmakuPresentation(it, false) },
                    playTimeMillis = danmakuEvent.playTimeMillis
                )
            }
        }
    }
}

/**
 * 弹幕获取失败轻提示：纯文字覆盖层，不创建可聚焦控件（TV 焦点安全），
 * 显示 6 秒后自动淡出；成功或无状态时不渲染。
 */
@Composable
private fun BoxScope.DanmakuStatusMessage(status: DanmakuResult?) {
    val failureMessage = when (status) {
        is DanmakuResult.AuthFailed -> status.message
        is DanmakuResult.NotFound -> status.message
        is DanmakuResult.NetworkError -> status.message
        is DanmakuResult.UnsupportedEpisode -> status.message
        is DanmakuResult.Success, null -> return
    }
    var visible by remember(status) { mutableStateOf(true) }
    LaunchedEffect(status) {
        delay(6000)
        visible = false
    }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier.align(Alignment.TopCenter).padding(top = 48.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = Color.Black.copy(alpha = 0.65f)
        ) {
            Text(
                text = failureMessage,
                color = Color.White,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
    }
}

/**
 * TV 播放器双模式按键（方案 §3 总表 + §5 层次 B）：
 * - 控制栏隐藏＝直控模式：确定/空格播放暂停、左右快退快进 15s、上下/菜单键唤起控制栏、返回退出
 * - 控制栏显示＝焦点导航模式：方向键一律放行给焦点系统（修 P0-1 容器吞键），
 *   确定由焦点按钮自身激活；切集只走显式按钮与媒体键（修 P1-3 下键误触跳集）
 * - 媒体键（MEDIA_PLAY_PAUSE/NEXT/PREVIOUS）双模式并行生效
 * 仅 TV 挂载，手机/平板保持原样不挂任何按键处理。
 */
private fun Modifier.tvRemoteControlHandler(
    playerState: VideoPlayerState,
    onNextClick: () -> Unit = {},
    onPrevClick: () -> Unit = {},
    onSeekHint: (SeekHintState) -> Unit = {},
): Modifier = composed {
    val context = LocalContext.current
    val isTv = remember { isAndroidTV(context) }
    // onKeyEvent 回调非 Composable 上下文，文案在组合期取好
    val seekBackLabel = stringResource(R.string.player_seek_back)
    val seekForwardLabel = stringResource(R.string.player_seek_forward)
    if (!isTv) {
        this
    } else {
        this.onKeyEvent { keyEvent ->
            if (keyEvent.type != KeyEventType.KeyDown) return@onKeyEvent false
            val keyCode = keyEvent.nativeKeyEvent.keyCode
            when {
                keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                    if (playerState.isPlaying.value) {
                        playerState.control.pause()
                    } else {
                        playerState.control.play()
                    }
                    true
                }

                keyCode == KeyEvent.KEYCODE_MEDIA_NEXT -> {
                    playerState.control.pause()
                    playerState.setLoading(true)
                    onNextClick()
                    true
                }

                keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                    onPrevClick()
                    true
                }

                // 焦点导航模式：方向键/确定都交给焦点系统与按钮自身
                playerState.isControlUiVisible.value -> false

                // 直控模式快进/快退：skip 带边界夹取（VideoPlayerSate），提示读
                // player.currentPosition——直控下轮询已停，状态里的 videoPositionMs 是过期值
                keyCode == KeyEvent.KEYCODE_DPAD_LEFT -> {
                    playerState.control.skip(-15_000L)
                    val positionMs = playerState.player.currentPosition
                    val durationMs = playerState.videoDurationMs.value
                    onSeekHint(
                        SeekHintState(
                            label = seekBackLabel,
                            progress = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f,
                            timestamp = prettyVideoTimestamp(
                                positionMs.milliseconds,
                                durationMs.milliseconds
                            )
                        )
                    )
                    true
                }

                keyCode == KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    playerState.control.skip(15_000L)
                    val positionMs = playerState.player.currentPosition
                    val durationMs = playerState.videoDurationMs.value
                    onSeekHint(
                        SeekHintState(
                            label = seekForwardLabel,
                            progress = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f,
                            timestamp = prettyVideoTimestamp(
                                positionMs.milliseconds,
                                durationMs.milliseconds
                            )
                        )
                    )
                    true
                }

                keyCode == KeyEvent.KEYCODE_DPAD_UP -> {
                    // 上键 = 从右侧拉出选集面板（用户要求恢复 v1.3.5 行为），
                    // 面板打开时自身会隐藏控制栏并把焦点交给选中集
                    playerState.showEpisodeUi()
                    true
                }

                keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
                    keyCode == KeyEvent.KEYCODE_MENU -> {
                    playerState.showControlUi()
                    true
                }

                keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                    keyCode == KeyEvent.KEYCODE_ENTER ||
                    keyCode == KeyEvent.KEYCODE_SPACE -> {
                    if (playerState.isPlaying.value) {
                        playerState.showControlUi()
                        playerState.control.pause()
                    } else {
                        playerState.control.play()
                    }
                    true
                }

                else -> false
            }
        }
    }
}

@Composable
private fun OptionsContent(
    video: Video,
    isAutoContinuePlayEnabled: Boolean,
    onAutoContinuePlayClick: (Boolean) -> Unit,
    onForwardClick: () -> Unit = {},
    adFilterEnabled: Boolean = true,
    onAdFilterClick: (Boolean) -> Unit = {},
    adFilterHeuristicEnabled: Boolean = false,
    onAdFilterHeuristicClick: (Boolean) -> Unit = {},
    onDisableAdFilterThisEpisodeClick: () -> Unit = {},
) {
    var expanded by remember { mutableStateOf(false) }
    Row {
        IconButton(
            modifier = Modifier.tvFocus(shape = CircleShape),
            onClick = onForwardClick
        ) {
            Icon(
                imageVector = Icons.Rounded.Forward85,
                contentDescription = stringResource(id = R.string.forward_85s)
            )
        }

        Box {
            IconButton(
                modifier = Modifier.tvFocus(shape = CircleShape),
                onClick = { expanded = true }
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = stringResource(id = R.string.more)
                )
            }

            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false }
            ) {
                DropdownMenuItem(
                    text = {
                        Text(text = stringResource(id = R.string.external_play))
                    },
                    onClick = {
                        expanded = false
                        openExternalPlayer(video.url)
                    }
                )

                DropdownMenuItem(
                    text = {
                        Text(
                            text = stringResource(R.string.auto_continue_play),
                            color = if (isAutoContinuePlayEnabled) MaterialTheme.colorScheme.primary else Color.Black
                        )
                    },
                    onClick = {
                        onAutoContinuePlayClick(!isAutoContinuePlayEnabled)
                    }
                )

                DropdownMenuItem(
                    text = {
                        Text(
                            text = stringResource(R.string.ad_filter),
                            color = if (adFilterEnabled) MaterialTheme.colorScheme.primary else Color.Black
                        )
                    },
                    onClick = {
                        onAdFilterClick(!adFilterEnabled)
                    }
                )

                if (adFilterEnabled) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = stringResource(R.string.ad_filter_heuristic),
                                color = if (adFilterHeuristicEnabled) MaterialTheme.colorScheme.primary else Color.Black
                            )
                        },
                        onClick = {
                            onAdFilterHeuristicClick(!adFilterHeuristicEnabled)
                        }
                    )

                    // 逃生口：误杀时一键关本集去广告并从当前进度重播
                    DropdownMenuItem(
                        text = {
                            Text(text = stringResource(R.string.ad_filter_disable_episode))
                        },
                        onClick = {
                            expanded = false
                            onDisableAdFilterThisEpisodeClick()
                        }
                    )
                }
            }
        }
    }

}

@SuppressLint("SourceLockedOrientationActivity")
private fun requestPortraitOrientation(view: View, activity: Activity) {
    showSystemBars(view, activity)

    if (isAndroidTV(activity) || isTabletDevice(activity)) return

    activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
}

private fun requestLandscapeOrientation(view: View, activity: Activity) {
    hideSystemBars(view, activity)

    if (isWideScreen(activity)) return

    activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
}

private fun Modifier.adaptiveSize(
    fullscreen: Boolean,
    view: View,
    activity: Activity
): Modifier {
    return if (fullscreen) {
        requestLandscapeOrientation(view, activity)
        fillMaxSize()
    } else {
        requestPortraitOrientation(view, activity)
        fillMaxWidth().aspectRatio(1.778f)
    }
}

private fun hideSystemBars(view: View, activity: Activity) {
    val windowInsetsController = WindowCompat.getInsetsController(activity.window, view)
    // Configure the behavior of the hidden system bars
    windowInsetsController.systemBarsBehavior =
        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    // Hide both the status bar and the navigation bar
    windowInsetsController.hide(WindowInsetsCompat.Type.systemBars())
}

private fun showSystemBars(view: View, activity: Activity) {
    val windowInsetsController = WindowCompat.getInsetsController(activity.window, view)
    // Show both the status bar and the navigation bar
    windowInsetsController.show(WindowInsetsCompat.Type.systemBars())
}

@Composable
private fun VideoStateMessage(
    playerState: VideoPlayerState,
    viewModel: VideoPlayerViewModel,
    isAutoContinuePlayEnabled: Boolean,
    modifier: Modifier = Modifier
) {
    val videoState = viewModel.videoState.collectAsState().value

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        if (playerState.isLoading.value && !playerState.isError.value && !playerState.isSeeking.value) {
            CircularProgressIndicator()
        }

        if (playerState.isError.value) {
            ShowVideoMessage(
                stringResource(id = R.string.video_error_msg),
                onRetryClick = { playerState.control.retry() }
            )
        }

        val hasNext = videoState.data?.let { it.currentEpisodeIndex + 1 < it.episodes.size } == true
        if (playerState.isEnded.value && isAutoContinuePlayEnabled && hasNext && !playerState.isLoading.value) {
            val countdown =
                rememberCountdown(initialTime = 3, onFinished = { playerState.setLoading(true) })
            FloatingMessageIndicator(stringResource(R.string.auto_play_next, countdown))
        }

        if (playerState.isSeeking.value) {
            TimelineIndicator(
                (playerState.videoDurationMs.value * playerState.videoProgress.value).toLong(),
                playerState.videoDurationMs.value
            )
        }

        if (playerState.isLongPress.value) {
            FastForwardIndicator(Modifier.align(Alignment.TopCenter))
        }
    }
}

@Composable
fun rememberCountdown(
    initialTime: Int = 3,
    onTick: (Int) -> Unit = {},
    onFinished: () -> Unit = {}
): Int {
    var remaining by remember { mutableIntStateOf(initialTime) }

    LaunchedEffect(initialTime) {
        remaining = initialTime
        while (remaining > 0) {
            delay(1000)
            remaining--
            onTick(remaining)
        }
        onFinished()
    }

    return remaining
}

@Composable
fun RegisterPlaybackStateListener(
    playerState: VideoPlayerState,
    viewModel: VideoPlayerViewModel,
    isAutoContinuePlayEnabled: Boolean
) {

    LaunchedEffect(isAutoContinuePlayEnabled) {
        launch {
            snapshotFlow { playerState.isEnded.value }.collect { isEnded ->
                if (isEnded && isAutoContinuePlayEnabled) {
                    viewModel.startAutoContinuePlay(playerState.player.currentPosition)
                }
            }
        }
        launch {
            snapshotFlow { playerState.isSeeking.value }.collect { isSeeking ->
                if (isSeeking && isAutoContinuePlayEnabled) {
                    viewModel.cancelAutoContinuePlay() // 拖动进度条时调用，取消自动连播
                }
            }
        }
    }
}

@Composable
private fun FastForwardIndicator(modifier: Modifier) {
    Box(
        modifier = modifier
            .padding(top = dimensionResource(id = R.dimen.medium_padding))
            .height(40.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color.Black.copy(0.35f)),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .padding(horizontal = dimensionResource(id = R.dimen.small_padding)),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FastForwardAnimation()

            Text(
                text = stringResource(id = R.string.fast_forward_2x),
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White,
                modifier = Modifier.offset((-12).dp)
            )
        }

    }
}

@Composable
private fun FastForwardAnimation(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "FastForwardAnimation")

    Row(modifier) {
        repeat(3) { index ->
            val color by transition.animateColor(
                initialValue = Color.LightGray.copy(alpha = 0.1f),
                targetValue = Color.LightGray,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 500, easing = LinearEasing),
                    repeatMode = RepeatMode.Reverse,
                    initialStartOffset = StartOffset(index * 250)
                ),
                label = "color",
            )

            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = "",
                modifier = Modifier.offset(-(index * 12).dp),
                tint = color
            )
        }
    }
}

@Composable
private fun VolumeBrightnessIndicator(
    playerState: VideoPlayerState,
    modifier: Modifier = Modifier
) {

    AnimatedVisibility(
        visible = playerState.isChangingBrightness.value || playerState.isChangingVolume.value,
        enter = fadeIn(),
        exit = fadeOut()
    ) {
        Box(
            modifier = modifier
                .width(200.dp)
                .aspectRatio(3.5f)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.Black.copy(0.35f)),
            contentAlignment = Alignment.Center
        ) {
            Row(
                modifier = Modifier.padding(horizontal = dimensionResource(id = R.dimen.medium_padding)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(dimensionResource(id = R.dimen.medium_padding))
            ) {
                val isBrightnessVisible = remember { playerState.isChangingBrightness.value }

                if (isBrightnessVisible) {
                    Icon(
                        modifier = Modifier.size(SmallIconButtonSize),
                        painter = painterResource(id = R.drawable.ic_brightness),
                        tint = Color.White,
                        contentDescription = stringResource(id = R.string.brightness)
                    )
                } else {
                    if (playerState.volumeBrightnessProgress.value == 0f) {
                        Icon(
                            modifier = Modifier.size(SmallIconButtonSize),
                            painter = painterResource(id = R.drawable.ic_volume_mute),
                            tint = Color.White,
                            contentDescription = stringResource(id = R.string.brightness)
                        )
                    } else {
                        Icon(
                            modifier = Modifier.size(SmallIconButtonSize),
                            painter = painterResource(id = R.drawable.ic_volume_up),
                            tint = Color.White,
                            contentDescription = stringResource(id = R.string.brightness)
                        )
                    }
                }

                LinearProgressIndicator(
                    progress = { playerState.volumeBrightnessProgress.value },
                    modifier = Modifier
                        .padding(dimensionResource(id = R.dimen.medium_padding))
                        .height(2.dp),
                    strokeCap = StrokeCap.Round,
                    gapSize = 2.dp,
                    drawStopIndicator = {},
                )
            }
        }
    }
}

@Composable
private fun TimelineIndicator(
    videoPositionMs: Long,
    videoDurationMs: Long,
    modifier: Modifier = Modifier
) {
    FloatingMessageIndicator(
        text = prettyVideoTimestamp(
            videoPositionMs.milliseconds,
            videoDurationMs.milliseconds
        ),
        modifier = modifier
    )
}

@Composable
fun FloatingMessageIndicator(
    text: String,
    modifier: Modifier = Modifier,
    minWidth: Dp = 120.dp,
    minHeight: Dp = 48.dp,
    backgroundColor: Color = Color.Black.copy(alpha = 0.7f),
    shape: Shape = RoundedCornerShape(8.dp),
    textStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    textColor: Color = Color.White,
    contentAlignment: Alignment = Alignment.Center,
    contentPaddingValues: PaddingValues = PaddingValues(MaterialTheme.padding.medium)
) {
    Box(
        modifier = modifier
            .defaultMinSize(minWidth, minHeight)
            .clip(shape)
            .background(backgroundColor),
        contentAlignment = contentAlignment
    ) {
        Text(
            modifier = Modifier.padding(contentPaddingValues),
            text = text,
            style = textStyle,
            color = textColor,
            maxLines = 1,
        )
    }
}

/**
 * TV 直控快进/快退提示气泡（屏幕中央）：动作大字 + 新时间点/总时长 + 迷你进度条，
 * 解决直控 seek 时"不知道快进了多少、进度在哪"的问题（用户 2026-10-11 反馈）
 */
@Composable
private fun SeekHintBubble(hint: SeekHintState) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black.copy(alpha = 0.75f))
            .padding(horizontal = 32.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = hint.label,
            color = Color.White,
            style = MaterialTheme.typography.titleLarge
        )
        Text(
            text = hint.timestamp,
            color = Color.White.copy(alpha = 0.85f),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(top = 4.dp)
        )
        Box(
            modifier = Modifier
                .padding(top = 12.dp)
                .width(240.dp)
                .height(5.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color.White.copy(alpha = 0.3f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(hint.progress.coerceIn(0f, 1f))
                    .clip(RoundedCornerShape(3.dp))
                    .background(Color.White)
            )
        }
    }
}

@Preview
@Composable
private fun PreviewFloatingMessageIndicator() {
    FloatingMessageIndicator(
        text = "Hello World, Hello World, Hello World"
    )
}

@Composable
private fun ShowVideoMessage(text: String, onRetryClick: (() -> Unit)? = null) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = CircleShape
        ) {
            Text(
                modifier = Modifier.padding(12.dp),
                text = text,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
        // 重试 Button
        onRetryClick?.let {
            val focusRequester = remember { FocusRequester() }
            val isAndroidTV = isAndroidTV(LocalContext.current)
            Spacer(modifier = Modifier.padding(vertical = 8.dp))
            OutlinedButton(
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = if (isAndroidTV) MaterialTheme.colorScheme.primary.copy(
                        alpha = 0.3f
                    ) else Color.Unspecified
                ),
                // 切勿再手挂 focusable：Button 内部 clickable 本身就是焦点目标，
                // 外层重复挂会造出"只有焦点没有点击"的第二个节点，吞掉第一下确定（P1-5 同款）
                modifier = Modifier
                    .focusRequester(focusRequester)
                    .tvFocus(shape = CircleShape),
                onClick = it
            ) {
                Text(text = stringResource(id = R.string.retry))
            }

            LaunchedEffect(isAndroidTV) {
                if (isAndroidTV) {
                    withFrameNanos { }
                    runCatching { focusRequester.requestFocus() }
                }
            }
        }
    }
}

@Composable
private fun VideoSideSheet(
    video: Video,
    playerState: VideoPlayerState,
    viewModel: VideoPlayerViewModel
) {
    var selectedSpeedIndex by remember { mutableIntStateOf(3) }     // 1.0x
    var selectedResizeIndex by remember { mutableIntStateOf(0) }    // 适应

    if (playerState.isSpeedUiVisible.value) {
        SpeedSideSheet(
            selectedSpeedIndex,
            onSpeedClick = { index, (speedText, speed) ->
                selectedSpeedIndex = index
                playerState.setSpeedText(if (index == 3) "倍速" else speedText)
                playerState.control.setPlaybackSpeed(speed)
            }, onDismissRequest = { playerState.hideSpeedUi() }
        )
    }

    if (playerState.isResizeUiVisible.value) {
        ResizeSideSheet(
            selectedResizeIndex = selectedResizeIndex,
            onResizeClick = { index, (resizeText, resizeMode) ->
                selectedResizeIndex = index
                playerState.setResizeText(resizeText)
                playerState.control.setVideoResize(resizeMode)
            }, onDismissRequest = { playerState.hideResizeUi() }
        )
    }

    if (playerState.isEpisodeUiVisible.value) {
        var selectedEpisodeIndex by remember(video.currentEpisodeIndex) { mutableIntStateOf(video.currentEpisodeIndex) }
        val context = LocalContext.current
        val isTv = remember { isAndroidTV(context) }
        EpisodeSideSheet(
            episodes = video.episodes,
            selectedEpisodeIndex = selectedEpisodeIndex,
            onEpisodeClick = { index, episode ->
                playerState.control.pause()
                playerState.setLoading(true)
                viewModel.cancelAutoContinuePlay()
                selectedEpisodeIndex = index
                // TV：换集后自动收起选集面板，焦点闭环会把焦点还给画面回到直控
                if (isTv) playerState.hideEpisodeUi()
                viewModel.getVideo(
                    episode.url,
                    episode.name,
                    index,
                    playerState.player.currentPosition
                )
            },
            onDismissRequest = { playerState.hideEpisodeUi() }
        )
    }
}

@Composable
private fun SpeedSideSheet(
    selectedSpeedIndex: Int,
    onSpeedClick: (Int, Pair<String, Float>) -> Unit,
    onDismissRequest: () -> Unit
) {
    val speeds = remember { Speeds.reversedArray() }

    SideSheet(onDismissRequest = onDismissRequest, widthRatio = 0.2f) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceEvenly,
        ) {
            speeds.forEachIndexed { index, speed ->
                AdaptiveTextButton(
                    text = speed.first,
                    modifier = Modifier.size(MediumTextButtonSize),
                    onClick = { onSpeedClick(index, speed) },
                    color = if (selectedSpeedIndex == index) MaterialTheme.colorScheme.primary else Color.LightGray,
                )
            }
        }
    }
}

@Composable
private fun ResizeSideSheet(
    selectedResizeIndex: Int,
    onResizeClick: (Int, Pair<String, ResizeMode>) -> Unit,
    onDismissRequest: () -> Unit
) {

    SideSheet(onDismissRequest = onDismissRequest, widthRatio = 0.2f) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceEvenly,
        ) {
            Resizes.forEachIndexed { index, resize ->
                AdaptiveTextButton(
                    text = resize.first,
                    modifier = Modifier.size(MediumTextButtonSize),
                    onClick = { onResizeClick(index, resize) },
                    color = if (selectedResizeIndex == index) MaterialTheme.colorScheme.primary else Color.LightGray,
                )
            }
        }
    }
}

@Composable
private fun EpisodeSideSheet(
    episodes: List<Episode>,
    selectedEpisodeIndex: Int,
    onEpisodeClick: (Int, Episode) -> Unit,
    onDismissRequest: () -> Unit
) {
    val context = LocalContext.current
    val isAndroidTV = remember { isAndroidTV(context) }
    SideSheet(onDismissRequest = onDismissRequest, widthRatio = 0.38f) {

        LazyColumn(
            modifier = Modifier.padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            state = rememberLazyListState(selectedEpisodeIndex, -200)
        ) {
            itemsIndexed(episodes) { index, episode ->
                val focusRequester = remember { FocusRequester() }
                val selected = index == selectedEpisodeIndex

                OutlinedButton(
                    onClick = { onEpisodeClick(index, episode) },
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    shape = RoundedCornerShape(4.dp),
                    border = BorderStroke(
                        1.0.dp,
                        if (selected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outline.copy(0.5f)
                    ),
                    // 切勿再手挂 focusable：Button 内部 clickable 就是焦点目标，重复挂
                    // 会造成双焦点目标吞掉第一下确定（P1-5 同款）；焦点可见性交给 tvFocus
                    modifier = Modifier
                        .fillMaxWidth()
                        .tvFocus(shape = RoundedCornerShape(4.dp))
                        .focusRequester(focusRequester)
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        if (selected) {
                            EpisodePlaybackIndicator(Modifier.align(Alignment.CenterStart))
                        }

                        Text(
                            text = episode.name,
                            color = if (selected) MaterialTheme.colorScheme.primary else Color.LightGray,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            modifier = Modifier.align(Alignment.Center)
                        )
                    }
                }

                LaunchedEffect(selected) {
                    if (selected && isAndroidTV) {
                        focusRequester.requestFocus()
                    }
                }
            }
        }
    }
}

@Preview
@Composable
fun PreviewEEpisodePlaybackIndicator() {
    EpisodePlaybackIndicator(
        modifier = Modifier
            .background(Color.Black.copy(0.35f))
            .padding(16.dp)
    )
}

@Composable
fun EpisodePlaybackIndicator(modifier: Modifier = Modifier) {
    BouncingBarsAnimation(modifier)
}

@Composable
private fun BouncingBarsAnimation(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "BouncingBars")
    val barWidth = 3.dp
    val maxHeight = 16.dp
    val minHeight = 5.dp
    val barSpacing = 2.dp
    val durationMs = 800
    val startOffset = durationMs / 3
    val barColor = MaterialTheme.colorScheme.primary

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(barSpacing)
    ) {
        repeat(3) { index ->
            val heightProgress by transition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = keyframes {
                        durationMillis = durationMs
                        0f at 0
                        1f at (durationMs / 2) //with FastOutSlowInEasing
                        0f at durationMs
                    },
                    repeatMode = RepeatMode.Restart,
                    initialStartOffset = StartOffset(index * startOffset)
                ),
                label = "bar_$index"
            )

            DynamicBar(
                progress = heightProgress,
                width = barWidth,
                maxHeight = maxHeight,
                minHeight = minHeight,
                color = barColor
            )
        }
    }
}

@Composable
private fun DynamicBar(
    progress: Float,
    width: Dp,
    maxHeight: Dp,
    minHeight: Dp,
    color: Color
) {
    val density = LocalDensity.current
    val animatedHeight = lerp(minHeight, maxHeight, progress)

    Canvas(
        modifier = Modifier
            .width(width)
            .height(maxHeight)
    ) {
        val barHeight = with(density) { animatedHeight.toPx() }
        val cornerRadius = size.width / 2

        drawRoundRect(
            color = color,
            topLeft = Offset(0f, size.height - barHeight),
            size = Size(size.width, barHeight),
            cornerRadius = CornerRadius(cornerRadius, cornerRadius)
        )
    }
}


// https://googlesamples.github.io/android-custom-lint-rules/checks/UnusedBoxWithConstraintsScope.md.html
@SuppressLint("UnusedBoxWithConstraintsScope")
@Composable
private fun SideSheet(
    onDismissRequest: () -> Unit,
    widthRatio: Float = 0.4f,
    content: @Composable ColumnScope.() -> Unit
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
    ) {
        val fullWidth = constraints.maxWidth
        val sideSheetWidthDp = maxWidth * widthRatio

        val visibleState = remember {
            MutableTransitionState(false).apply {
                // Start the animation immediately.
                targetState = true
            }
        }

        val scope = rememberCoroutineScope()

        /**
         *  state.isIdle && state.currentState -> "Visible"
         *  !state.isIdle && state.currentState -> "Disappearing"
         *  state.isIdle && !state.currentState -> "Invisible"
         *  else -> "Appearing"
         */
        val dismissRequestHandler: () -> Unit = {
            visibleState.targetState = false
            scope.launch {
                while (!(visibleState.isIdle && !visibleState.currentState)) {
                    delay(100)
                }
            }.invokeOnCompletion { onDismissRequest() }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { position ->
                        if (position.x < fullWidth - sideSheetWidthDp.toPx()) {
                            dismissRequestHandler()
                        }
                    })
                }) {
            AnimatedVisibility(
                visibleState = visibleState,
                modifier = Modifier.align(Alignment.CenterEnd),
                enter = slideInHorizontally { it },
                exit = slideOutHorizontally { it }
            ) {
                Column(
                    modifier = Modifier
                        .width(sideSheetWidthDp)
                        .fillMaxHeight()
                        .background(color = Color.Black.copy(alpha = 0.85f))
                        .padding(8.dp)
                ) {
                    content()
                }
            }
        }

        BackHandler {
            dismissRequestHandler()
        }
    }
}

private val MediumTextButtonSize = 42.dp
private val SmallIconButtonSize = 32.dp

@Preview(device = Devices.TV_720p)
@Composable
fun SideSheetPreview() {
    AnimeTheme {
        Box(modifier = Modifier.fillMaxSize()) {
            var isSideSheetVisible by remember { mutableStateOf(false) }

            Button(onClick = { isSideSheetVisible = !isSideSheetVisible }) {
                Text(text = "Open")
            }

            if (isSideSheetVisible) {
                SideSheet(onDismissRequest = { isSideSheetVisible = false }) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        horizontalArrangement = Arrangement.spacedBy(dimensionResource(id = R.dimen.small_padding)),
                    ) {
                        items(150) { num ->
                            val isSelected = num % 2 == 0
                            OutlinedButton(
                                onClick = { },
                                contentPadding = PaddingValues(8.dp),
                                border = if (isSelected) BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.primary
                                ) else ButtonDefaults.outlinedButtonBorder()
                            ) {
                                Text(
                                    text = "第2${num}集",
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else Color.White,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
