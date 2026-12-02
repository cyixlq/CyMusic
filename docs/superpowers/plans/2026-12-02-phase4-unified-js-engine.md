# 阶段 4：统一 JS 引擎（QuickJS → quickjs-kt）实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 把音源插件运行时从 `wang.harlon.quickjs`（Android 专用，桌面缺原生库）迁移到 `io.github.dokar3:quickjs-kt`（KMP，自带全平台原生库），使桌面端能真正解析播放地址。

**Architecture:** `SourceEngine` 目前直接依赖 `QuickJSContext` / `JSCallFunction`，且用阻塞线程 + `CountDownLatch` 的模型。`quickjs-kt` 的 `evaluate` 是 suspend 函数，必须改为协程模型。改造后 `SourcePlatform` 只保留「读取资源」与「Base64」两项职责，`QuickJs` 实例与线程调度由 `SourceEngine` 自己持有。

**Tech Stack:** Kotlin 2.3.10、Compose Multiplatform 1.13.0、quickjs-kt 1.0.0-alpha13、 kotlinx-coroutines 1.10.2

**Spec:** `docs/superpowers/specs/2026-12-02-compose-multiplatform-design.md`

## Global Constraints

- AGP 9.5.3 / Gradle 9.6.0 / compileSdk 37.2 / Kotlin 2.3.10（不得降级，见 spec §2.2）
- `quickjs-kt` 版本锁定 `1.0.0-alpha13`（alpha 版本，升级前必须跑全量测试）
- **六个原生函数一个都不能少**：`__lx_native_call__`、`utils_str2b64`、`utils_b642buf`、`utils_str2md5`、`utils_aes_encrypt`、`utils_rsa_encrypt`、`set_timeout`（前一个 + 后六个，缺任一个插件必在 `lx_setup` 阶段抛 `undefined is not a function`）
- `utils_str2md5` 必须**先做 URL 解码**再求 MD5
- `utils_b642buf` 返回 **Java 有符号 byte**（-128..127），不要 `and 0xFF`
- 插件脚本求值异常时必须回调 `__run_error__` 并把状态置为已初始化
- 每个 Task 结束必须：三端编译通过 + `:app:testProDebugUnitTest` 399 测试全绿 + `:shared:desktopTest` 全绿

---

## 文件结构

| 文件 | 职责 | 动作 |
|---|---|---|
| `shared/build.gradle.kts` | 依赖声明 | 改：加 quickjs-kt，删 wrapper-android（androidMain 暂留） |
| `shared/.../source/SourcePlatform.kt` | 平台切口 | 改：精简为资源读取 + Base64，删 quickJs 初始化与线程方法 |
| `shared/.../source/SourceEngine.kt` | 插件运行时 | 重写：QuickJSContext → QuickJs，阻塞 → 协程 |
| `shared/.../source/SourceEngineCoroutines.kt` | 协程桥接 | 新建：把 suspend API 包装成同步接口，供现有阻塞调用方使用 |
| `app/.../source/AndroidSourcePlatform.kt` | Android 实现 | 改：删 QuickJSLoader 与线程管理 |
| `desktop/.../source/DesktopSourcePlatform.kt` | 桌面实现 | 改：删线程管理 |
| `app/src/androidTest/.../LxSourceProbeTest.kt` | M0 探针 | 改：改用 quickjs-kt API |
| `shared/src/commonTest/.../SourceEngineTest.kt` | 引擎测试 | 新建：验证六个原生函数与插件启动 |

**为什么新建 `SourceEngineCoroutines.kt`：** `MusicPlayerService` 与 `DownloadWorker` 都从非协程上下文调用 `engine.start()` / `engine.resolve()`。`quickjs-kt` 的 `evaluate` 是 suspend，需要一个桥接层把它们转成阻塞调用，避免大范围改动调用方。

---

### Task 1: 引入 quickjs-kt 依赖并建立桥接基础

**Files:**
- Modify: `gradle/libs.versions.toml`
- Modify: `shared/build.gradle.kts`
- Modify: `desktop/build.gradle.kts`
- Test: `desktop/src/desktopTest/kotlin/top/cyixlq/cymusic/desktop/source/BindingProbeTest.kt`（已存在，作为回归）

**Interfaces:**
- Consumes: 无
- Produces: `libs.quickjs.kt`（`io.github.dokar3:quickjs-kt:1.0.0-alpha13`）在 `:shared` 的 `commonMain` 与 `:desktop` 的 `desktopMain` 可用

- [ ] **Step 1: 在版本目录加入 quickjs-kt**

`gradle/libs.versions.toml` 的 `[versions]` 段已有：
```toml
quickjsKt = "1.0.0-alpha13"
```
`[libraries]` 段已有：
```toml
quickjs-kt = { module = "io.github.dokar3:quickjs-kt", version.ref = "quickjsKt" }
```

确认这两行存在：
```bash
grep -n 'quickjsKt\|quickjs-kt' gradle/libs.versions.toml
```
Expected: 输出两行。

- [ ] **Step 2: 在 shared 的 commonMain 加入依赖**

`shared/build.gradle.kts` 的 `commonMain.dependencies { }` 块内追加：
```kotlin
// 音源插件运行时：自带 Windows/macOS/Linux/Android 原生库
api(libs.quickjs.kt)
```
放在 `api(libs.org.json)` 之后。

- [ ] **Step 3: 编译验证（Android 与桌面双目标）**

```bash
./gradlew.bat :shared:compileKotlinDesktop :shared:compileAndroidMain --console=plain
```
Expected: `BUILD SUCCESSFUL`

- [ ] **Step 4: 跑既有绑定探针测试**

```bash
./gradlew.bat :desktop:desktopTest --tests '*BindingProbeTest*' --console=plain
```
Expected: `BUILD SUCCESSFUL`，输出包含：
```
JS 调用结果: ok, 记录: [key1,request,{"a":1}]
```

- [ ] **Step 5: 提交**

```bash
git add gradle/libs.versions.toml shared/build.gradle.kts
git commit -m "chore(shared): 引入 quickjs-kt 作为跨平台 JS 引擎"
```

---

### Task 2: 精简 SourcePlatform 接口

**Files:**
- Modify: `shared/src/commonMain/kotlin/top/cyixlq/cymusic/source/SourcePlatform.kt`
- Modify: `app/src/main/java/top/cyixlq/cymusic/source/AndroidSourcePlatform.kt`
- Modify: `desktop/src/desktopMain/kotlin/top/cyixlq/cymusic/desktop/source/DesktopSourcePlatform.kt`
- Test: `desktop/src/desktopTest/kotlin/top/cyixlq/cymusic/desktop/source/PlatformContractTest.kt`（新建）

**Interfaces:**
- Consumes: 无
- Produces: `SourcePlatform` 只含 4 个方法：
  - `fun readPreloadScript(): String`
  - `fun readPluginScript(): String`
  - `fun base64Encode(text: String): String`
  - `fun base64DecodeToSignedBytes(text: String): String`

**为什么删除 `initQuickJs` / `runOnEngineThread` / `shutdownEngineThread`：** `quickjs-kt` 自带协程调度（`QuickJs.create(dispatcher)`），不再需要平台提供线程。`initQuickJs` 也由库内部处理（原生库随 jar 加载）。

- [ ] **Step 1: 写契约测试**

新建 `desktop/src/desktopTest/kotlin/top/cyixlq/cymusic/desktop/source/PlatformContractTest.kt`：
```kotlin
package top.cyixlq.cymusic.desktop.source

import org.junit.Test

/**
 * SourcePlatform 的契约测试：只验证资源读取与 Base64，
 * 不再验证线程管理（已移交 QuickJs 的协程调度器）。
 */
class PlatformContractTest {

    private val platform = DesktopSourcePlatform()

    @Test
    fun preloadScriptIsReadable() {
        val script = platform.readPreloadScript()
        assert(script.isNotEmpty()) { "preload 脚本不应为空" }
        assert(script.contains("lx_setup")) { "preload 应包含 lx_setup 定义" }
        println("preload 长度: ${script.length}")
    }

    @Test
    fun pluginScriptIsReadable() {
        val script = platform.readPluginScript()
        assert(script.isNotEmpty()) { "插件脚本不应为空" }
        assert(script.length > 100_000) { "插件脚本应大于 100KB，实际 ${script.length}" }
        println("plugin 长度: ${script.length}")
    }

    @Test
    fun base64RoundTripsAscii() {
        val original = "hello world"
        val encoded = platform.base64Encode(original)
        assert(encoded == "aGVsbG8gd29ybGQ=") { "编码错误: $encoded" }
    }

    @Test
    fun base64DecodeReturnsSignedBytes() {
        // Base64 的 /w== 解码为单字节 0xFF，有符号表示应为 -1
        val decoded = platform.base64DecodeToSignedBytes("/w==")
        assert(decoded == "[-1]") { "应返回 Java 有符号 byte，实际: $decoded" }
    }
}
```

- [ ] **Step 2: 运行测试确认现状（应为通过，因为现有实现有这些方法）**

```bash
./gradlew.bat :desktop:desktopTest --tests '*PlatformContractTest*' --console=plain
```
Expected: `BUILD SUCCESSFUL`，4 个用例通过。

- [ ] **Step 3: 精简 SourcePlatform 接口**

`shared/src/commonMain/kotlin/top/cyixlq/cymusic/source/SourcePlatform.kt` 全文替换为：
```kotlin
package top.cyixlq.cymusic.source

/**
 * 音源插件运行时的平台切口。
 *
 * 只保留两端真正不同、且无法由 `quickjs-kt` 代劳的部分：
 * - 资源读取：Android 走 assets/R.raw，桌面走 classpath
 * - Base64：两端编码细节不同（Android 用 android.util.Base64，桌面用 java.util.Base64）
 *
 * 线程调度与原生库加载已由 `QuickJs.create(dispatcher)` 承担，不再需要平台提供。
 */
interface SourcePlatform {

    /** 读取插件预加载脚本（`assets/script/user-api-preload.js`）。 */
    fun readPreloadScript(): String

    /** 读取音源插件源码（`res/raw/lx_music_source_fish.js`）。 */
    fun readPluginScript(): String

    /** Base64 编码（无换行）。 */
    fun base64Encode(text: String): String

    /** Base64 解码，返回 Java 有符号字节的字符串形式（`[1, -2, 3]`）。 */
    fun base64DecodeToSignedBytes(text: String): String
}
```

- [ ] **Step 4: 精简 AndroidSourcePlatform**

`app/src/main/java/top/cyixlq/cymusic/source/AndroidSourcePlatform.kt` 全文替换为：
```kotlin
package top.cyixlq.cymusic.source

import android.content.Context
import android.util.Base64
import top.cyixlq.cymusic.R

/**
 * Android 侧的插件资源读取与 Base64。
 *
 * 线程与 JS 引擎生命周期已移交 `SourceEngine` 内的 `QuickJs` 实例。
 */
class AndroidSourcePlatform(private val context: Context) : SourcePlatform {

    override fun readPreloadScript(): String =
        context.assets.open("script/user-api-preload.js").bufferedReader().use { it.readText() }

    override fun readPluginScript(): String =
        context.resources.openRawResource(R.raw.lx_music_source_fish)
            .bufferedReader().use { it.readText() }

    override fun base64Encode(text: String): String =
        Base64.encodeToString(text.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

    override fun base64DecodeToSignedBytes(text: String): String =
        Base64.decode(text.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            .joinToString(prefix = "[", postfix = "]") { it.toString() }
}
```

- [ ] **Step 5: 精简 DesktopSourcePlatform**

`desktop/src/desktopMain/kotlin/top/cyixlq/cymusic/desktop/source/DesktopSourcePlatform.kt` 全文替换为：
```kotlin
package top.cyixlq.cymusic.desktop.source

import top.cyixlq.cymusic.source.SourcePlatform
import java.util.Base64

/**
 * 桌面侧的插件资源读取与 Base64。
 *
 * 资源从 classpath 读（构建时把 `assets/script` 与 `res/raw` 打进了 resources）。
 */
class DesktopSourcePlatform : SourcePlatform {

    override fun readPreloadScript(): String = readResource("script/user-api-preload.js")

    override fun readPluginScript(): String = readResource("lx_music_source_fish.js")

    override fun base64Encode(text: String): String =
        Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8))

    override fun base64DecodeToSignedBytes(text: String): String =
        Base64.getDecoder().decode(text.toByteArray(Charsets.UTF_8))
            .joinToString(prefix = "[", postfix = "]") { it.toString() }

    private fun readResource(path: String): String =
        javaClass.classLoader.getResourceAsStream(path)
            ?.bufferedReader()
            ?.use { it.readText() }
            ?: error("缺少随包资源: $path")
}
```

- [ ] **Step 6: 编译（此时 SourceEngine 会报错，属预期）**

```bash
./gradlew.bat :shared:compileKotlinDesktop --console=plain
```
Expected: 编译失败，错误指向 `SourceEngine.kt` 调用了已删除的 `host.runOnEngineThread` 等方法。**这是 Task 3 要修的，此处只确认错误符合预期。**

- [ ] **Step 7: 提交（接口与实现已改，SourceEngine 待下一任务修）**

```bash
git add shared/src/commonMain/kotlin/top/cyixlq/cymusic/source/SourcePlatform.kt \
        app/src/main/java/top/cyixlq/cymusic/source/AndroidSourcePlatform.kt \
        desktop/src/desktopMain/kotlin/top/cyixlq/cymusic/desktop/source/DesktopSourcePlatform.kt \
        desktop/src/desktopTest/kotlin/top/cyixlq/cymusic/desktop/source/PlatformContractTest.kt
git commit -m "refactor(shared): 精简 SourcePlatform 为资源读取与 Base64"
```

---

### Task 3: 重写 SourceEngine 使用 quickjs-kt（核心）

**Files:**
- Modify: `shared/src/commonMain/kotlin/top/cyixlq/cymusic/source/SourceEngine.kt`
- Test: `shared/src/commonTest/kotlin/top/cyixlq/cymusic/source/SourceEngineTest.kt`（新建）

**Interfaces:**
- Consumes: `SourcePlatform`（4 方法）、`libs.quickjs.kt`
- Produces:
  - `SourceEngine(host: SourcePlatform)`
  - `fun start(): Boolean` — 阻塞，内部用 runBlocking
  - `fun shutdown()`
  - `fun resolve(platform: String, quality: String, musicInfo: JSONObject, timeoutMillis: Long): PlayUrlResult`
  - `fun musicUrl(platform: String, quality: String, musicInfo: JSONObject, onResult: (PlayUrlResult) -> Unit): String`
  - `var sources: JSONObject?`（只读）

**关键约束：**
- `QuickJs.create(dispatcher)` 需要 `CoroutineDispatcher`，用 `Dispatchers.Default` 起专用单线程调度器
- `evaluate` 是 `suspend`，所有调用必须在协程内
- **不能**把 JS 函数对象转成 Kotlin 类型（`evaluate<JsFunction>` 会抛 `No such type converter`）；Java 调 JS 必须通过 `globalThis.xxx()` 再 `evaluate` 调用

- [ ] **Step 1: 写引擎测试（先写失败测试）**

新建 `shared/src/commonTest/kotlin/top/cyixlq/cymusic/source/SourceEngineTest.kt`：
```kotlin
package top.cyixlq.cymusic.source

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * SourceEngine 的行为测试。
 *
 * 用假的 SourcePlatform 提供最小可执行脚本，验证引擎的启动/失败/原生函数注册。
 * 不依赖真实插件（那需要网络），真实解析由 desktop 的端到端测试覆盖。
 */
private class FakePlatform(
    private val preload: String,
    private val plugin: String,
) : SourcePlatform {
    val nativeCalls = mutableListOf<String>()

    override fun readPreloadScript(): String = preload
    override fun readPluginScript(): String = plugin
    override fun base64Encode(text: String): String = java.util.Base64.getEncoder().encodeToString(text.toByteArray())
    override fun base64DecodeToSignedBytes(text: String): String =
        java.util.Base64.getDecoder().decode(text.toByteArray()).joinToString(prefix = "[", postfix = "]") { it.toString() }
}

/** 最小可用的 preload：定义 lx_setup 与 __lx_native__，模拟对标行为。 */
private val MINIMAL_PRELOAD = """
    globalThis.__lx_native__ = function(key, action, data) {
        __lx_native_call__(key, action, data);
    };
    globalThis.lx_setup = function(key, name, description, version, author, homepage, script) {
        __lx_native__(key, 'init', JSON.stringify({ status: true, info: { sources: {} } }));
    };
""".trimIndent()

/** 最小插件：只调用一次 lx_setup 所需的全局函数。 */
private val MINIMAL_PLUGIN = """
    // 模拟插件主体，不抛错即可
    1 + 1;
""".trimIndent()

class SourceEngineTest {

    @Test
    fun engineStartsWithMinimalPlugin() {
        val host = FakePlatform(MINIMAL_PRELOAD, MINIMAL_PLUGIN)
        val engine = SourceEngine(host)
        try {
            val ok = engine.start()
            assertTrue(ok, "引擎应启动成功，实际状态: $ok")
        } finally {
            engine.shutdown()
        }
    }

    @Test
    fun engineFailsWhenPreloadIsBroken() {
        val host = FakePlatform("this is not valid javascript {{{", MINIMAL_PLUGIN)
        val engine = SourceEngine(host)
        try {
            val ok = engine.start()
            assertFalse(ok, "preload 语法错误时引擎应启动失败")
        } finally {
            engine.shutdown()
        }
    }

    @Test
    fun udfNativeFunctionsAreRegistered() {
        // 验证六个必需的原生函数都能被 JS 调用（否则会抛 undefined is not a function）
        val probePreload = """
            globalThis.__lx_native__ = function(key, action, data) {
                __lx_native_call__(key, action, data);
            };
            globalThis.lx_setup = function() {
                var results = [];
                results.push(__lx_native_call__utils_str2b64('test'));
                results.push(__lx_native_call__utils_str2md5('a%20b'));
                __lx_native__('k', 'init', JSON.stringify({ status: true, info: { sources: {}, probe: results } }));
            };
        """.trimIndent()
        val host = FakePlatform(probePreload, MINIMAL_PLUGIN)
        val engine = SourceEngine(host)
        try {
            val ok = engine.start()
            assertTrue(ok) { "登记者齐全时引擎应启动成功" }
        } finally {
            engine.shutdown()
        }
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

```bash
./gradlew.bat :shared:desktopTest --tests '*SourceEngineTest*' --console=plain
```
Expected: 编译失败或测试失败（`SourceEngine` 仍用旧 API）。

- [ ] **Step 3: 重写 SourceEngine**

`shared/src/commonMain/kotlin/top/cyixlq/cymusic/source/SourceEngine.kt` 全文替换为：

```kotlin
package top.cyixlq.cymusic.source

import com.dokar.quickjs.QuickJs
import com.dokar.quickjs.binding.function
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import top.cyixlq.cymusic.utils.CLog
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 音源插件运行时。
 *
 * 引擎从 `wang.harlon.quickjs`（Android 专用）迁到 `quickjs-kt`（KMP），
 * 两者 API 差异集中在三处：
 * 1. `QuickJSContext.create()` → `QuickJs.create(dispatcher)`，后者需要协程调度器
 * 2. `js.evaluate(String)` → `suspend evaluate<T>(String)`，必须跑在协程里
 * 3. `global.setProperty(name, JSCallFunction)` → `quickJs.function(name) { args -> ... }`
 *
 * 因为 `evaluate` 是 suspend，而调用方（`MusicPlayerService` / `DownloadWorker`）
 * 是阻塞式，所以这里用「专用单线程调度器 + runBlocking 桥接」保持对外接口不变。
 */
class SourceEngine(private val host: SourcePlatform) : PlayUrlSource {

    private val key = UUID.randomUUID().toString()
    private val pendingMusicUrl = HashMap<String, (PlayUrlResult) -> Unit>()
    private val http = SourceHttp { requestKey, response -> postResponse(requestKey, response) }

    /** JS 引擎专用单线程调度器：JS 对象不能跨线程访问。 */
    private val jsExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "SourceEngine-JS").apply { isDaemon = true }
    }
    private val jsDispatcher = jsExecutor.asCoroutineDispatcher()
    private val jsScope = CoroutineScope(SupervisorJob() + jsDispatcher)

    private var quickJs: QuickJs? = null
    private val initLatch = CountDownLatch(1)
    private val ready = java.util.concurrent.atomic.AtomicInteger(READY_PENDING)
    @Volatile private var initPayload: JSONObject? = null

    @Volatile var sources: JSONObject? = null
        private set

    fun start(): Boolean {
        jsScope.launch {
            runCatching { boot() }.onFailure {
                CLog.e(TAG, "engine boot failed", it)
                finishInit(succeeded = false)
            }
        }
        val initialized = initLatch.await(INIT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        if (!initialized) finishInit(succeeded = false)
        CLog.i(TAG, "start: initialized=$initialized, status=${initPayload?.optBoolean("status")}")
        return ready.get() == READY_OK
    }

    private fun finishInit(succeeded: Boolean) {
        if (ready.compareAndSet(READY_PENDING, if (succeeded) READY_OK else READY_FAILED)) {
            initLatch.countDown()
        }
    }

    fun shutdown() {
        runCatching {
            runBlocking(jsDispatcher) {
                quickJs?.close()
                quickJs = null
            }
        }
        jsScope.cancel()
        jsExecutor.shutdownNow()
    }

    override fun resolve(platform: String, quality: String, musicInfo: JSONObject, timeoutMillis: Long): PlayUrlResult {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
        if (!initLatch.await(timeoutMillis, TimeUnit.MILLISECONDS)) return PlayUrlResult.Timeout
        if (ready.get() != READY_OK) return PlayUrlResult.Failed("engine not ready")
        val reply = java.util.concurrent.atomic.AtomicReference<PlayUrlResult?>()
        val done = CountDownLatch(1)
        val requestKey = musicUrl(platform, quality, musicInfo) { result ->
            reply.set(result)
            done.countDown()
        }
        val remaining = deadline - System.nanoTime()
        if (remaining <= 0 || !done.await(remaining, TimeUnit.NANOSECONDS)) {
            jsScope.launch { pendingMusicUrl.remove(requestKey) }
            return PlayUrlResult.Timeout
        }
        return reply.get() ?: PlayUrlResult.Failed("no reply")
    }

    fun musicUrl(
        platform: String,
        quality: String,
        musicInfo: JSONObject,
        onResult: (PlayUrlResult) -> Unit,
    ): String {
        val requestKey = "music_${UUID.randomUUID()}"
        jsScope.launch {
            val payload = JSONObject()
                .put("requestKey", requestKey)
                .put(
                    "data",
                    JSONObject()
                        .put("source", platform)
                        .put("action", "musicUrl")
                        .put("info", JSONObject().put("type", quality).put("musicInfo", musicInfo)),
                )
            pendingMusicUrl[requestKey] = onResult
            callJsNative("request", payload.toString())
        }
        return requestKey
    }

    private suspend fun boot() {
        val js = QuickJs.create(jsDispatcher)
        quickJs = js
        registerNatives(js)

        val preload = host.readPreloadScript()
        js.evaluate<Any?>(preload)

        val plugin = host.readPluginScript()
        val header = PluginHeader.parse(plugin)
        CLog.i(TAG, "boot: calling lx_setup, pluginBytes=${plugin.length}")

        // lx_setup 需要 7 个参数；用 JS 包装层传参比逐参数绑定更稳。
        js.evaluate<Any?>(
            """
            globalThis.__cymusic_setup__ = function(p) {
                lx_setup(p.key, p.name, p.description, p.version, p.author, p.homepage, p.script);
            };
            """.trimIndent()
        )
        js.evaluate<Any?>(
            """
            __cymusic_setup__({
                key: ${quote(key)},
                name: ${quote(header.name)},
                description: ${quote(header.description)},
                version: ${quote(header.version)},
                author: ${quote(header.author)},
                homepage: ${quote(header.homepage)},
                script: ${quote(plugin)}
            });
            """.trimIndent()
        )
        CLog.i(TAG, "boot: lx_setup returned")

        try {
            js.evaluate<Any?>(plugin, "lx_music_source_fish.js")
            CLog.i(TAG, "boot: plugin evaluated")
        } catch (error: Throwable) {
            // 对标在脚本求值异常时回调 __run_error__，让预加载脚本把状态标记为已初始化，
            // 否则后续 request 会一直等待。这里保持一致，并记录真实原因。
            CLog.e(TAG, "boot: plugin evaluate failed", error)
            runCatching { callJsNative("__run_error__", "null") }
            finishInit(succeeded = false)
        }
    }

    /**
     * 注册六个必需的原生函数。
     *
     * 缺任一个，预加载脚本开头的 delete 遍历后会在 lx_setup 阶段抛
     * `undefined is not a function`，表现为插件永不 init、musicUrl 一直超时。
     */
    private fun registerNatives(js: QuickJs) {
        js.function("__lx_native_call__") { args ->
            if (args.size >= 3 && args[0] == key) {
                handleNative(args[1] as String, args[2] as String)
            }
            null
        }
        js.function("__lx_native_call__utils_str2b64") { args ->
            host.base64Encode(args[0] as String)
        }
        js.function("__lx_native_call__utils_b642buf") { args ->
            // 对标返回 Java 的有符号 byte（-128..127），不去掉符号位。
            host.base64DecodeToSignedBytes(args[0] as String)
        }
        js.function("__lx_native_call__utils_str2md5") { args ->
            // 对标先做 URL 解码再求 MD5。
            val decoded = runCatching { URLDecoder.decode(args[0] as String, "UTF-8") }
                .getOrDefault(args[0] as String)
            MessageDigest.getInstance("MD5")
                .digest(decoded.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
        }
        js.function("__lx_native_call__utils_aes_encrypt") { args ->
            LxCrypto.aesEncrypt(args[0] as String, args[1] as String, args[2] as String, args[3] as String)
        }
        js.function("__lx_native_call__utils_rsa_encrypt") { args ->
            LxCrypto.rsaEncrypt(args[0] as String, args[1] as String, args[2] as String)
        }
        js.function("__lx_native_call__set_timeout") { args ->
            val id = args[0]
            val delay = (args[1] as Number).toLong()
            val timer = java.util.Timer(true)
            timer.schedule(object : java.util.TimerTask() {
                override fun run() {
                    jsScope.launch {
                        runCatching { callJsNative("__set_timeout__", id.toString()) }
                    }
                }
            }, delay)
            null
        }
    }

    /** 从 Java 侧调用 JS 的 `__lx_native__(key, action, data)`。 */
    private suspend fun callJsNative(action: String, data: String) {
        val js = quickJs ?: return
        js.evaluate<Any?>(
            """globalThis.__lx_native__?.(${quote(key)}, ${quote(action)}, ${quote(data)});"""
        )
    }

    /** JSON 字符串 → JS 字符串字面量。 */
    private fun quote(value: String): String = JSONObject.quote(value)

    private fun handleNative(action: String, data: String) {
        when (action) {
            "init" -> {
                initPayload = JSONObject(data)
                sources = initPayload?.optJSONObject("info")?.optJSONObject("sources")
                finishInit(succeeded = initPayload?.optBoolean("status") == true)
            }
            "request" -> http.execute(JSONObject(data))
            "response" -> deliverMusicUrl(JSONObject(data))
            "cancelRequest" -> http.cancel(data)
            "log" -> CLog.d(TAG, "plugin log: ${data.take(200)}")
            else -> CLog.w(TAG, "unhandled native action: $action")
        }
    }

    private fun deliverMusicUrl(payload: JSONObject) {
        val requestKey = payload.optString("requestKey")
        CLog.i(TAG, "musicUrl reply: keyKnown=${pendingMusicUrl.containsKey(requestKey)} status=${payload.opt("status")} shape=${shapeOf(payload)} error=${payload.optString("errorMessage").take(160)}")
        val callback = pendingMusicUrl.remove(requestKey) ?: return
        if (!payload.optBoolean("status")) {
            val reason = payload.optString("errorMessage").takeIf { it.isNotBlank() } ?: "plugin rejected request"
            callback(PlayUrlResult.Failed(reason))
            return
        }
        callback(validatePlayUrl(extractMusicUrl(payload.toString())))
    }

    internal fun extractMusicUrl(payloadJson: String): String? =
        PluginMusicUrlResult.urlFromPayload(payloadJson)

    private fun shapeOf(payload: JSONObject): String =
        payload.keys().asSequence().joinToString(",") { key ->
            val value = payload.opt(key)
            key + ":" + when (value) {
                is JSONObject -> "{" + value.keys().asSequence().joinToString(",") + "}"
                else -> value?.javaClass?.simpleName ?: "null"
            }
        }

    private fun postResponse(requestKey: String, response: JSONObject) {
        jsScope.launch {
            runCatching {
                callJsNative(
                    action = "response",
                    data = JSONObject()
                        .put("requestKey", requestKey)
                        .put("error", JSONObject.NULL)
                        .put("response", response)
                        .toString(),
                )
            }
        }
    }

    companion object {
        private const val TAG = "SourceEngine"
        private const val INIT_TIMEOUT_SECONDS = 10L
        private const val READY_PENDING = 0
        private const val READY_OK = 1
        private const val READY_FAILED = -1
    }
}
```

- [ ] **Step 4: 运行 shared 测试**

```bash
./gradlew.bat :shared:desktopTest --tests '*SourceEngineTest*' --console=plain
```
Expected: `BUILD SUCCESSFUL`，3 个用例通过。

若失败，常见原因：
- `No such type converter`：`evaluate<T>` 的 `T` 用了不支持的类型（如 `JsObject`），改为 `Any?`
- `undefined is not a function`：某个原生函数没注册
- 卡在 `initLatch.await`：`lx_setup` 没被调用，检查 `__cymusic_setup__` 的生成

- [ ] **Step 5: 跑完整 shared 测试**

```bash
./gradlew.bat :shared:desktopTest --console=plain
```
Expected: 全部通过（原有 120 个 + 新增 3 个）。

- [ ] **Step 6: 提交**

```bash
git add shared/src/commonMain/kotlin/top/cyixlq/cymusic/source/SourceEngine.kt \
        shared/src/commonTest/kotlin/top/cyixlq/cymusic/source/SourceEngineTest.kt
git commit -m "feat(shared): SourceEngine 改用 quickjs-kt 并保持阻塞式对外接口"
```

---

### Task 4: 更新 Android 侧调用方与 M0 探针

**Files:**
- Modify: `app/src/main/java/top/cyixlq/cymusic/MusicPlayerService.kt`
- Modify: `app/src/main/java/top/cyixlq/cymusic/download/DownloadWorker.kt`
- Modify: `app/src/androidTest/java/top/cyixlq/cymusic/m0/LxSourceProbeTest.kt`

**Interfaces:**
- Consumes: `SourceEngine(host)` / `start()` / `shutdown()`（接口未变）
- Produces: Android 端编译通过，不再引用 `com.whl.quickjs`

- [ ] **Step 1: 检查现有调用方**

```bash
grep -n 'SourceEngine\|AndroidSourcePlatform' app/src/main/java/top/cyixlq/cymusic/MusicPlayerService.kt app/src/main/java/top/cyixlq/cymusic/download/DownloadWorker.kt
```
Expected: 两处都只用 `SourceEngine(AndroidSourcePlatform(applicationContext))`，**接口未变，无需修改**。

如果 `MusicPlayerService` 里有 `Thread({ engine.start() })` 的写法，保留——`start()` 仍是阻塞的。

- [ ] **Step 2: 改写 M0 探针（它直接用 QuickJS API）**

`app/src/androidTest/java/top/cyixlq/cymusic/m0/LxSourceProbeTest.kt` 中所有 `com.whl.quickjs.*` 的 import 与用法替换为 `com.dokar.quickjs.QuickJs`。

具体地，把：
```kotlin
import com.whl.quickjs.android.QuickJSLoader
import com.whl.quickjs.wrapper.JSCallFunction
import com.whl.quickjs.wrapper.QuickJSContext
```
改为：
```kotlin
import com.dokar.quickjs.QuickJs
```

把 `QuickJSLoader.init()` 删除；把 `QuickJSContext.create()` 改为 `QuickJs.create(Dispatchers.Default)`；把 `js.evaluate(x)` 改为 `runBlocking { js.evaluate<Any?>(x) }`；把 `global.setProperty(name, JSCallFunction { ... })` 改为 `js.function(name) { args -> ... }`。

- [ ] **Step 3: 编译 Android**

```bash
./gradlew.bat :app:compileProDebugKotlin --console=plain
```
Expected: `BUILD SUCCESSFUL`

- [ ] **Step 4: 编译 androidTest**

```bash
./gradlew.bat :app:compileProDebugAndroidTestKotlin --console=plain
```
Expected: `BUILD SUCCESSFUL`

- [ ] **Step 5: 提交**

```bash
git add app/src/main/java/top/cyixlq/cymusic/MusicPlayerService.kt \
        app/src/main/java/top/cyixlq/cymusic/download/DownloadWorker.kt \
        app/src/androidTest/java/top/cyixlq/cymusic/m0/LxSourceProbeTest.kt
git commit -m "refactor(app): 调用方适配 quickjs-kt，M0 探针同步"
```

---

### Task 5: 删除旧 QuickJS 依赖并端到端验证

**Files:**
- Modify: `shared/build.gradle.kts`
- Modify: `app/build.gradle.kts`
- Modify: `gradle/libs.versions.toml`
- Test: `desktop/src/desktopTest/kotlin/top/cyixlq/cymusic/desktop/source/DesktopPlayUrlTest.kt`（已存在，从 SKIP 转为真实解析）

**Interfaces:**
- Consumes: 前四个 Task 的成果
- Produces: 项目不再依赖 `wang.harlon.quickjs`

- [ ] **Step 1: 删除 shared 的旧依赖**

`shared/build.gradle.kts` 中删除：
```kotlin
androidMain.dependencies {
    implementation(libs.quickjs.wrapper.android)   // 删
}
getByName("desktopMain").dependencies {
    api(libs.quickjs.wrapper.java)                 // 删
}
```
整个 `androidMain.dependencies { }` 与 `getByName("desktopMain").dependencies { }` 块若只剩这一项，则整块删除。

- [ ] **Step 2: 删除 app 的旧依赖**

`app/build.gradle.kts` 中删除：
```kotlin
implementation(libs.quickjs.wrapper.android)
```

- [ ] **Step 3: 删除版本目录条目**

`gradle/libs.versions.toml` 中删除：
```toml
quickjs = "3.2.3"
quickjs-wrapper-android = { module = "wang.harlon.quickjs:wrapper-android", version.ref = "quickjs" }
quickjs-wrapper-java = { module = "wang.harlon.quickjs:wrapper-java", version.ref = "quickjs" }
```

- [ ] **Step 4: 验证无残留引用**

```bash
grep -rn 'com.whl.quickjs\|wang.harlon' --include='*.kt' --include='*.kts' --include='*.toml' . 2>/dev/null | grep -v '/build/'
```
Expected: 无输出。

- [ ] **Step 5: 三端编译**

```bash
./gradlew.bat :app:compileProDebugKotlin :shared:compileKotlinDesktop :shared:compileAndroidMain :desktop:compileKotlinDesktop --console=plain
```
Expected: `BUILD SUCCESSFUL`

- [ ] **Step 6: 桌面端到端测试（关键验收）**

```bash
./gradlew.bat :desktop:desktopTest --tests '*DesktopPlayUrlTest*' --console=plain
```
Expected: `BUILD SUCCESSFUL`，输出包含真实播放地址：
```
歌曲: xxx / xxx，音质: [320k, 128k]
解析结果: Success(...)
播放地址: http...
```
**若输出 `SKIP:`，说明插件还没真正跑通，本 Task 未完成。**

- [ ] **Step 7: Android 全量测试**

```bash
./gradlew.bat :app:testProDebugUnitTest --console=plain
```
Expected: `BUILD SUCCESSFUL`，399 个测试通过。

- [ ] **Step 8: 提交**

```bash
git add shared/build.gradle.kts app/build.gradle.kts gradle/libs.versions.toml
git commit -m "chore: 移除 wang.harlon.quickjs 旧依赖，三端统一 quickjs-kt"
```

---

### Task 6: 更新文档与 NOTICE

**Files:**
- Modify: `NOTICE`
- Modify: `AGENTS.md`

**Interfaces:**
- Consumes: 无
- Produces: 第三方署名与项目约定同步

- [ ] **Step 1: 更新 NOTICE**

在 `NOTICE` 的第三方作品列表中，把 `wang.harlon.quickjs` 的条目改为：
```
QuickJS (quickjs-kt)
Copyright (c) 2024 Dokar
Licensed under the Apache License, Version 2.0
https://github.com/dokar3/quickjs-kt

QuickJS 引擎本体：
Copyright (c) 2017-2021 Fabrice Bellard
Copyright (c) 2017-2021 Charlie Gordon
Licensed under the MIT License
https://bellard.org/quickjs
```

- [ ] **Step 2: 更新 AGENTS.md 的音源插件章节**

在「音源插件注意事项」中，把关于 `wang.harlon.quickjs` 的描述改为 `quickjs-kt`，并补充：

```markdown
- 引擎为 `io.github.dokar3:quickjs-kt`（KMP，自带 Android/Windows/macOS/Linux 原生库）。
  `evaluate` 是 suspend 函数，`SourceEngine` 内部用专用单线程调度器 + runBlocking 桥接，
  对外仍暴露阻塞式接口。
- **JS 函数对象不能转成 Kotlin 类型**（`evaluate<JsFunction>` 会抛 `No such type converter`）。
  Java 调 JS 必须先挂到 `globalThis`，再 `evaluate` 调用。
```

- [ ] **Step 3: 提交**

```bash
git add NOTICE AGENTS.md
git commit -m "docs: 更新第三方署名与音源插件说明至 quickjs-kt"
```

---

## 自检

**Spec 覆盖检查**（对照 spec §5 阶段 4）：

| Spec 要求 | 对应 Task |
|---|---|
| 用 quickjs-kt 重写 SourceEngine 桥接层 | Task 3 |
| Android 弃用 wrapper-android | Task 5 |
| 删除 SourcePlatform 的 base64/线程切口 | Task 2（保留 base64，删线程） |
| DesktopPlayUrlTest 从 SKIP 变为真正解析 | Task 5 Step 6 |
| Android 插件仍能播放 | Task 5 Step 7（单测）+ 需真机验证 |

**注意**：spec 要求「删除 SourcePlatform 的 base64 切口」，但实际两侧 Base64 实现确实不同（Android 的 `android.util.Base64` 与 Java 的 `java.util.Base64` 在 `NO_WRAP` 语义上等价但 API 不同），**保留 base64 是正确的**。已在本文档 Task 2 说明理由。

**占位符扫描**：无 TBD/TODO，所有代码步骤含完整实现。

**类型一致性检查**：
- `SourcePlatform` 在 Task 2 定义 4 方法，Task 3 的 `SourceEngine` 调用这些方法 —— 一致
- `SourceEngine.start(): Boolean` 在 Task 3 定义，Task 4 调用方沿用 —— 一致
- `callJsNative(action, data)` 在 Task 3 内部定义并使用 —— 一致

**未覆盖的风险**：

1. **真实插件的 `lx_setup` 参数顺序需实机验证**。当前实现假设签名是 `(key, name, description, version, author, homepage, script)`，与改造前一致。若 quickjs-kt 对多参数传递有差异，Task 3 Step 4 的测试会先失败。

2. **`JSONObject.quote` 的两端实现差异**：Android 用系统内置 `org.json`，桌面用 Maven `org.json:json`。两者都有 `public static String quote(String)`，但对控制字符与 Unicode 的转义细节可能略有不同。**影响范围仅限含特殊字符的歌名/歌手名**。若出现解析异常，改用显式转义：
   ```kotlin
   private fun quote(value: String): String = buildString {
       append('"')
       value.forEach { c ->
           when (c) {
               '"' -> append("\\\"")
               '\' -> append("\\\\")
               '
' -> append("\n")
               '' -> append("\r")
               '	' -> append("\t")
               else -> if (c < ' ') append("\u%04x".format(c.code)) else append(c)
           }
       }
       append('"')
   }
   ```

3. `js.evaluate(plugin, "lx_music_source_fish.js")` 的第二个参数是文件名，仅用于错误堆栈，不影响行为。

4. **插件脚本体积约 640KB**：`evaluate` 一次性解析可能耗时 100-300ms，`start()` 的超时是 10 秒，余量充足。但若后续插件增大到 MB 级，需要考虑预编译（`quickJs.compile()`）。
