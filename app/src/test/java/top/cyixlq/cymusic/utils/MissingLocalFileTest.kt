package top.cyixlq.cymusic.utils

import java.io.FileNotFoundException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.model.bean.isLocalFile

/**
 * 本地文件被删除后的判定。
 *
 * 需求：本地/下载列表里的文件被删掉后播放要提示「文件已删除」并自动播下一首，
 * 队列里没有更多歌时停止播放。这里固定「什么算文件缺失」与「何时能跳过」两条判定。
 */
class MissingLocalFileTest {

    /** 复刻 [PlaybackRepository] 里判断文件缺失的条件：错误码 + 异常链里的 FileNotFoundException。 */
    private fun isMissingFile(cause: Throwable?): Boolean =
        generateSequence(cause) { it.cause }.any { it is FileNotFoundException }

    private fun song(platform: Platform, localUri: String? = null) = Song(
        platform = platform,
        id = "1",
        name = "被删的歌",
        artist = "歌手",
        album = null,
        duration = 1000L,
        cover = null,
        availableQualities = emptyList(),
        localUri = localUri,
    )

    @Test
    fun fileNotFoundInCauseChainCountsAsMissing() {
        assertTrue(isMissingFile(FileNotFoundException("no such file")))
    }

    /** ExoPlayer 会把底层异常包一层，必须沿 cause 链找。 */
    @Test
    fun wrappedFileNotFoundIsDetected() {
        val wrapped = RuntimeException("source failed", FileNotFoundException("gone"))

        assertTrue(isMissingFile(wrapped))
    }

    @Test
    fun otherErrorsAreNotTreatedAsMissing() {
        assertFalse(isMissingFile(java.io.IOException("network reset")))
        assertFalse(isMissingFile(null))
    }

    /** 只有本地文件才走「文件已删除」分支；在线歌继续走音质降级。 */
    @Test
    fun onlyLocalSongsAreEligible() {
        assertTrue(song(Platform.LOCAL).isLocalFile)
        assertTrue(song(Platform.KW, "content://media/external/audio/media/9").isLocalFile)
        assertFalse("在线歌不走这个分支", song(Platform.KW).isLocalFile)
    }

    /**
     * 队列里还有歌 → 自动跳下一首；只有一首或单曲循环 → 停下。
     * 与既有的 [shouldSkipAfterFailure] 共用同一条规则，避免两套语义。
     */
    @Test
    fun skipRulesMatchGeneralFailure() {
        assertTrue(shouldSkipAfterFailure(PLAYER_REPEAT_ALL, 3, true))
        assertFalse("单曲循环不跳", shouldSkipAfterFailure(PLAYER_REPEAT_ONE, 3, true))
        assertFalse("队列只有一首时停下", shouldSkipAfterFailure(PLAYER_REPEAT_ALL, 1, false))
        assertFalse("已是最后一首时不跳", shouldSkipAfterFailure(PLAYER_REPEAT_ALL, 3, false))
    }

    private companion object {
        const val PLAYER_REPEAT_ONE = 1
        const val PLAYER_REPEAT_ALL = 2
    }
}
