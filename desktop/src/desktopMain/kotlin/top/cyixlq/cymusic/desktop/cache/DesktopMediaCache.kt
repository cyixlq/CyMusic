package top.cyixlq.cymusic.desktop.cache

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import top.cyixlq.cymusic.download.DownloadCore
import top.cyixlq.cymusic.source.PlayCacheKeys
import top.cyixlq.cymusic.utils.CLog
import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.net.InetSocketAddress
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/**
 * 桌面端媒体缓存（阶段 9 §5.7.1）。
 *
 * **为什么是本地 HTTP 代理**：Android 的缓存是 Media3 的 `SimpleCache` + 自写
 * `SongLruEvictor`，而 VLC 没有可插拔的 `CacheDataSource`。唯一能塞进「VLC 取字节」
 * 这条链路的办法，是在回环地址上起一个只服务本进程的 HTTP 服务，把播放地址改写成
 * `http://127.0.0.1:<port>/media/<hash>`，由这里决定「读盘」还是「回源」。
 *
 * **淘汰策略与 Android 完全一致**（见 `app/.../cache/SongLruEvictor.kt`）：
 * 单位是整首歌（缓存键 `平台:ID:音质`），按 `lastUsed` 从旧到新整首删除，
 * 且**当前播放的键不淘汰**。不做分片淘汰——分片会删掉一首歌的一部分，
 * 播放时又得重新请求，和「整首命中」的收益正好抵消。
 *
 * **端口占用不影响播放**：构造时绑定失败只记日志、把 [baseUrl] 置 null，
 * 其余方法全部退化为空操作并报 0 字节。播放宿主的约定是「[baseUrl] 为 null
 * 就用真实地址」，所以代理挂掉最多是没缓存，绝不会没声音。
 *
 * @param cacheDir 缓存目录，默认 `~/.cymusic/cache/media`；测试注入临时目录。
 * @param bind 服务的创建方式，默认绑定 `127.0.0.1:0`（随机端口）。
 *   做成参数只为让「绑定失败」这条分支可测：测试直接注入一个抛异常的实现，
 *   不必去抢端口（抢端口既慢又不稳）。
 */
class DesktopMediaCache(
    private val cacheDir: File = defaultCacheDir(),
    private val bind: () -> HttpServer = defaultBind(),
    private val http: OkHttpClient = defaultHttpClient(),
    /**
     * 时间源，淘汰排序用。
     *
     * 与 Android 的 `SongLruEvictor` 一样做成可注入：同一毫秒内连下三首时，
     * 真实时钟分不出先后，淘汰顺序就成了哈希迭代顺序——测试会随机红。
     */
    private val now: () -> Long = { System.currentTimeMillis() },
) : Closeable {

    /**
     * 一条缓存记录。
     *
     * [key] 为 null 表示「只在磁盘上见过这个文件」——上次运行留下的。它在被本进程
     * 重新登记（[register]）之前不知道上游地址，但**仍然可以直接读盘命中**：
     * 缓存的意义就是跨进程复用，重启后第一遍就该命中。
     *
     * 字段用 `@Volatile` 而不是把 Entry 做成不可变对象再整体替换：重新登记会换 CDN 地址
     * （签名会过期），而正在读盘的那个请求必须继续持有同一把 [lock]。
     */
    private class Entry(@Volatile var key: String?, @Volatile var cdnUrl: String?, val file: File) {
        /** 上次被读 / 写的时间，淘汰排序依据。 */
        @Volatile
        var lastUsed: Long = 0L

        /** 读盘与淘汰互斥：Windows 上删不掉正被读取的文件（会抛共享冲突）。 */
        val lock = ReentrantReadWriteLock()
    }

    private val entries = ConcurrentHashMap<String, Entry>()

    /** 同键并发请求串行化：两个人同时要一首歌时只回源一次。 */
    private val downloads = ConcurrentHashMap<String, CompletableFuture<File>>()

    /** 当前播放的键的 hash；淘汰时排除它。 */
    @Volatile
    private var protectedHash: String? = null

    /** 生效上限；0 表示不限也不淘汰（与 Android 的 `SongLruEvictor` 一致）。 */
    @Volatile
    private var limitBytes: Long = 0L

    private val closed = AtomicBoolean(false)

    /**
     * 处理 HTTP 请求的作用域。
     *
     * `HttpServer` 只接受 `java.util.concurrent.Executor`，所以不能直接给它协程调度器。
     * 这里包一层：用 `limitedParallelism(N)` 保留「最多 N 个并发请求」的语义，
     * 同时把任务生命周期纳入协程——`close()` 时 `cancel()` 一次即可，
     * 不需要再持有 `ExecutorService` 并 `shutdownNow()`。
     */
    private val httpScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO.limitedParallelism(THREADS) + CoroutineName("media-cache"),
    )

    /** `HttpServer.Executor` 适配器：把每个请求交给 [httpScope]。 */
    private val httpExecutor = java.util.concurrent.Executor { command ->
        httpScope.launch {
            try {
                command.run()
            } catch (error: Throwable) {
                // 单个 HTTP 请求处理失败不能拖垮整个 executor 线程。
                CLog.d(TAG, "http executor command failed: ${error.message}")
            }
        }
    }

    private val server: HttpServer? = runCatching {
        bind().also { created ->
            created.executor = httpExecutor
            created.createContext(PATH_PREFIX, ::handle)
            created.start()
        }
    }.onFailure {
        // 只记日志，不抛：调用方据此退化成直链，播放不受影响。
        CLog.w(TAG, "媒体缓存代理启动失败，本次运行退化为直链播放", it)
    }.getOrNull()

    /** 代理根地址（如 `http://127.0.0.1:51234`）；绑定失败为 null。 */
    val baseUrl: String? = server?.let { "http://127.0.0.1:${it.address.port}" }

    init {
        if (server != null) {
            try {
                cacheDir.mkdirs()
            } catch (_: Throwable) {
                // 建目录失败时后面写入会失败并被记录，这里不打断索引恢复。
            }
            restoreIndex()
        }
    }

    /**
     * 登记「缓存键 → 上游地址」，返回交给 VLC 的代理地址。
     *
     * 返回 null 表示这次不要走代理（代理没起来 / 已关闭 / 键不合法），
     * 调用方应原样使用上游地址。
     */
    fun register(cacheKey: String, cdnUrl: String): String? {
        val server = server ?: return null
        if (closed.get() || cdnUrl.isBlank()) return null
        val hash = MediaCacheKey.fileName(cacheKey)
        val entry = entries.computeIfAbsent(hash) { Entry(null, null, File(cacheDir, hash)) }
        // 不拿 `entry.lock`：那两个字段是 `@Volatile` 的，而这把锁保护的是「删文件 vs
        // 读文件」。在这里等锁会让解析线程被一个正在慢速读盘的 HTTP 连接拖住
        // （最多 30 秒），表现为「重复播同一首时起播变慢」。
        entry.key = cacheKey
        entry.cdnUrl = cdnUrl
        entry.lastUsed = now()
        val base = baseUrl ?: return null
        return "$base$PATH_PREFIX$hash"
    }

    /**
     * 「盘上已经有这一整首」时返回代理地址，否则 null。
     *
     * 与 [register] 的分工：那个是「解析出了上游地址，登记一下顺便走代理」，
     * 这个是「**还没解析**，先看看盘上有没有」。后者是离线播放唯一的入口——
     * 断网时解析必定失败，只有完全不依赖上游地址才能命中缓存。
     *
     * 判据**以磁盘为准**，不看索引：缓存的语义就是「盘上有没有字节」。
     * 索引只是 [restoreIndex] 在启动时的一次快照，之后才落盘的文件（外部拷入、
     * 或者构造之后才写入）索引里没有，但那首照样应该能播。
     *
     * 因此两个条件缺一不可，任一条不成立都返回 null、让调用方回到联网解析：
     * - 代理起来了（[baseUrl] 非 null）；
     * - 文件**存在且非空**（[clear] 只删字节不删登记，所以登记在也不代表有字节）。
     *
     * 有意**不看** `SettingsStore.cacheWritesEnabled()`：那个开关管的是「允许写入」，
     * 读取缓存从来不受它限制（见 AGENTS.md「是否走缓存由 settings 现读」）。
     * 用户关了缓存但盘上还有字节时，断网仍然应该能播出来。
     */
    fun localUrlIfCached(cacheKey: String): String? {
        if (server == null || closed.get()) return null
        val base = baseUrl ?: return null
        val hash = MediaCacheKey.fileName(cacheKey)
        val entry = entries[hash] ?: run {
            val file = File(cacheDir, hash)
            if (!file.isFile || file.length() <= 0L) return null
            entries.computeIfAbsent(hash) { Entry(null, null, file) }
        }
        if (!entry.file.isFile || entry.file.length() <= 0L) return null
        // 补登记：上次运行留下的条目 key 为 null，补上之后 `contentTypeOf` 才能
        // 按真实音质给出 `audio/flac` 之类的类型（不再一律回落到 audio/mpeg）。
        entry.key = cacheKey
        // 命中即算「用过」，参与 LRU 排序；否则反复离线播的这首会被当成最旧的先淘汰。
        touch(entry)
        return "$base$PATH_PREFIX$hash"
    }

    /**
     * 告知「当前正在播放哪首」，淘汰器跳过它。
     *
     * 由播放宿主在切歌观察者里调用（与 Android 的 `MediaCache.protectCurrentSong` 对齐）。
     * 传 null 表示清空保护（没有当前曲目）。
     */
    fun protectCurrent(key: String?) {
        protectedHash = key?.takeIf { it.isNotBlank() }?.let(MediaCacheKey::fileName)
    }

    /**
     * 给测试看当前受保护的键（sha1 文件名）；生产代码不读它。
     *
     * 存在的理由：淘汰测试必须先确认「保护键真的已经写进去」，否则「当前歌没被删」
     * 可能只是因为保护键还没生效、或者那首歌根本不在缓存里——两种假阳性都会让
     * 测试通过但问题依旧。
     */
    internal fun protectedKeyForTest(): String? = protectedHash

    /** 给测试看某个缓存键是否已登记（不论文件是否已落盘）。 */
    internal fun containsKeyForTest(cacheKey: String): Boolean =
        entries.containsKey(MediaCacheKey.fileName(cacheKey))

    /** 给测试看当前登记的全部缓存键。 */
    internal fun registeredKeysForTest(): Set<String> = entries.keys.toSet()

    /** 缓存目录当前占用的字节数。代理没起来时报 0（此时它也不写盘）。 */
    fun sizeBytes(): Long {
        if (server == null) return 0L
        return entries.values.sumOf { it.file.length() }
    }

    /**
     * 清空全部缓存，返回清理掉的字节数。
     *
     * **只删字节、不删登记**：用户可能正在播一首歌，清完之后 VLC 还会继续取这一首的
     * 剩余字节；登记没了就只能回 502，表现为「点了清空缓存，歌停了」。
     * 保留映射后，下一次请求会照常回源重新落盘。
     */
    fun clear(): Long {
        if (server == null) return 0L
        var cleared = 0L
        // 逐条拿写锁再删：与读盘互斥，避免 Windows 上留下删不掉的半截文件。
        entries.values.forEach { entry ->
            entry.lock.write {
                cleared += entry.file.length()
                try {
                    entry.file.delete()
                } catch (_: Throwable) {
                    // 删不掉（例如仍被占用）就保留，下一轮淘汰再试。
                }
            }
        }
        // 再扫一遍目录：上一次运行留下的 `.part`、或者与索引失联的孤儿文件也要清掉，
        // 否则「清空后归 0」在用户换过几次版本之后就不成立了。
        val known = entries.values.map { it.file.name }.toSet()
        runCatching { cacheDir.listFiles() }.getOrNull()?.forEach { file ->
            if (!file.isFile || file.name in known) return@forEach
            val length = file.length()
            try {
                if (file.delete()) cleared += length
            } catch (_: Throwable) {
                // 同上：删不掉就跳过。
            }
        }
        return cleared
    }

    /**
     * 应用新的上限并立即触发一次淘汰。
     *
     * 与 Android 一致：**<= 0 表示关闭自动缓存，此时不淘汰任何已有文件**
     * （关闭只是不再写入；用户想清干净得点「清空缓存」）。
     */
    fun applyLimit(bytes: Long) {
        limitBytes = bytes.coerceAtLeast(0L)
        evictIfNeeded()
    }

    /**
     * 按「整首、最久未用优先、跳过当前播放」淘汰，直到不超上限。
     *
     * 候选里只剩受保护的那一首时**停止**——不然会死循环，或者把正在播的歌删掉。
     */
    fun evictIfNeeded() {
        evictIfNeeded(keep = null)
    }

    /**
     * @param keep 本次调用**额外**保护的键（刚写完盘的那一首）。只为一件事：
     *   用户把上限调得比单首歌还小时，不能「下完立刻把自己删掉」——那会让这一遍
     *   播放失败。多占的这一首会在下一次淘汰时按最久未用正常出局，不会永久超限。
     */
    private fun evictIfNeeded(keep: String?) {
        if (server == null) return
        val limit = limitBytes
        if (limit <= 0L) return
        val protected = protectedHash
        // 本轮已经试过的条目。删不掉的时候不把它从候选里摘掉，`sizeBytes()` 不会变，
        // 循环就会一直挑中同一首空转——所以必须自己记账。
        val attempted = mutableSetOf<String>()
        while (true) {
            val total = sizeBytes()
            if (total <= limit) return
            val victim = entries.entries
                .filter { (hash, _) -> hash != protected && hash != keep && hash !in attempted }
                .minByOrNull { it.value.lastUsed }
                ?: return
            attempted += victim.key
            // 用 `tryLock` 而不是 `lock`：文件正在被 HTTP 线程读（VLC 拿整首歌的那几秒）
            // 时，阻塞等待会把调用方挂住——`applyLimit` 是从设置页的 UI 线程调过来的。
            // 拿不到就跳过，下一轮淘汰自然会再看到它。
            val lock = victim.value.lock.writeLock()
            if (!lock.tryLock()) continue
            try {
                if (victim.value.file.delete()) entries.remove(victim.key, victim.value)
                CLog.d(TAG, "evict ${victim.key}，当前 $total > 上限 $limit")
            } finally {
                lock.unlock()
            }
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { server?.stop(0) }
            .onFailure { CLog.w(TAG, "媒体缓存代理停止失败", it) }
        // 取消整个请求作用域：在途请求被中断，排队中的直接丢弃。
        httpScope.cancel()
        downloads.values.forEach { it.completeExceptionally(IllegalStateException("cache closed")) }
        downloads.clear()
    }

    // ---- HTTP ----

    /**
     * `/media/<hash>` 的处理。
     *
     * 三条路径都归到「先确保整首在盘上，再从盘上取请求的那一段」：
     * - 命中 → 读盘；
     * - 未命中 → 回源把**整首**拉到临时文件，改名落盘，再读盘。
     *
     * 也就是说，即使客户端要的是 `Range: bytes=1000-`，我们也会先取整首。
     * 这是有意的：缓存的单位是整首歌，边下边发的「部分缓存」在 VLC 反复拖动时
     * 会留下一堆互不相连的片段，第二次播放还是得重拉。整首落盘的代价是第一遍稍慢，
     * 换来「第二遍完全不出网」——这正是这个代理存在的理由。
     */
    private fun handle(exchange: HttpExchange) {
        try {
            val hash = exchange.requestURI.path
                .removePrefix(PATH_PREFIX)
                .trim('/')
            if (hash.length != HASH_LENGTH || hash.any { it !in HEX_CHARS }) {
                exchange.sendResponseHeaders(404, -1)
                return
            }
            val entry = entries[hash]
            val file = entry?.let { ensureFile(it) }
            if (entry == null || file == null) {
                // 没有登记过、或者回源失败：VLC 会当作网络错误停下当前这首。
                exchange.sendResponseHeaders(502, -1)
                return
            }
            entry.lock.read { serve(exchange, entry, file) }
        } catch (error: Throwable) {
            // 客户端主动断开（用户拖进度条时很常见）也会走到这里，不值得刷错误日志。
            CLog.d(TAG, "媒体请求处理失败：${error.message}")
        } finally {
            try {
                exchange.close()
            } catch (_: Throwable) {
                // 连接已断时 close 也会抛，无需处理。
            }
        }
    }

    /** 确保整首在盘上；缓存命中直接返回文件，否则回源下载。 */
    private fun ensureFile(entry: Entry): File? {
        if (entry.file.isFile && entry.file.length() > 0L) {
            touch(entry)
            return entry.file
        }
        val url = entry.cdnUrl ?: return null

        // 同键并发：第一个请求负责下载，其余等同一个人完成。用 CompletableFuture 而不是
        // synchronized，是因为后来者必须能「等」，而不是各自串行地把整首歌重下一遍。
        val mine = CompletableFuture<File>()
        val existing = downloads.putIfAbsent(entry.file.name, mine)
        if (existing != null) {
            return runCatching { existing.get(DOWNLOAD_WAIT_SECONDS, TimeUnit.SECONDS) }.getOrNull()
        }
        try {
            val downloaded = download(entry, url) ?: run {
                mine.completeExceptionally(IllegalStateException("download failed"))
                return null
            }
            mine.complete(downloaded)
            return downloaded
        } finally {
            // 无论成败都摘掉：失败后下一次请求应该能重试，而不是永远等一个已失败的 future。
            downloads.remove(entry.file.name, mine)
        }
    }

    /** 回源下载整首到临时文件，成功后原子改名落盘。 */
    private fun download(entry: Entry, url: String): File? {
        val target = entry.file
        val temp = File(cacheDir, "${target.name}$TEMP_SUFFIX")
        val failure = runCatching {
            cacheDir.mkdirs()
            val request = Request.Builder()
                .url(url)
                // 与下载链路同一套头：多数 CDN 会校验 UA 与来源页，缺了直接 reset。
                .apply { DownloadCore.requestHeaders().forEach { (k, v) -> header(k, v) } }
                .get()
                .build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) error("HTTP ${response.code}")
                // OkHttp 5 的 `body` 非空；空响应体会在 `byteStream` 处自然读到 0 字节，
                // 由下面的「下载内容为空」兜住。
                response.body.byteStream().use { input ->
                    temp.outputStream().use { output -> input.copyTo(output) }
                }
            }
            if (!temp.isFile || temp.length() <= 0L) error("下载内容为空")
            if (target.exists() && !target.delete()) error("无法覆盖旧缓存文件")
            if (!temp.renameTo(target)) error("写入缓存文件失败")
            null
        }.getOrElse { it.message ?: it::class.java.simpleName }

        if (failure != null) {
            temp.delete()
            CLog.w(TAG, "缓存回源失败：$failure")
            return null
        }
        touch(entry)
        // 新落盘一首，可能已经超上限（上限设得很小、或单曲比上限还大）。
        // 淘汰从最旧的开始删；刚下完的这首这一次不删（见 [evictIfNeeded] 的 `keep`）。
        evictIfNeeded(keep = entry.file.name)
        return if (target.isFile && target.length() > 0L) target else null
    }

    /** 返回请求的那一段；`Range` 合法则 206，不带 Range 则 200。 */
    private fun serve(exchange: HttpExchange, entry: Entry, file: File) {
        val size = file.length()
        if (size <= 0L) {
            exchange.sendResponseHeaders(404, -1)
            return
        }
        val rangeHeader = exchange.requestHeaders.getFirst("Range")
        val range = parseRange(rangeHeader, size)
        exchange.responseHeaders.apply {
            set("Accept-Ranges", "bytes")
            set("Content-Type", contentTypeOf(entry))
            // 本地代理，关掉缓存避免浏览器 / VLC 之间的中间层再存一份。
            set("Cache-Control", "no-store")
        }
        if (range is RangeSpec.Unsatisfiable) {
            exchange.responseHeaders.set("Content-Range", "bytes */$size")
            exchange.sendResponseHeaders(416, -1)
            return
        }
        val start: Long
        val length: Long
        if (range is RangeSpec.Satisfiable) {
            start = range.start
            length = range.endInclusive - range.start + 1
            exchange.responseHeaders.set(
                "Content-Range",
                "bytes ${range.start}-${range.endInclusive}/$size",
            )
        } else {
            start = 0L
            length = size
        }
        touch(entry)
        val status = if (range is RangeSpec.Satisfiable) 206 else 200
        // HEAD 只要头：JDK 的 `sendResponseHeaders` 对 HEAD 只接受 -1（无 body），
        // 所以长度得自己写进头里。VLC 不会对音频地址发 HEAD，这条分支只为
        // 「拿它当普通文件服务用」的客户端不出错。
        if (exchange.requestMethod.equals("HEAD", ignoreCase = true)) {
            exchange.responseHeaders.set("Content-Length", length.toString())
            exchange.sendResponseHeaders(status, -1)
            return
        }
        exchange.sendResponseHeaders(status, length)
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(start)
            val out = exchange.responseBody
            val buffer = ByteArray(COPY_BUFFER)
            var remaining = length
            while (remaining > 0) {
                val read = raf.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                if (read < 0) break
                out.write(buffer, 0, read)
                remaining -= read
            }
            out.flush()
        }
    }

    // ---- 内部 ----

    /**
     * 刷新使用时间。
     *
     * 同时把时间写回文件 mtime：重启后 [restoreIndex] 只能从文件系统读时间，
     * 不写回去的话前一次运行的所有缓存都会带着同一个「上次启动时间」参与排序。
     *
     * 测试注入的假时钟（单调计数）不是合法的时间戳，`setLastModified` 会拒绝；
     * 失败无所谓——那次运行不跨进程，内存里的 [Entry.lastUsed] 才是判据。
     */
    private fun touch(entry: Entry) {
        val stamp = now()
        entry.lastUsed = stamp
        try {
            entry.file.setLastModified(stamp)
        } catch (_: Throwable) {
            // 时间戳只是淘汰用的提示，写不进去不影响这次播放。
        }
    }

    /** 启动时把上次运行留下的缓存文件并入索引，让重启后第一遍就能命中。 */
    private fun restoreIndex() {
        val files = runCatching { cacheDir.listFiles() }.getOrNull() ?: return
        files.forEach { file ->
            val name = file.name
            if (!file.isFile || name.length != HASH_LENGTH) return@forEach
            if (name.any { it !in HEX_CHARS }) return@forEach
            // `key` / `cdnUrl` 留空：上次运行的映射已经不可信（地址带签名会过期），
            // 但盘上的字节仍然有效，`register` 会在这一轮播放时把它们补回来。
            entries[name] = Entry(key = null, cdnUrl = null, file = file).apply {
                lastUsed = file.lastModified()
            }
        }
        if (entries.isNotEmpty()) CLog.i(TAG, "复用上次留下的 ${entries.size} 首缓存")
    }

    private fun contentTypeOf(entry: Entry): String =
        entry.key?.let(PlayCacheKeys::parse)?.third?.let(DownloadCore::mimeTypeOf)
            ?: DEFAULT_CONTENT_TYPE

    /**
     * 解析 `Range` 头。
     *
     * 只支持单区间：多区间（`bytes=0-1,5-6`）要求 `multipart/byteranges` 响应体，
     * 播放器不会这么问，遇到就退回整首 200。`bytes=a-b` / `bytes=a-` / `bytes=-N` 都认。
     */
    private fun parseRange(header: String?, size: Long): RangeSpec {
        if (header.isNullOrBlank()) return RangeSpec.None
        if (!header.startsWith("bytes=", ignoreCase = true)) return RangeSpec.None
        val spec = header.substring("bytes=".length).trim()
        if (spec.contains(',')) return RangeSpec.None
        val dash = spec.indexOf('-')
        if (dash < 0) return RangeSpec.Unsatisfiable
        val startText = spec.substring(0, dash).trim()
        val endText = spec.substring(dash + 1).trim()
        if (size <= 0L) return RangeSpec.Unsatisfiable
        return runCatching {
            if (startText.isEmpty()) {
                // 后缀区间：最后 N 字节。
                val suffix = endText.toLong()
                if (suffix <= 0L) return RangeSpec.Unsatisfiable
                RangeSpec.Satisfiable(maxOf(0L, size - suffix), size - 1)
            } else {
                val start = startText.toLong()
                if (start < 0L || start >= size) return RangeSpec.Unsatisfiable
                val end = if (endText.isEmpty()) size - 1 else endText.toLong().coerceAtMost(size - 1)
                if (end < start) return RangeSpec.Unsatisfiable
                RangeSpec.Satisfiable(start, end)
            }
        }.getOrDefault(RangeSpec.Unsatisfiable)
    }

    private sealed interface RangeSpec {
        /** 没有 `Range` 头（或无法识别），返回整首。 */
        data object None : RangeSpec

        /** 可满足，闭区间。 */
        data class Satisfiable(val start: Long, val endInclusive: Long) : RangeSpec

        /** 越界：回 416。 */
        data object Unsatisfiable : RangeSpec
    }

    companion object {
        private const val TAG = "DesktopMediaCache"

        /** 路由前缀，与 [register] 拼出来的地址必须一致。 */
        private const val PATH_PREFIX = "/media/"

        private const val HASH_LENGTH = 40
        private const val HEX_CHARS = "0123456789abcdef"
        private const val THREADS = 4
        private const val COPY_BUFFER = 64 * 1024
        private const val TEMP_SUFFIX = ".part"
        private const val DEFAULT_CONTENT_TYPE = "audio/mpeg"

        /** 回源最长等多久：与 `DesktopPlaybackHost` 的解析超时同量级。 */
        private const val DOWNLOAD_WAIT_SECONDS = 60L

        /** 默认缓存目录：与数据库、偏好同根，用户拷走 `~/.cymusic` 就备份完了。 */
        fun defaultCacheDir(): File =
            File(System.getProperty("user.home"), ".cymusic/cache/${MediaCacheKey.ROOT_DIR}")

        private fun defaultBind(): () -> HttpServer =
            { HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0) }

        private fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }
}
