package top.cyixlq.cymusic.source

/**
 * 音源插件运行时的平台切口。
 *
 * `SourceEngine` 原本直接依赖 Android 的 `QuickJSLoader`、`android.util.Base64`、
 * `HandlerThread` 和 `assets/R.raw`。这些都不属于 JVM 通用能力，因此抽成接口，
 * Android 与桌面各给一份实现。
 *
 * 注意：QuickJS 的 wrapper 有两个制品——
 * `wang.harlon.quickjs:wrapper-android`（依赖 Android 的 `QuickJSLoader.init`）
 * 与 `wrapper-java`（纯 JVM）。两者 API 同包名同签名，差异只有初始化方式，
 * 因此这里只抽象「初始化」与「Base64」两件事。
 */
interface SourcePlatform {

    /** 初始化 QuickJS 原生库。Android 需要显式 `QuickJSLoader.init()`，JVM 通常空实现。 */
    fun initQuickJs()

    /** Base64 编码（无换行）。 */
    fun base64Encode(text: String): String

    /** Base64 解码，返回 Java 有符号字节的字符串形式（`[1, -2, 3]`）。 */
    fun base64DecodeToSignedBytes(text: String): String

    /** 读取插件预加载脚本（`assets/script/user-api-preload.js`）。 */
    fun readPreloadScript(): String

    /** 读取音源插件源码（`res/raw/lx_music_source_fish.js`）。 */
    fun readPluginScript(): String

    /** 在插件线程上执行 [block]。 */
    fun runOnEngineThread(block: () -> Unit): Boolean

    /** 停止插件线程。 */
    fun shutdownEngineThread()
}
