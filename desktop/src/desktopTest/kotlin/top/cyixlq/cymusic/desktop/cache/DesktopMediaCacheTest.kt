package top.cyixlq.cymusic.desktop.cache

import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import top.cyixlq.cymusic.desktop.localmusic.JaudioTaggerMetadataReader.Companion.sha1
import top.cyixlq.cymusic.source.PlayCacheKeys
import java.io.File
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

/**
 * 桌面媒体缓存代理（阶段 9 §5.7.1）。
 *
 * 全部用例都在回环地址上跑真实 HTTP，**不碰外网**：
 * - 上游是一个同样用 `com.sun.net.httpserver` 起的假 CDN，只回固定字节；
 * - 代理是 [DesktopMediaCache] 本体，用 `127.0.0.1:0` 随机端口。
 *
 * 用真 HTTP 而不是直接调内部方法，是因为这个组件最容易出错的地方恰恰在
 * 协议层：VLC 拖进度条发 `Range`，代理不回 `206` + `Content-Range` 就会
 * 让拖动失效或整首重拉（plan Review Focus 3）。
 *
 * 断言「上游只被调用一次」而不是「两次请求都很快」：命中缓存的行为差异只在
 * 出不出网这一件事上，用耗时判断既不稳也不说明问题。
 */
class DesktopMediaCacheTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val http = HttpClient.newHttpClient()

    /** 假 CDN。每个用例一份，`hits` 就是「代理回源了几次」。 */
    private lateinit var upstream: FakeUpstream

    /** 被缓存的那首歌的字节：0..255 循环 4 遍，任何一段都能按值校验。 */
    private val payload = ByteArray(1024) { (it % 256).toByte() }

    @Before
    fun setUp() {
        upstream = FakeUpstream(payload)
    }

    @After
    fun tearDown() {
        upstream.close()
    }

    /** 1. 首次 200 + 完整字节；第二次走盘，上游只被调用一次。 */
    @Test
    fun firstRequestDownloadsSecondServesFromDisk() {
        val key = MediaCacheKey.of("kw", "228908", "flac")
        DesktopMediaCache(cacheDir = cacheDir()).use { cache ->
            val url = cache.register(key, upstream.url("song.flac")) ?: error("代理没起来")
            assert(cache.baseUrl != null) { "正常路径下 baseUrl 不应为 null" }

            val first = get(url)
            assert(first.statusCode() == 200) { "首次应是 200，实际 ${first.statusCode()}" }
            assert(first.body().contentEquals(payload)) { "首次应拿到完整字节" }
            assert(upstream.hits.get() == 1) { "首次应回源一次，实际 ${upstream.hits.get()}" }

            val second = get(url)
            assert(second.statusCode() == 200) { "二次应是 200，实际 ${second.statusCode()}" }
            assert(second.body().contentEquals(payload)) { "二次应拿到同样的字节" }
            assert(upstream.hits.get() == 1) {
                "二次请求应命中磁盘、不再回源，实际上游被调用 ${upstream.hits.get()} 次"
            }
            assert(cache.sizeBytes() == payload.size.toLong()) {
                "缓存占用应等于一首歌的大小，实际 ${cache.sizeBytes()}"
            }
        }
    }

    /** 2. `Range: bytes=10-19` → 206 + `Content-Range` + 恰好 10 字节。 */
    @Test
    fun closedRangeServesSliceFromDisk() {
        val key = MediaCacheKey.of("kw", "1", "320k")
        DesktopMediaCache(cacheDir = cacheDir()).use { cache ->
            val url = cache.register(key, upstream.url("a.mp3")) ?: error("代理没起来")
            get(url) // 先落盘，让下面这条走「命中缓存 + Range」的分支。

            val response = get(url, "bytes=10-19")
            assert(response.statusCode() == 206) { "Range 命中应是 206，实际 ${response.statusCode()}" }
            assert(response.headers().firstValue("Content-Range").orElse(null) == "bytes 10-19/${payload.size}") {
                "Content-Range 不符：${response.headers().firstValue("Content-Range").orElse("<缺失>")}"
            }
            assert(response.headers().firstValue("Accept-Ranges").orElse(null) == "bytes") {
                "应声明 Accept-Ranges: bytes"
            }
            assert(response.headers().firstValue("Content-Length").orElse(null) == "10") {
                "Content-Length 应是 10，实际 ${response.headers().firstValue("Content-Length").orElse("<缺失>")}"
            }
            val body = response.body()
            assert(body.size == 10) { "响应体应是 10 字节，实际 ${body.size}" }
            assert(body.contentEquals(payload.copyOfRange(10, 20))) { "区间字节内容不符" }
            assert(upstream.hits.get() == 1) { "命中的 Range 请求不该回源，实际上游 ${upstream.hits.get()} 次" }
        }
    }

    /**
     * 3. 开区间 `Range: bytes=10-` → 206 + `bytes 10-(N-1)/N`。
     *
     * 这条**故意不回源两次**：直接对一首还没落盘的歌发 Range 请求，
     * 走的正是「未命中 + Range」这条最容易写错的路（上游可能只回一段，
     * 但我们照样得先拿到整首）。写完再断言整首已在盘上。
     */
    @Test
    fun openEndedRangeOnColdCacheFetchesWholeSongThenSlices() {
        val key = MediaCacheKey.of("kw", "2", "320k")
        DesktopMediaCache(cacheDir = cacheDir()).use { cache ->
            val url = cache.register(key, upstream.url("b.mp3")) ?: error("代理没起来")

            val response = get(url, "bytes=10-")
            assert(response.statusCode() == 206) { "冷启动的 Range 也应是 206，实际 ${response.statusCode()}" }
            assert(
                response.headers().firstValue("Content-Range").orElse(null) ==
                    "bytes 10-${payload.size - 1}/${payload.size}",
            ) {
                "Content-Range 不符：${response.headers().firstValue("Content-Range").orElse("<缺失>")}"
            }
            val body = response.body()
            assert(body.size == payload.size - 10) { "响应体应是 N-10 字节，实际 ${body.size}" }
            assert(body.contentEquals(payload.copyOfRange(10, payload.size))) { "区间字节内容不符" }
            assert(cache.sizeBytes() == payload.size.toLong()) {
                "整首模型：Range 请求也要把整首落盘，实际 ${cache.sizeBytes()}"
            }
        }
    }

    /**
     * 4. 上限只装得下 2 首、请求第 3 首 → 最旧的被整首删掉，受保护的键保留。
     *
     * 时钟用递增计数器：真实毫秒分不出三首的先后，淘汰会退化成哈希顺序（随机红）。
     */
    @Test
    fun evictsLeastRecentlyUsedWholeSongsAndSkipsProtected() {
        val clock = AtomicInteger(0)
        DesktopMediaCache(
            cacheDir = cacheDir(),
            now = { clock.incrementAndGet().toLong() },
        ).use { cache ->
            val songSize = payload.size.toLong()
            cache.applyLimit(songSize * 2)

            fun request(name: String): String {
                val url = cache.register(MediaCacheKey.of("kw", name, "320k"), upstream.url("$name.mp3"))
                    ?: error("代理没起来")
                assert(get(url).statusCode() == 200) { "$name 应下载成功" }
                return url
            }

            // 第 1 首：最旧，稍后应被淘汰。
            request("oldest")
            // 第 2 首：之后被 protectCurrent 保护。
            request("protected")
            cache.protectCurrent(MediaCacheKey.of("kw", "protected", "320k"))
            // 第 3 首：触发淘汰。
            request("newest")

            val remaining = cacheDir().listFiles().orEmpty().map { it.length() }
            assert(cache.sizeBytes() <= songSize * 2) {
                "淘汰后不应超出上限，实际 ${cache.sizeBytes()} > ${songSize * 2}"
            }
            val protectedHash = MediaCacheKey.fileName(MediaCacheKey.of("kw", "protected", "320k"))
            val newestHash = MediaCacheKey.fileName(MediaCacheKey.of("kw", "newest", "320k"))
            val oldestHash = MediaCacheKey.fileName(MediaCacheKey.of("kw", "oldest", "320k"))
            assert(File(cacheDir(), protectedHash).isFile) { "受保护的键不该被淘汰" }
            assert(File(cacheDir(), newestHash).isFile) { "最新的键不该被淘汰" }
            assert(!File(cacheDir(), oldestHash).exists()) { "最旧的键应被整首删除" }
            assert(remaining.size == 2) { "上限 2 首时应只剩 2 个文件，实际 $remaining" }
        }
    }

    /** 5. `clear()` 后占用归 0。 */
    @Test
    fun clearDropsEverything() {
        DesktopMediaCache(cacheDir = cacheDir()).use { cache ->
            val url = cache.register(MediaCacheKey.of("kw", "9", "flac"), upstream.url("c.flac"))
                ?: error("代理没起来")
            assert(get(url).statusCode() == 200)
            assert(cache.sizeBytes() > 0L) { "清空前应先有占用" }

            val cleared = cache.clear()
            assert(cleared == payload.size.toLong()) { "应返回清理掉的字节数，实际 $cleared" }
            assert(cache.sizeBytes() == 0L) { "清空后占用应为 0，实际 ${cache.sizeBytes()}" }
            assert(cacheDir().listFiles().orEmpty().isEmpty()) { "清空后目录应为空" }

            // 清空后同一首还能重新下载（映射仍在，只是字节没了）。
            assert(get(url).statusCode() == 200) { "清空后应能重新回源" }
            assert(cache.sizeBytes() == payload.size.toLong())
        }
    }

    /**
     * 6. 绑定失败：不抛、`baseUrl == null`、其余接口退化为空操作。
     *
     * 注入一个直接抛异常的 `bind`，而不是真去抢端口——抢端口既慢又不稳，
     * 而且不同机器的端口占用情况不一样。
     */
    @Test
    fun bindFailureDegradesToNoop() {
        val cache = DesktopMediaCache(
            cacheDir = cacheDir(),
            bind = { error("Address already in use") },
        )
        cache.use {
            assert(cache.baseUrl == null) { "绑定失败时 baseUrl 必须为 null" }
            assert(cache.register(MediaCacheKey.of("kw", "1", "flac"), "https://x/y.mp3") == null) {
                "绑定失败时不应给出代理地址"
            }
            // 四个对外接口都不抛，且报 0。
            assert(cache.sizeBytes() == 0L)
            assert(cache.clear() == 0L)
            cache.applyLimit(1024L)
            cache.evictIfNeeded()
            cache.protectCurrent(null)
        }
    }

    /** 缓存键的纯函数：与 Android 的 `PlayCacheKeys` 同源，文件名只含十六进制。 */
    @Test
    fun cacheKeyMapsToStableHexFileName() {
        val key = MediaCacheKey.of("kw", "228908", "flac")
        assert(key == PlayCacheKeys.format("kw", "228908", "flac")) { "键格式应与 Android 一致" }
        assert(MediaCacheKey.fileName(key) == sha1(key)) { "文件名应是键的 sha1" }
        assert(MediaCacheKey.fileName(key).length == 40)
        assert(MediaCacheKey.fileName(key).all { it in "0123456789abcdef" }) { "文件名应全是十六进制" }
        // 不同音质是不同缓存项（同一首歌的 320k 与 flac 不共用字节）。
        assert(MediaCacheKey.fileName(MediaCacheKey.of("kw", "228908", "320k")) != MediaCacheKey.fileName(key))
        assert(MediaCacheKey.relativePath(key) == "media/${MediaCacheKey.fileName(key)}")
    }

    /**
     * 上游无视 `Range`（只回 200 整首）时，代理仍必须给出客户端要的那一段。
     *
     * plan 明确点名了这条回退路径。这里的实现选择是「回源永远取整首、切片只对自己
     * 盘上的文件做」，所以上游认不认 Range 对结果没有影响——这条用例就是钉住这个性质，
     * 防止将来有人为了「省带宽」改成透传上游的 Range。
     */
    @Test
    fun slicesLocallyEvenWhenUpstreamIgnoresRange() {
        upstream.close()
        upstream = FakeUpstream(payload, honourRange = false)
        DesktopMediaCache(cacheDir = cacheDir()).use { cache ->
            val url = cache.register(MediaCacheKey.of("kw", "8", "flac"), upstream.url("e.flac"))
                ?: error("代理没起来")

            val response = get(url, "bytes=10-19")
            assert(response.statusCode() == 206) { "应是 206，实际 ${response.statusCode()}" }
            assert(response.headers().firstValue("Content-Range").orElse(null) == "bytes 10-19/${payload.size}") {
                "Content-Range 不符：${response.headers().firstValue("Content-Range").orElse("<缺失>")}"
            }
            assert(response.body().contentEquals(payload.copyOfRange(10, 20))) { "区间字节内容不符" }
            assert(upstream.hits.get() == 1) { "应只回源一次" }
        }
    }

    /** 越界的 `Range` 回 416，而不是把整个文件当 200 发出去（那会让 VLC 以为拖动没生效）。 */
    @Test
    fun unsatisfiableRangeReturns416() {
        DesktopMediaCache(cacheDir = cacheDir()).use { cache ->
            val url = cache.register(MediaCacheKey.of("kw", "7", "flac"), upstream.url("f.flac"))
                ?: error("代理没起来")
            val response = get(url, "bytes=${payload.size + 100}-")
            assert(response.statusCode() == 416) { "越界 Range 应是 416，实际 ${response.statusCode()}" }
            assert(response.headers().firstValue("Content-Range").orElse(null) == "bytes */${payload.size}") {
                "416 应带 Content-Range: bytes */size"
            }
        }
    }

    /**
     * 同一首歌并发请求只回源一次。
     *
     * 这是 `ConcurrentHashMap<String, CompletableFuture<File>>` 存在的理由：
     * VLC 起播时会同时探测元数据与正文，两个请求撞在一起很常见。
     */
    @Test
    fun concurrentRequestsForSameKeyDownloadOnce() {
        DesktopMediaCache(cacheDir = cacheDir()).use { cache ->
            val url = cache.register(MediaCacheKey.of("kw", "5", "flac"), upstream.url("d.flac"))
                ?: error("代理没起来")
            val statuses = CopyOnWriteArrayList<Int>()
            val failures = CopyOnWriteArrayList<Throwable>()
            // 同时发 4 个请求，用一个闩锁让他们尽可能挤在同一瞬间。
            val gate = CountDownLatch(1)
            val threads = (1..4).map {
                Thread {
                    runCatching {
                        gate.await()
                        statuses += get(url).statusCode()
                    }.onFailure { failures += it }
                }.apply { isDaemon = true; start() }
            }
            gate.countDown()
            threads.forEach { it.join(30_000L) }

            assert(failures.isEmpty()) { "并发请求不该失败：$failures" }
            assert(statuses.size == 4) { "四个请求都应返回，实际 ${statuses.size}" }
            assert(statuses.all { it == 200 }) { "并发请求都应是 200，实际 $statuses" }
            assert(upstream.hits.get() == 1) {
                "同键并发只该回源一次，实际 ${upstream.hits.get()} 次"
            }
        }
    }

    // ---- 辅助 ----

    /**
     * 「盘上已经有这一整首」→ 不经过上游就能拿到可播放地址。
     *
     * 这是离线播放唯一的入口：断网时解析必定失败，只有完全不依赖上游地址才能命中。
     * 断言的落点是「能读到字节且上游一次都没被调用」。
     */
    @Test
    fun localUrlIfCachedServesFileWithoutUpstream() {
        val key = MediaCacheKey.of("kw", "offline-1", "flac")
        upstream.close() // 上游从一开始就不在：模拟断网，任何回源都会失败。
        DesktopMediaCache(cacheDir = cacheDir()).use { cache ->
            // 冷启动时盘上还没有字节。
            assert(cache.localUrlIfCached(key) == null) { "盘上没有文件时不该给出地址" }

            // 按 sha1 预置字节，模拟「上次运行缓存过」。
            File(cacheDir(), MediaCacheKey.fileName(key)).writeBytes(payload)

            val url = cache.localUrlIfCached(key)
            assert(url != null) { "盘上有整首时应给出代理地址" }
            assert(url!!.startsWith("http://127.0.0.1:")) { "应是回环地址，实际 $url" }
            assert(url.endsWith("/media/${MediaCacheKey.fileName(key)}")) {
                "地址里应是 平台:ID:音质 的 sha1，实际 $url"
            }
            // 这个地址必须真的能读出字节（而不是只拼了个字符串）。
            val response = get(url)
            assert(response.statusCode() == 200) { "离线命中应回 200，实际 ${response.statusCode()}" }
            assert(response.body().contentEquals(payload)) { "离线命中应拿到完整字节" }
        }
    }

    /**
     * [DesktopMediaCache.clear] 只删字节不删登记，所以「索引里有」不等于「盘上有」。
     *
     * 这一条钉住 [localUrlIfCached] 的第三个条件：清空缓存之后必须回到联网解析，
     * 否则会给出一个只能回 502 的地址，表现为「点了清空缓存，歌放不出来了」。
     */
    @Test
    fun localUrlIfCachedMissesAfterClear() {
        val key = MediaCacheKey.of("kw", "offline-2", "flac")
        DesktopMediaCache(cacheDir = cacheDir()).use { cache ->
            val url = cache.register(key, upstream.url("g.flac")) ?: error("代理没起来")
            assert(get(url).statusCode() == 200) // 落盘
            assert(cache.localUrlIfCached(key) != null) { "落盘后应命中" }

            cache.clear()
            assert(cache.localUrlIfCached(key) == null) {
                "清空字节后必须回到「未命中」——登记还在，但文件已经没了"
            }
        }
    }

    /** 每个用例一份临时缓存目录；同一用例里多次调用拿到的是同一个（淘汰用例要复查）。 */
    private fun cacheDir(): File =
        temp.root.resolve("media").apply { mkdirs() }

    private fun get(url: String, range: String? = null): HttpResponse<ByteArray> {
        val request = HttpRequest.newBuilder(URI(url))
            .apply { if (range != null) header("Range", range) }
            .GET()
            .build()
        return http.send(request, HttpResponse.BodyHandlers.ofByteArray())
    }

    /**
     * 假 CDN。
     *
     * 故意**支持** `Range`（回 206）：代理的整首模型不依赖上游是否支持 Range，
     * 但真实 CDN 支持，假上游就该跟真的一样，否则测不出「代理先下整首再切片」
     * 这条路径在两种上游下都成立。
     */
    /**
     * @param honourRange 上游是否认 `Range`。设成 `false` 模拟「无视 Range、一律回整首 200」
     *   的 CDN——这时代理仍必须自己切出客户端要的那一段（plan 明确要求的回退路径）。
     */
    private class FakeUpstream(
        private val body: ByteArray,
        private val honourRange: Boolean = true,
    ) {

        val hits = AtomicInteger(0)

        private val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { exchange ->
                hits.incrementAndGet()
                try {
                    val range = exchange.requestHeaders.getFirst("Range")
                        ?.takeIf { honourRange }
                        ?.removePrefix("bytes=")
                    val start: Int
                    val end: Int
                    if (range != null && range.contains('-') && !range.startsWith('-')) {
                        start = range.substringBefore('-').trim().toIntOrNull() ?: 0
                        end = range.substringAfter('-').trim().toIntOrNull()?.coerceAtMost(body.size - 1)
                            ?: (body.size - 1)
                    } else {
                        start = 0
                        end = body.size - 1
                    }
                    val slice = body.copyOfRange(start, end + 1)
                    if (range != null) {
                        exchange.responseHeaders.set("Content-Range", "bytes $start-$end/${body.size}")
                        exchange.sendResponseHeaders(206, slice.size.toLong())
                    } else {
                        exchange.sendResponseHeaders(200, slice.size.toLong())
                    }
                    exchange.responseBody.use { it.write(slice) }
                } finally {
                    exchange.close()
                }
            }
            start()
        }

        fun url(path: String): String = "http://127.0.0.1:${server.address.port}/$path"

        fun close() = server.stop(0)
    }
}
