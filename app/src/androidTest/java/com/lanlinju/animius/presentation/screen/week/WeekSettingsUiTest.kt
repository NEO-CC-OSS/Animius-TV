package com.lanlinju.animius.presentation.screen.week

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 周表「更多」菜单与「默认设置」对话框（2.1.1 / 08）：
 * - 菜单里不再有「切换动漫源」（和已并入默认设置的「修改域名」）；
 * - 默认设置里有「默认播放源」和「动漫源域名」，点了能打开对应子页（自动 / 指定源 / 选源改域名）。
 *
 * 只点开、不点「确认」，不写任何偏好。
 */
@RunWith(AndroidJUnit4::class)
class WeekSettingsUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun moreMenuHasNoSwitchSourceEntry() {
        composeRule.setContent {
            MaterialTheme(colorScheme = lightColorScheme()) {
                DropdownMenu(
                    expanded = true,
                    onDismissMenu = {},
                    onDefaultSettingsClick = {},
                    onNavigateToAppearance = {},
                    onNavigateToDanmakuSettings = {},
                    onCheckUpdate = {},
                    onOpenGithub = {},
                )
            }
        }
        composeRule.waitForIdle()

        assertEquals(
            "周表「更多」里不该再有「切换动漫源」",
            0,
            composeRule.onAllNodesWithText("切换动漫源").fetchSemanticsNodes().size,
        )
        assertEquals(
            "「修改域名」已并入默认设置，菜单里不该再有一份",
            0,
            composeRule.onAllNodesWithText("修改域名").fetchSemanticsNodes().size,
        )
        // 其它入口还在
        composeRule.onNodeWithText("默认设置").assertExists()
        composeRule.onNodeWithText("外观设置").assertExists()
    }

    @Test
    fun defaultSettingsOpensPlaybackSourceAndDomainSubPages() {
        composeRule.setContent {
            MaterialTheme(colorScheme = lightColorScheme()) {
                SettingsDialog(onDismissRequest = {})
            }
        }
        composeRule.waitForIdle()

        // 根页：两个新入口
        composeRule.onNodeWithText("默认播放源").assertExists()
        composeRule.onNodeWithText("动漫源域名").assertExists()

        // 「默认播放源」子页：自动（推荐）+ 4 个可选源
        composeRule.onNodeWithText("默认播放源").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("自动（推荐）").assertExists()
        listOf("Lz", "Bf", "Md", "Silisili").forEach { name ->
            assertTrue("默认播放源子页应有 $name", composeRule.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty())
        }
        composeRule.onNodeWithText("确认").assertExists()
        composeRule.onNodeWithText("返回").performClick()
        composeRule.waitForIdle()

        // 「动漫源域名」子页：先选源，再改域名
        composeRule.onNodeWithText("动漫源域名").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("先选源再改域名；留空保存即恢复默认域名；自动选源仍会尝试全部候选域名").assertExists()
        composeRule.onNodeWithText("确认").assertExists()
        composeRule.onNodeWithText("取消").assertExists()
    }
}
