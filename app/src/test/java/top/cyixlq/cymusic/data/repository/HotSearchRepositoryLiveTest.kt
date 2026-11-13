package top.cyixlq.cymusic.data.repository

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * 热搜接口的实网冒烟测试。
 *
 * 默认跳过，需要显式开启：
 * `LIVE_SMOKE=1 ./gradlew.bat test --tests "...HotSearchRepositoryLiveTest"`。
 */
class HotSearchRepositoryLiveTest {

    @Test
    fun hotWordsAreReturned() = runBlocking {
        assumeTrue(System.getenv("LIVE_SMOKE") == "1")
        val words = HotSearchRepository().hotWords()

        assertTrue("热搜应为非空", words.isNotEmpty())
        assertTrue("热搜词不应有空串", words.all { it.isNotBlank() })
        assertTrue("热搜词不应重复", words.distinct().size == words.size)
    }
}
