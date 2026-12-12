package com.lanlinju.videoplayer

import android.media.AudioManager
import android.provider.Settings
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import com.lanlinju.hlsfilter.AdFilterPolicy
import kotlin.math.abs

@JvmInline
value class ResizeMode private constructor(val value: Int) {
    companion object {
        val Fit = ResizeMode(0) /* 自适应 */
        val FixedWidth = ResizeMode(1)
        val FixedHeight = ResizeMode(2)
        val Fill = ResizeMode(3) /* 以改变视频纵横比的形式填充屏幕 */
        val Full = ResizeMode(4) /* 不改变视频纵横比的形式充满屏幕 */
        val Zoom = ResizeMode(5)
        val FixedRatio_16_9 = ResizeMode(6)
        val FixedRatio_4_3 = ResizeMode(7)
    }
}

/** 疑似去广告过滤所致的解析类错误码：触发禁用过滤自动重播一次。 */
private val AD_FILTER_FALLBACK_ERROR_CODES = setOf(
    PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
    PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
)

private fun Modifier.adaptiveLayout(
    aspectRatio: Float,
    resizeMode: ResizeMode = ResizeMode.Fit
) = layout { measurable, constraints ->
    val resizedConstraint = constraints.resizeForVideo(resizeMode, aspectRatio)
    val placeable = measurable.measure(resizedConstraint)
    layout(constraints.maxWidth, constraints.maxHeight) {
        // Center x and y axis relative to the layout
        placeable.placeRelative(
            x = (constraints.maxWidth - resizedConstraint.maxWidth) / 2,
            y = (constraints.maxHeight - resizedConstraint.maxHeight) / 2
        )
    }
}

private fun Modifier.defaultPlayerDragGestures(playerState: VideoPlayerState) =
    this.pointerInput(Unit) {
        var downX = 0f
        var downY = 0f
        var isChangePosition = false
        var isChangeVolume = false
        var isChangeBrightness = false
        var gestureDownPosition = 0L
        var gestureDownVolume = 0
        var gestureDownBrightness = 0f
        val maxFastForwardDuration = 180_000L // 最大快进时长为180秒
        val threshold = (12.dp).toPx() // 拖动距离超过12dp后开始计算
        val audioManager = playerState.audioManager
        val layoutParams = playerState.window.attributes
        detectDragGestures(
            onDragStart = { offset ->
                downX = offset.x
                downY = offset.y
                isChangePosition = false
                isChangeVolume = false
                isChangeBrightness = false
            }, onDragEnd = {
                if (isChangePosition) playerState.onSeeked()
                playerState.onChanged()
            }) { change, dragAmount ->
            val deltaX = change.position.x - downX
            var deltaY = change.position.y - downY
            val absDeltaX = abs(deltaX)
            val absDeltaY = abs(deltaY)
            if (!isChangePosition && !isChangeVolume && !isChangeBrightness
                && downY > size.height * 0.15f && downY < size.height * 0.9f
            ) {
                if (absDeltaX > threshold || absDeltaY > threshold) {
                    if (absDeltaX >= threshold) {
                        isChangePosition = true
                        gestureDownPosition = playerState.player.currentPosition
                    } else {
                        if (change.position.x < size.width * 0.5f) {
                            isChangeBrightness = true
                            if (layoutParams.screenBrightness < 0f) {
                                gestureDownBrightness = Settings.System.getInt(
                                    playerState.window.context.contentResolver,
                                    Settings.System.SCREEN_BRIGHTNESS
                                ).toFloat()
                            } else {
                                gestureDownBrightness = layoutParams.screenBrightness * 255
                            }
                        } else {
                            isChangeVolume = true
                            gestureDownVolume =
                                audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                        }
                    }
                }
            }
            if (isChangePosition && playerState.videoDurationMs.value > 0) {
                val deltaMs = deltaX / size.width * maxFastForwardDuration
                val seekTimePosition = gestureDownPosition + deltaMs
                val progress =
                    (seekTimePosition / playerState.videoDurationMs.value).coerceIn(0f..1f)
                playerState.onSeeking(progress)
            }
            if (isChangeVolume) {
                deltaY = -deltaY
                val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                val deltaV = (max * deltaY * 3 / size.height).toInt()
                audioManager.setStreamVolume(
                    AudioManager.STREAM_MUSIC, gestureDownVolume + deltaV, 0
                )
                val volumePercent = (gestureDownVolume + deltaV) / max.toFloat()
                playerState.onChangeVolume(volumePercent.coerceIn(0f..1f))
            }
            if (isChangeBrightness) {
                deltaY = -deltaY
                val deltaV = 255 * deltaY * 3 / size.height
                val brightnessPercent = ((gestureDownBrightness + deltaV) / 255)
                layoutParams.screenBrightness = brightnessPercent.coerceIn(0.01f..1f)
                playerState.window.attributes = layoutParams
                playerState.onChangeBrightness(brightnessPercent.coerceIn(0f..1f))
            }
        }
    }

private fun Modifier.defaultPlayerTapGestures(
    playerState: VideoPlayerState,
    haptics: HapticFeedback,
) = this.pointerInput(Unit) {
    detectTapGestures(
        onTap = {
            if (playerState.isControlUiVisible.value) {
                playerState.hideControlUi()
            } else {
                playerState.showControlUi()
            }
        },
        onDoubleTap = {
            if (playerState.isPlaying.value) {
                playerState.control.pause()
            } else {
                playerState.control.play()
            }
        },
        onLongPress = {
            if (playerState.isPlaying.value) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                playerState.onLongPress()
            }
        },
        onPress = {
            tryAwaitRelease() /* 等待按压结束 */
            if (playerState.isLongPress.value) {
                playerState.onDisLongPress()
            }
        }
    )
}

@Composable
private fun VideoPlayer(
    modifier: Modifier,
    playerState: VideoPlayerState,
    controller: @Composable () -> Unit
) {
    val haptics = LocalHapticFeedback.current

    Box(
        modifier = modifier
            .fillMaxSize()
            .defaultPlayerTapGestures(playerState, haptics)
            .defaultPlayerDragGestures(playerState)
    ) {

        AndroidView(
            modifier = Modifier
                .adaptiveLayout(
                    aspectRatio = playerState.videoSize.value.aspectRatio(),
                    resizeMode = playerState.videoResizeMode.value
                ),
            factory = { context ->
                SurfaceView(context).also {
                    playerState.player.setVideoSurfaceView(it)
                }
            }
        )

        AnimatedVisibility(
            visible = playerState.isControlUiVisible.value,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            controller()
        }
    }
}

/**
 * @param playerState state to attach to this composable.
 * @param lifecycleOwner required to manage the ExoPlayer instance.
 * @param controller you can use [VideoPlayerControl] or alternatively implement your own
 * */
@Composable
fun VideoPlayer(
    modifier: Modifier = Modifier,
    url: String,
    videoPosition: Long,
    playerState: VideoPlayerState,
    headers: Map<String, String> = emptyMap(),
    /** m3u8 去广告策略（默认关闭；播放页按源站与设置传入）。 */
    adFilterPolicy: AdFilterPolicy = AdFilterPolicy(enabled = false),
    /** 去广告日志标识（源站名）。 */
    adFilterLabel: String = "",
    lifecycleOwner: LifecycleOwner = LocalLifecycleOwner.current,
    /** 进入播放器/从后台回来时是否自动唤起控制栏（TV 直控模式传 false） */
    showControllerOnStart: Boolean = true,
    onBackPress: () -> Unit,
    controller: @Composable () -> Unit,
) {
    VideoPlayer(
        modifier = modifier,
        playerState = playerState,
        controller = controller
    )

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START ->
                    if (showControllerOnStart) playerState.showControlUi()
                Lifecycle.Event.ON_STOP -> playerState.player.pause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        playerState.registerListener()
        onDispose {
            playerState.unregisterListener()
            lifecycleOwner.lifecycle.removeObserver(observer)
            playerState.player.release()
        }
    }

    // 去广告播放层回退：过滤开启时若出现清单/容器解析类错误（疑似过滤所致），
    // 自动禁用过滤重播同一 URL 一次。网络类错误不触发——已有长重试窗口，
    // 且与过滤无关，触发只会让死链失败得更慢。策略被用户切换时重置回退状态。
    var adFilterFallback by remember(url, adFilterPolicy) { mutableStateOf(false) }
    val effectiveAdFilterPolicy =
        if (adFilterFallback) adFilterPolicy.copy(enabled = false) else adFilterPolicy

    DisposableEffect(playerState.player, url, effectiveAdFilterPolicy) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if (effectiveAdFilterPolicy.enabled &&
                    error.errorCode in AD_FILTER_FALLBACK_ERROR_CODES
                ) {
                    adFilterFallback = true
                }
            }
        }
        playerState.player.addListener(listener)
        onDispose { playerState.player.removeListener(listener) }
    }

    // 同一 URL 因策略变化（逃生口/开关/自动回退）重载时，从当前进度续播；
    // 换集（URL 变化）用传入的历史进度。
    var loadedUrl by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(url, effectiveAdFilterPolicy) {
        val player = playerState.player
        val isReload = loadedUrl == url
        val resumePosition = if (isReload) player.currentPosition else videoPosition
        val resumePlayWhenReady = if (isReload) player.playWhenReady else true
        if (isReload) playerState.clearError()
        player.setVideoUrl(url, headers, effectiveAdFilterPolicy, adFilterLabel)
        player.prepare()
        player.seekTo(resumePosition)
        player.playWhenReady = resumePlayWhenReady
        loadedUrl = url
        if (!isReload && showControllerOnStart) playerState.showControlUi()
    }

    BackHandler {
        onBackPress()
    }
}
