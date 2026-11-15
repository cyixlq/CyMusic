package top.cyixlq.cymusic.ui.batch

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import top.cyixlq.cymusic.data.repository.SourceGroup
import top.cyixlq.cymusic.data.repository.SwitchProposalState
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Song

/**
 * 批量换源列表的行必须同时给出原曲与目标曲的歌手名。
 *
 * 回归点：原先只渲染歌名与时长，同名不同版本（翻唱、伴奏、live）在列表里长得一模一样，
 * 用户没法判断哪一行需要手动改选——而这正是批量换源页存在的意义。
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class BatchSwitchRowArtistTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun song(platform: Platform, id: String, name: String, artist: String) = Song(
        platform = platform,
        id = id,
        name = name,
        artist = artist,
        album = null,
        duration = 215_000L,
        cover = null,
        availableQualities = emptyList(),
    )

    private fun setRow(row: BatchSwitchRow) {
        composeTestRule.setContent {
            MaterialTheme {
                Surface(modifier = Modifier) {
                    BatchSwitchRowItem(row = row, onToggle = {}, onPick = {})
                }
            }
        }
    }

    @Test
    fun rowShowsOriginArtist() {
        val origin = song(Platform.KW, "1", "晴天", "周杰伦")
        setRow(BatchSwitchRow(origin = origin, state = SwitchProposalState.NotFound))

        composeTestRule.onNodeWithText("周杰伦").assertExists()
    }

    /** 目标歌名与歌手合成一段文字，这里按整串断言，顺便固定住分隔符。 */
    @Test
    fun rowShowsTargetArtistAlongsideName() {
        val origin = song(Platform.KW, "1", "晴天", "周杰伦")
        val target = song(Platform.TX, "9", "晴天", "翻唱歌手")
        setRow(
            BatchSwitchRow(
                origin = origin,
                state = SwitchProposalState.Weak,
                groups = listOf(SourceGroup(Platform.TX, listOf(target))),
                target = target,
            ),
        )

        composeTestRule.onNodeWithText("晴天 · 翻唱歌手").assertExists()
    }

    /** 未搜到候选的行不该出现空的「→」行，只显示原曲。 */
    @Test
    fun rowWithoutTargetShowsOnlyOrigin() {
        val origin = song(Platform.KG, "2", "夜曲", "周杰伦")
        setRow(BatchSwitchRow(origin = origin, state = SwitchProposalState.NotFound))

        composeTestRule.onNodeWithText("周杰伦").assertExists()
        composeTestRule.onNodeWithText("→").assertDoesNotExist()
    }
}
