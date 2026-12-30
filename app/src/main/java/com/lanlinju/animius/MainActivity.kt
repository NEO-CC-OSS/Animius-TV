package com.lanlinju.animius

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.ViewCompat
import androidx.navigation.compose.rememberNavController
import com.lanlinju.animius.presentation.navigation.AnimeNavHost
import com.lanlinju.animius.presentation.navigation.Screen
import com.lanlinju.animius.presentation.screen.main.rememberMainTabState
import com.lanlinju.animius.presentation.screen.crash.CrashActivity
import com.lanlinju.animius.presentation.theme.AnimeTheme
import com.lanlinju.animius.data.remote.parse.CmsSource
import com.lanlinju.animius.util.SourceHolder
import com.lanlinju.animius.util.getCrashLogInfo
import com.lanlinju.animius.util.log
import com.lanlinju.animius.util.logCrashToFile
import dagger.hilt.android.AndroidEntryPoint
import kotlin.system.exitProcess

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 设置全局异常捕获处理
        setGlobalExceptionHandler()

        installSplashScreen()
        enableEdgeToEdge()

        //https://github.com/android/compose-samples/issues/1256
        ViewCompat.setOnApplyWindowInsetsListener(window.decorView) { _, insets -> insets }

        setContent {
            AnimeTheme {
                App()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // 2.1.1 / 11：回到前台时检查远程清单/白名单缓存（6 h TTL），过期才非阻塞后台刷新
        runCatching { CmsSource.sharedSourcesLoader.refreshIfWhitelistStale() }
            .onFailure { "回到前台刷新远程清单失败: $it".log("BehaviorTrace") }
    }

    private fun setGlobalExceptionHandler() {
        if (BuildConfig.DEBUG) return // 调试模式下使用控制台查看崩溃日志
        Thread.setDefaultUncaughtExceptionHandler { _, e ->
            logCrashToFile(e)
            launchCrashActivity(e)
        }
    }

    private fun launchCrashActivity(e: Throwable) {
        val crashLog = getCrashLogInfo(e)
        val intent = Intent(this, CrashActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            putExtra("crash_log", crashLog)
        }
        startActivity(intent)
        finish()
        exitProcess(0)
    }
}

@Composable
private fun App(modifier: Modifier = Modifier) {
    val navController = rememberNavController()
    // 2.1.1 / 13：主页页签选中状态放在 NavHost 之外持有（进详情页时 MainScreen 会离开组合，
    // 返回时选中页签不能丢；它同时是侧栏高亮与 pager 内容的唯一事实来源）。
    val mainTabState = rememberMainTabState()

    // TV 键盘/遥控器长按会导致按键重复(KeyDown repeat)，若组件未过滤重复事件，
    // 一次按压会连发数十次 navigate，把返回栈压满同一路由页——表现为"按返回原地跳转"。
    // 这里对所有导航统一做 500ms 去抖兜底（人手不可能 500ms 内触发两次同一路由导航，
    // 手机端行为不受影响）。
    val lastNavigateTimeMs = remember { mutableLongStateOf(0L) }
    val navigateDebounced: (Any) -> Unit = { route ->
        val now = SystemClock.uptimeMillis()
        if (now - lastNavigateTimeMs.longValue >= 500) {
            lastNavigateTimeMs.longValue = now
            "NAV $route".log("BehaviorTrace")
            navController.navigate(route)
        }
    }

    AnimeNavHost(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        navController = navController,
        mainTabState = mainTabState,
        onNavigateToAnimeDetail = { detailUrl, mode ->
            navigateDebounced(Screen.AnimeDetail(detailUrl, mode))
        },
        onNavigateToMetadataDetail = { metadataId, title ->
            // 元数据条目没有源站地址：进详情页后按标题自动解析可用源
            navigateDebounced(
                Screen.AnimeDetail(
                    detailUrl = "",
                    mode = SourceHolder.currentSourceMode,
                    metadataId = metadataId,
                    metadataTitle = title,
                )
            )
        },
        onNavigateToMetadataDetailInSource = { metadataId, title, source ->
            // 2.1.1 / 09 QA P1：收藏页打开有元数据 id 的收藏——只在该收藏的原源内解析，不跨源兜底
            navigateDebounced(
                Screen.AnimeDetail(
                    detailUrl = "",
                    mode = source,
                    metadataId = metadataId,
                    metadataTitle = title,
                    restrictSource = source.name,
                )
            )
        },
        onNavigateToVideoPlay = { parameters ->
            navigateDebounced(Screen.VideoPlayer(parameters))
        },
        onBackClick = {
            navController.popBackStack()
        },
        onNavigateToHistory = {
            navigateDebounced(Screen.HistoryScreen)
        },
        onNavigateToDownload = {
            navigateDebounced(Screen.Download)
        },
        onNavigateToDownloadDetail = { detailUrl, title ->
            navigateDebounced(Screen.DownloadDetail(detailUrl, title))
        },
        onNavigateToSearch = {
            navigateDebounced(Screen.Search())
        },
        onNavigateToSearchWithQuery = { query ->
            navigateDebounced(Screen.Search(query))
        },
        onNavigateToAppearance = {
            navigateDebounced(Screen.Appearance)
        },
        onNavigateToDanmakuSettings = {
            navigateDebounced(Screen.DanmakuSettings)
        },
    )
}
