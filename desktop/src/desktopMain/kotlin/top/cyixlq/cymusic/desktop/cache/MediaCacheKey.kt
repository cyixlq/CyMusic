package top.cyixlq.cymusic.desktop.cache

import top.cyixlq.cymusic.desktop.localmusic.JaudioTaggerMetadataReader.Companion.sha1
import top.cyixlq.cymusic.source.PlayCacheKeys

/**
 * 媒体缓存键与磁盘路径的纯函数（阶段 9 §5.7.1）。
 *
 * 键的格式与 Android 完全一致：`平台:ID:音质`（[PlayCacheKeys] 是唯一一份编解码）。
 * 用它而不是播放地址做键，是因为同一首歌每次解析出来的 CDN 地址都不同
 * （带签名、带过期时间），拿地址当键等于永不命中。
 *
 * 键里有 `:` 且歌曲 ID 可能来自任意平台，**不能**直接当文件名：
 * - `:` 在 Windows 上是保留字符（ADS 分隔符，写盘会失败或变成备用数据流）；
 * - 长度与字符集也不可控。
 *
 * 所以文件名一律取 sha1（40 位小写十六进制）。sha1 在这里只用于「把不定长字符串
 * 压成定长文件名」，不承担任何安全职责——缓存目录是本机用户自己的。
 *
 * 复用 [JaudioTaggerMetadataReader] 里的那份实现：同一个模块里已经有两处在用
 * （本地音乐 id、封面文件名），再抄第三份迟早会漂移。
 */
object MediaCacheKey {

    /** 缓存文件所在子目录，相对 `~/.cymusic/cache`。 */
    const val ROOT_DIR = "media"

    /**
     * 构造缓存键。
     *
     * 直接委托给 [PlayCacheKeys.format]：Android 的 `PlayCacheKeyFactory` 用的是同一个
     * 函数，两边键一致，将来真要做跨端缓存迁移也不用换算。
     */
    fun of(platform: String, songId: String, quality: String): String =
        PlayCacheKeys.format(platform, songId, quality)

    /** 缓存键 → 文件名（不带扩展名、不带目录）。 */
    fun fileName(cacheKey: String): String = sha1(cacheKey)

    /** 缓存键 → 相对 `~/.cymusic/cache` 的路径，用 `/` 分隔（与平台无关的写法）。 */
    fun relativePath(cacheKey: String): String = "$ROOT_DIR/${fileName(cacheKey)}"
}
