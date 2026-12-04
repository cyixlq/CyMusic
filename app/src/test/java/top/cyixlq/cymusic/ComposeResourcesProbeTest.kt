package top.cyixlq.cymusic

import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import org.jetbrains.compose.resources.stringResource
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.play_all
import top.cyixlq.cymusic.resources.song_search_hint
import top.cyixlq.cymusic.resources.value_percent

/**
 * 探针：Robolectric 能否从 APK assets 读到 Compose Resources 的 .cvr。
 *
 * **本测试必须经 `Res` 取资源；改成 app `R` 会让它失去意义。**
 *
 * 原因：`Res` 走的是 `:shared` 打包进 assets 的 `.cvr`（首次读要过 IO），
 * 而 app `R` 走的是 `:app/src/main/res` 编译出的 Android 资源表——两者是**两套独立的**
 * 存储。探针存在的唯一目的就是证明前者在 Robolectric 下可读；换成 `R` 之后它退化成
 * 「Android 资源表可读」（一个无需证明的事实），即使 `.cvr` 整体损坏也照样全绿。
 *
 * 本轮（Task 10）之后 `:app` 只剩 12 条 Android 系统通道专用文案，
 * [sharedOnlyStringIsReadableThroughRes] 断言的 key 在 app `R` 里根本不存在——
 * 有人把探针改成读 `R` 会直接编译失败，而不是悄悄变绿。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ComposeResourcesProbeTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun composeResourcesStringIsReadableUnderRobolectric() {
        composeTestRule.setContent {
            Text(stringResource(Res.string.play_all))
        }
        composeTestRule.onNodeWithText("播放全部").assertIsDisplayed()
    }

    /**
     * 只存在于 `:shared` 的文案，经 `Res` 读得到。
     *
     * `song_search_hint` 在 app 的 `strings.xml` 里没有同名条目（Task 10 之后 app 只剩
     * 系统通道的 12 条），所以这条断言一旦变绿就说明读的确实是共享模块的 `.cvr`，
     * 不可能是 app `R` 兜上来的同值文案。
     */
    @Test
    fun sharedOnlyStringIsReadableThroughRes() {
        composeTestRule.setContent {
            Text(stringResource(Res.string.song_search_hint))
        }
        composeTestRule.onNodeWithText("请输入歌曲名或歌手名").assertIsDisplayed()
    }

    /**
     * 百分号格式化回归：`value_percent` 的模板是 `%1$d%`，渲染必须是 `50%`。
     *
     * Compose Resources 的格式化不是 `String.format`，而是
     * `%(\d+)\$[ds]` 的正则替换（见 `StringResourcesUtils.replaceWithArgs`）——
     * 它**不认 `%%` 转义**，模板里写 `%1$d%%` 会原样渲染成 `50%%`。
     *
     * 这条断言守着 Task 2 修掉的这个问题：模板若被改回 `%1$d%%`，
     * 只有真机看界面才会发现，单测和编译都不会报错。同理 `download_status_running`
     * 也必须是单个 `%`。
     */
    @Test
    fun percentPlaceholderRendersSinglePercentSign() {
        composeTestRule.setContent {
            Text(stringResource(Res.string.value_percent, 50))
        }
        composeTestRule.onNodeWithText("50%").assertIsDisplayed()
    }
}
