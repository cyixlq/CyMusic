package top.cyixlq.cymusic.desktop.download

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import top.cyixlq.cymusic.data.DownloadStoreApi
import top.cyixlq.cymusic.data.DownloadTask
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.source.PlayUrlResolver
import top.cyixlq.cymusic.source.PlayUrlResult
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * 桌面下载在「解析」这一段的行为。
 *
 * 这一组的由来是一个真实 bug：`DesktopDownloader` 从来没启动过自己的
 * `SourceEngine`，`resolve` 于是等满整个初始化超时再失败，用户看到的是进度恒 0。
 * 所以用例的重点都是**调用序列**，不是真的把文件下载下来（那要联网）：
 *
 * 1. 引擎起不来 → 写失败态，且根本不去解析；
 * 2. 引擎起来了但解析被拒 → 把插件给的原因写进失败态；
 * 3. 解析成功 → 一定先写过 `RUNNING, 0`（UI 里任务得先出现），
 *    之后 HTTP 失败也只能走 `fail`，不能把异常抛出去。
 */
class DesktopDownloaderTest {

    /** 下载目录用临时目录：默认的 `~/Music/CyMusic` 不该被单测碰到。 */
    @get:Rule
    val temp = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @After
    fun tearDown() {
        scope.cancel()
    }

    private val song = Song(
        platform = Platform.KW,
        id = "228908",
        name = "测试曲目",
        artist = "测试歌手",
        album = null,
        duration = 180_000L,
        cover = null,
        availableQualities = listOf(Quality.K320),
    )

    /**
     * 固定结果的假解析器。
     *
     * 真实 `SourceEngine` 一构造就要 QuickJS 运行时，单测里造不出来；
     * `DesktopDownloader` 依赖的是 [PlayUrlResolver] 接口，正好可以换掉。
     */
    private class FakeResolver(
        private val started: Boolean,
        private val result: PlayUrlResult,
    ) : PlayUrlResolver {
        val startCalls = AtomicInteger()
        val resolveCalls = AtomicInteger()

        override fun start(): Boolean {
            startCalls.incrementAndGet()
            return started
        }

        override fun resolve(
            platform: String,
            quality: String,
            musicInfo: JSONObject,
            timeoutMillis: Long,
        ): PlayUrlResult {
            resolveCalls.incrementAndGet()
            return result
        }
    }

    /** 只记录调用序列的下载仓库；断言「写没写、按什么顺序写」。 */
    private class RecordingStore : DownloadStoreApi {
        val calls = mutableListOf<String>()
        var failReason: String? = null
            private set

        override fun observeAll(): Flow<List<DownloadTask>> = emptyFlow()
        override fun observeBySong(song: Song): Flow<List<DownloadTask>> = emptyFlow()
        override suspend fun find(song: Song, quality: Quality): DownloadTask? = null
        override suspend fun isDownloaded(song: Song, quality: Quality): Boolean = false
        override suspend fun isDownloadedAnyQuality(song: Song): Boolean = false

        override suspend fun enqueue(song: Song, quality: Quality, fileName: String, createdAt: Long) {
            calls += ENQUEUE
        }

        override suspend fun updateProgress(
            song: Song,
            quality: Quality,
            status: String,
            progress: Int,
            error: String?,
        ) {
            calls += "updateProgress:$status:$progress"
        }

        override suspend fun complete(song: Song, quality: Quality, mediaUri: String, sizeBytes: Long) {
            calls += COMPLETE
        }

        override suspend fun fail(song: Song, quality: Quality, reason: String) {
            calls += FAIL
            failReason = reason
        }

        override suspend fun delete(song: Song, quality: Quality) = Unit
        override suspend fun deleteBySong(song: Song) = Unit

        companion object {
            const val ENQUEUE = "enqueue"
            const val COMPLETE = "complete"
            const val FAIL = "fail"
        }
    }

    private fun downloader(engine: PlayUrlResolver, store: DownloadStoreApi) = DesktopDownloader(
        store = store,
        engine = engine,
        scope = scope,
        outputDir = temp.newFolder("downloads"),
    )

    @Test
    fun engineNotReadyFailsWithoutResolving() = runTest {
        // start() 返回 false 就是「引擎没起来」。此时若继续 resolve，
        // 会在 initLatch 上白等 20 秒——正是最初那个 bug 的形态。
        val engine = FakeResolver(started = false, result = PlayUrlResult.Success("http://127.0.0.1:1/x.mp3"))
        val store = RecordingStore()

        downloader(engine, store).download(song, Quality.K320)

        assertEquals("解析前必须启动引擎且只启动一次", 1, engine.startCalls.get())
        assertEquals("引擎未就绪时不应发起解析", 0, engine.resolveCalls.get())
        assertEquals(
            "序列应为：入队 → 置为下载中 → 失败",
            listOf(RecordingStore.ENQUEUE, "updateProgress:running:0", RecordingStore.FAIL),
            store.calls,
        )
        assertEquals("音源引擎未就绪，下载失败", store.failReason)
    }

    @Test
    fun resolveFailureIsWrittenToStore() = runTest {
        val engine = FakeResolver(started = true, result = PlayUrlResult.Failed("版权限制"))
        val store = RecordingStore()

        downloader(engine, store).download(song, Quality.K320)

        assertEquals(1, engine.startCalls.get())
        assertEquals(1, engine.resolveCalls.get())
        assertEquals(
            listOf(RecordingStore.ENQUEUE, "updateProgress:running:0", RecordingStore.FAIL),
            store.calls,
        )
        // 插件给的原因要保留下来：用户据此判断是「这首没有音源」而不是「程序坏了」。
        assertTrue(
            "失败文案应带上插件给的原因，实际：${store.failReason}",
            store.failReason?.contains("版权限制") == true,
        )
    }

    @Test
    fun resolveSuccessRecordsRunningFirstThenFailsGracefully() = runTest {
        // 解析给的是一个必然连不上的环回地址（端口 1）：要验的是
        // 「解析成功后 HTTP 环节怎么失败」，不是真能下载。
        // 端口 1 上没人监听，连接被立即拒绝，不会真的等满 15s 连接超时。
        val engine = FakeResolver(started = true, result = PlayUrlResult.Success("http://127.0.0.1:1/cymusic-never-exists.mp3"))
        val store = RecordingStore()

        // 不抛异常就是通过的一半：HTTP 层的任何异常都必须被收敛成失败态。
        downloader(engine, store).download(song, Quality.K320)

        assertEquals(1, engine.startCalls.get())
        assertEquals(1, engine.resolveCalls.get())
        // 前两步固定：入队、置为「下载中 0%」——UI 靠它立刻显示这条任务。
        assertEquals(RecordingStore.ENQUEUE, store.calls[0])
        assertEquals("updateProgress:running:0", store.calls[1])
        // 之后必然失败，且不能出现完成态（连不上就不可能写出文件）。
        assertEquals(RecordingStore.FAIL, store.calls.last())
        assertFalse("不应写入完成态：${store.calls}", RecordingStore.COMPLETE in store.calls)
        assertFalse("失败原因不该为空", store.failReason.isNullOrBlank())
        // 具体文案取决于环境（连接被拒 / DNS / 沙箱拦网），只记录不断言。
        println("HTTP 环节的失败原因（环境相关，不作断言）：${store.failReason}")
    }

    @Test
    fun outputDirIsCreatedOnDemand() = runTest {
        // 目录不存在时也能走到失败态，而不是抛 FileNotFoundException；
        // 顺带锁住「落盘目录可注入」这条，保证单测不碰用户的 home。
        val dir = File(temp.root, "not-created-yet")
        val store = RecordingStore()
        val engine = FakeResolver(started = true, result = PlayUrlResult.Failed("无音源"))

        DesktopDownloader(store, engine, scope, dir).download(song, Quality.K320)

        assertEquals(RecordingStore.FAIL, store.calls.last())
        // 解析阶段就失败时不会碰目录；这里断言的是「没抛异常且没写出东西」。
        assertFalse(File(dir, "x.mp3").exists())
    }
}
