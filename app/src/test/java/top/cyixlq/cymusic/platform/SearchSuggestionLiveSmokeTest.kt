package top.cyixlq.cymusic.platform

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import top.cyixlq.cymusic.platform.kg.KgPlatformApi
import top.cyixlq.cymusic.platform.kw.KwPlatformApi
import top.cyixlq.cymusic.platform.mg.MgPlatformApi
import top.cyixlq.cymusic.platform.tx.TxPlatformApi
import top.cyixlq.cymusic.platform.wy.WyPlatformApi

/**
 * 搜索联想的实网冒烟测试。
 *
 * 默认跳过，需要显式开启：
 * `LIVE_SMOKE=1 ./gradlew.bat test --tests "...SearchSuggestionLiveSmokeTest"`。
 */
class SearchSuggestionLiveSmokeTest {

    private val live = System.getenv("LIVE_SMOKE") == "1"

    private val apis = listOf(
        "kw" to KwPlatformApi(),
        "kg" to KgPlatformApi(),
        "tx" to TxPlatformApi(),
        "mg" to MgPlatformApi(),
        "wy" to WyPlatformApi(),
    )

    @Test
    fun everyPlatformReturnsSuggestions() = runBlocking {
        assumeTrue(live)
        for ((name, api) in apis) {
            val suggestions = api.searchSuggestions("七里")
            assertTrue("$name 应返回联想词", suggestions.isNotEmpty())
            assertTrue(
                "$name 的联想词必须可用作搜索关键词",
                suggestions.all { it.keyword.isNotBlank() },
            )
            // 用户输入的「七里」应在候选里有对应，否则联想没有意义。
            assertTrue(
                "$name 的联想词应与输入相关：${suggestions.take(3).map { it.keyword }}",
                suggestions.any { it.keyword.contains("七里") },
            )
        }
    }

    @Test
    fun suggestionsAreDeduplicatedAndBounded() = runBlocking {
        assumeTrue(live)
        for ((name, api) in apis) {
            val suggestions = api.searchSuggestions("七里")
            assertTrue(
                "$name 的联想词不应重复",
                suggestions.map { it.keyword }.distinct().size == suggestions.size,
            )
            assertTrue("$name 的联想词应去重且限长，实际 ${suggestions.size}", suggestions.size <= 10)
        }
    }
}
