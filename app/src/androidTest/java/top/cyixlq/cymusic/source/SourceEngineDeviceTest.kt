package top.cyixlq.cymusic.source

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class SourceEngineDeviceTest {

    @Test
    fun engineBootsAndReportsSources() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val engine = SourceEngine(AndroidSourcePlatform(context))
        try {
            assertTrue("engine failed to initialize", engine.start())
            val sources = engine.sources
            assertTrue("init sources missing", sources != null && sources.length() > 0)
        } finally {
            engine.shutdown()
        }
    }

    @Test
    fun musicUrlReturnsHttpUrlForSupportedQuality() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val engine = SourceEngine(AndroidSourcePlatform(context))
        try {
            assertTrue("engine failed to initialize", engine.start())
            val latch = CountDownLatch(1)
            var url: String? = null
            val sample = JSONObject()
                .put("id", "228908")
                .put("name", "晴天")
                .put("singer", "周杰伦")
                .put("source", "kw")
                .put("interval", "04:29")
                .put("songmid", "228908")
            // Task 3 起回调签名是 `(PlayUrlResult) -> Unit`（此前是 String），
            // 这个测试自 d24bcec 后就与实现脱节，编译验收时暴露出来。
            engine.musicUrl("kw", "320k", sample) { result ->
                if (result is PlayUrlResult.Success) url = result.url
                latch.countDown()
            }
            assertTrue("musicUrl timed out", latch.await(20, TimeUnit.SECONDS))
            assertTrue("no http url returned: $url", url?.startsWith("http") == true)
        } finally {
            engine.shutdown()
        }
    }
}
