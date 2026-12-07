package top.cyixlq.cymusic.desktop.localmusic

import top.cyixlq.cymusic.desktop.toPlayableUri

import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import java.io.File
import java.security.MessageDigest
import java.util.logging.Level
import java.util.logging.Logger

/**
 * 单个音频文件的标签读取结果。
 *
 * 所有字段都保证「可展示」：读不到的值在这里就回退好（标题用文件名、其余空 / 0），
 * 调用方不必再判空分支——扫描是要遍历成百上千个文件的，每个字段都补一遍容易漏。
 */
data class SongMetadata(
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    /** 内嵌封面落盘后的 `file://` 地址；没有封面为 null。 */
    val coverUri: String?,
)

/**
 * 用 jaudiotagger 读本地音频文件的标签与内嵌封面。
 *
 * 和 Android 的 `LocalMetadataReader` 是同一件事的另一份实现：那边用系统
 * `MediaMetadataRetriever`，桌面没有等价物，只能引第三方库。
 *
 * **读失败不等于文件无效**：录音、下载中断、格式罕见（ape 的某些变体）都会让
 * `AudioFileIO.read` 抛异常，但文件本身仍可能被 VLC 正常播放。因此任何异常都
 * 只让字段回退，条目本身必须保留。
 */
class JaudioTaggerMetadataReader {

    /**
     * 读 [file] 的标签；内嵌封面写到 [coversDir]，文件名取路径的 sha1。
     *
     * 封面按「绝对路径」命名：同一文件反复扫描落在同一个文件名上，不会越扫越多。
     *
     * **写入前要比一下内容**：命中同名时若字节完全相同就跳过写盘。每次「扫描歌曲」
     * 都会把整棵树重读一遍，无条件覆盖写会让成千上万个文件在同一秒里被重写，
     * 白白磨损磁盘、也会让 `~/.cymusic/covers` 的修改时间永远在跳。
     *
     * 内容不同则**保留旧文件**、直接复用地址：封面变了但路径不变时，界面上那张图
     * 不会因为文件名复用而拿到另一半的字节缓存（Coil 按 URI 缓存），
     * 覆盖写反而会让新旧两张图在缓存里打架。下节「封面刷新」一并处理。
     */
    fun read(file: File, coversDir: File): SongMetadata {
        val fallbackTitle = file.nameWithoutExtension
        val audioFile = runCatching { AudioFileIO.read(file) }.getOrNull()
            ?: return SongMetadata(
                title = fallbackTitle,
                artist = "",
                album = "",
                durationMs = 0L,
                coverUri = null,
            )

        // 时长：trackLength 是「整秒」，乘 1000 换成毫秒。部分文件返回 0，保留 0。
        val durationMs = runCatching { audioFile.audioHeader.trackLength.toLong() * 1000L }
            .getOrDefault(0L)

        val tag = runCatching { audioFile.tag }.getOrNull()
        val artist = tag?.let { clean(it, FieldKey.ARTIST) }
            // 没有 ARTIST 时很多文件只写了 ALBUMARTIST，与 Android 侧的回退顺序一致。
            ?: tag?.let { clean(it, FieldKey.ALBUM_ARTIST) }
            ?: ""

        return SongMetadata(
            title = tag?.let { clean(it, FieldKey.TITLE) } ?: fallbackTitle,
            artist = artist,
            album = tag?.let { clean(it, FieldKey.ALBUM) } ?: "",
            durationMs = durationMs,
            coverUri = readCover(file, tag, coversDir),
        )
    }

    /** 取第一张内嵌封面写盘；读取 / 写盘任何一步失败都当作「没有封面」。 */
    private fun readCover(
        file: File,
        tag: org.jaudiotagger.tag.Tag?,
        coversDir: File,
    ): String? {
        val binary = runCatching { tag?.firstArtwork?.binaryData }.getOrNull() ?: return null
        if (binary.isEmpty()) return null
        return runCatching {
            coversDir.mkdirs()
            val target = File(coversDir, "${sha1(file.absolutePath)}.img")
            // 只在内容变了时才写：重复扫描不该把整棵树的封面重写一遍。
            if (!target.exists() || !target.readBytes().contentEquals(binary)) {
                target.writeBytes(binary)
            }
            target.toPlayableUri()
        }.getOrNull()
    }

    /**
     * 读一个字段并去掉首尾空白；null / 空白一律转成 null，交给调用方回退。
     *
     * jaudiotagger 对缺失字段返回空串（不是 null），且不少文件里写着全空白，
     * 所以「空白」必须和「缺失」同样处理，否则界面上会出现一个空的歌手栏。
     */
    private fun clean(tag: org.jaudiotagger.tag.Tag, key: FieldKey): String? =
        runCatching { tag.getFirst(key) }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }

    companion object {
        /**
         * sha1 十六进制串（40 位小写）。
         *
         * 与 `DesktopLocalMusicPlatform` 的 id 生成共用同一算法，分开放会漂移。
         */
        internal fun sha1(value: String): String =
            MessageDigest.getInstance("SHA-1")
                .digest(value.toByteArray(Charsets.UTF_8))
                .joinToString("") { byte -> ((byte.toInt() and 0xFF) + 0x100).toString(16).substring(1) }

        init {
            // jaudiotagger 对每个读不出的文件都会打一条 WARNING（扫描时满屏都是），
            // 而这里的失败本来就是预期内的分支。只关它自己的 logger，不动全局。
            Logger.getLogger("org.jaudiotagger").level = Level.OFF
        }
    }
}
