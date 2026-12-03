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
