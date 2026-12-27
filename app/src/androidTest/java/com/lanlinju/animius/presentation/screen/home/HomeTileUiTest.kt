package com.lanlinju.animius.presentation.screen.home

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lanlinju.animius.util.SourceMode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 首页左上角（2.1.1 / 08）：不再显示当前源名，也不再有那个按了没反应的 TV 空焦点项。
 *
 * 只验证 [HomeTile] 组件在 TV/宽屏（模拟器是横屏）下的渲染：没有源名文本、没有任何可聚焦节点。
 * 手机非宽屏的「动漫」大字（选背景图）与布局切换按钮不在此测试范围。
 */
@RunWith(AndroidJUnit4::class)
class HomeTileUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun tileShowsNoSourceNameAndNoFocusTarget() {
        composeRule.setContent {
            MaterialTheme(colorScheme = lightColorScheme()) {
                HomeTile(
                    useGridLayout = false,
                    onSwitchGridLayout = {},
                )
            }
        }
        composeRule.waitForIdle()

        SourceMode.entries.filter { it.selectable }.forEach { mode ->
            val nodes = composeRule.onAllNodesWithText(mode.name).fetchSemanticsNodes()
            assertEquals("首页左上角不该再显示源名 ${mode.name}", 0, nodes.size)
        }
        val focusables = composeRule.onAllNodes(isFocusable()).fetchSemanticsNodes()
        assertEquals("首页左上角不该再有可聚焦节点（原空焦点项）", 0, focusables.size)
    }
}
