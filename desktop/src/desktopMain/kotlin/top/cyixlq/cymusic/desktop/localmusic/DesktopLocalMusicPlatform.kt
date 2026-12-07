package top.cyixlq.cymusic.desktop.localmusic

import top.cyixlq.cymusic.desktop.toPlayableUri

import androidx.compose.runtime.Composable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.cyixlq.cymusic.desktop.localmusic.JaudioTaggerMetadataReader.Companion.sha1
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.ui.LocalMusicPlatform
import top.cyixlq.cymusic.utils.CLog
import java.io.File
import java.net.URI

/**
 * 本地音乐的桌面实现：递归扫盘 + jaudiotagger 读标签 + 直接删文件。
 *
 * 桌面没有运行时权限，也没有 MediaStore，所以与 Android 的实现差异很大：
 * 扫描范围固定为「音乐目录 + 下载目录」，界面只读数据库（与 Android 一致），
 * 用户点「扫描歌曲」时才真正走这一遍。
 *
 * [roots] 与 [coversDir] 都可注入：测试要在临时目录上跑，不能让扫描碰真实用户目录。
 */
class DesktopLocalMusicPlatform(
    private val roots: List<File> = defaultRoots(),
    private val coversDir: File = defaultCoversDir(),
    private val metadataReader: JaudioTaggerMetadataReader = JaudioTaggerMetadataReader(),
) : LocalMusicPlatform {

    /** 桌面端没有运行时权限概念，一律视为已授权。 */
    override fun hasReadPermission(): Boolean = true

    @Composable
    override fun rememberPermissionRequester(): (onResult: (Boolean) -> Unit) -> Unit =
        // 不弹任何东西，直接回调成功：界面那条「先要权限再扫描」的分支在这里一次走通。
        { onResult -> onResult(true) }

    /**
     * 递归扫描 [roots]，返回所有能识别的音频文件。
     *
     * 读标签是逐文件打开，放在 IO 线程上；单首读失败只回退字段，不会丢条目
     * （见 [JaudioTaggerMetadataReader]）。
     */
    override suspend fun scan(): List<Song> = withContext(Dispatchers.IO) {
        // 用规范化路径去重：同一文件可能同时通过符号链接 / 大小写差异出现两次。
        val seen = mutableSetOf<String>()
        val files = mutableListOf<File>()
        roots.forEach { root ->
            collectAudioFiles(root, seen, files, depth = 0)
        }
        // 结果顺序固定，界面与测试都不受文件系统枚举顺序影响。
        files.sortedBy { it.absolutePath }.map { file ->
            val canonical = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
            val metadata = metadataReader.read(file, coversDir)
            Song(
                platform = Platform.LOCAL,
                // 取路径 sha1 的前 16 位：同一路径永远得到同一个 id，
                // 重扫后数据库里的记录不会变成一批「新歌」。
                id = sha1(canonical).take(16),
                name = metadata.title,
                artist = metadata.artist,
                album = metadata.album,
                duration = metadata.durationMs,
                cover = metadata.coverUri,
                // 本地文件只有一份音频，没有音质可选。
                availableQualities = emptyList(),
                // VLC 直接读 file:// 地址播放，不需要平台解析。
                // 必须三斜杠 file:///，否则 libVLC 播不出来（见 toPlayableUri 的说明）
                localUri = file.toPlayableUri(),
            )
        }
    }

    /**
     * 删除本地文件；[deleteFile] 为 false 时只删数据库记录（由调用方做），这里什么都不动。
     *
     * 返回值是「文件是否真的被删掉」：文件早已不存在时 `File.delete()` 返回 false，
     * 界面据此提示「删除失败」，与 Android 的语义一致。
     */
    override suspend fun deleteFromDevice(song: Song, deleteFile: Boolean): Boolean {
        if (!deleteFile) return false
        val target = song.localUri?.toLocalFileOrNull() ?: return false
        return withContext(Dispatchers.IO) {
            runCatching { target.delete() }
                .onFailure { CLog.w(TAG, "delete local file failed: ${song.localUri}, ${it.javaClass.simpleName}") }
                .getOrDefault(false)
        }
    }

    companion object {
        private const val TAG = "DesktopLocalMusic"

        /** 认识的音频扩展名，比较时一律转小写。 */
        private val AUDIO_EXTENSIONS = setOf("mp3", "flac", "m4a", "ogg", "wav", "ape")

        /** 递归深度上限：防符号链接成环时无限下钻。 */
        private const val MAX_DEPTH = 12

        internal fun defaultRoots(): List<File> {
            val home = File(System.getProperty("user.home"))
            return listOf(File(home, "Music"), File(home, "Downloads"))
        }

        internal fun defaultCoversDir(): File =
            File(File(System.getProperty("user.home"), ".cymusic"), "covers")

        internal fun isAudioFile(file: File): Boolean =
            file.isFile && file.extension.lowercase() in AUDIO_EXTENSIONS

        /**
         * 深度优先收集音频文件，按规范化路径去重。
         *
         * 不用 `walkTopDown()`：那个 API 遇到无权限目录只是静默跳过，
         * 而这里需要自己控制深度、并且对「目录根本不存在」保持安静。
         */
        private fun collectAudioFiles(
            dir: File,
            seen: MutableSet<String>,
            out: MutableList<File>,
            depth: Int,
        ) {
            if (depth > MAX_DEPTH || !dir.isDirectory) return
            val children = runCatching { dir.listFiles() }.getOrNull() ?: return
            children.forEach { child ->
                when {
                    child.isDirectory -> {
                        val key = runCatching { child.canonicalPath }.getOrDefault(child.absolutePath)
                        if (seen.add(key)) collectAudioFiles(child, seen, out, depth + 1)
                    }

                    isAudioFile(child) -> {
                        val key = runCatching { child.canonicalPath }.getOrDefault(child.absolutePath)
                        if (seen.add(key)) out.add(child)
                    }
                }
            }
        }
    }
}

/**
 * `file:` 协议才认，其它（如 `content:`）在桌面端不可能出现。
 *
 * 放顶层而不是 companion：扫描测试要直接验证「扫出来的 localUri 能还原成文件」，
 * 这是删除路径的前提，值得单独测。
 */
internal fun String.toLocalFileOrNull(): File? = runCatching {
    val uri = URI(this)
    if (!uri.scheme.equals("file", ignoreCase = true)) return null
    File(uri)
}.getOrNull()
