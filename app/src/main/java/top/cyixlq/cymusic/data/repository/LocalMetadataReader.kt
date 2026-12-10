package top.cyixlq.cymusic.data.repository

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.cyixlq.cymusic.utils.CLog

/**
 * 单首本地歌曲的内嵌元数据。
 *
 * 只保留「文件里确实写了」的字段；读不到的字段为 null，由调用方回退到媒体库的值。
 */
data class LocalSongTags(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val coverBytes: ByteArray? = null,
    val rawLyric: String? = null,
) {
    /** 是否有任何字段来自文件内嵌标签。 */
    val isEmpty: Boolean
        get() = title == null && artist == null && album == null &&
            coverBytes == null && rawLyric.isNullOrBlank()

    // ByteArray 在 data class 里默认按引用比较，这里按内容比较，避免日志与测试里的意外不等。
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is LocalSongTags) return false
        return title == other.title &&
            artist == other.artist &&
            album == other.album &&
            rawLyric == other.rawLyric &&
            (coverBytes?.contentEquals(other.coverBytes ?: ByteArray(0)) ?: (other.coverBytes == null))
    }

    override fun hashCode(): Int {
        var result = title?.hashCode() ?: 0
        result = 31 * result + (artist?.hashCode() ?: 0)
        result = 31 * result + (album?.hashCode() ?: 0)
        result = 31 * result + (rawLyric?.hashCode() ?: 0)
        result = 31 * result + (coverBytes?.contentHashCode() ?: 0)
        return result
    }
}

/**
 * 读取本地音频文件的内嵌标签（ID3 的 TIT2/TPE1/TALB/APIC/USLT，FLAC 的 VORBIS_COMMENT 等）。
 *
 * 为什么要单独读：MediaStore 只索引系统扫描时提取的少量字段，
 * 封面与歌词根本不在索引里；而很多下载到本地的歌，文件本身带着完整的标签。
 * 用户明确要求「有元信息就优先展示文件里的」，因此这里以文件为准、媒体库兜底。
 *
 * 读标签要打开文件并解析头部，属于 IO 密集操作，且部分损坏文件会抛异常，
 * 所以整段用 runCatching 包住：任何一首读失败都只影响这一首，不让扫描整体失败。
 */
class LocalMetadataReader(private val context: Context) {

    suspend fun readAll(songs: List<top.cyixlq.cymusic.model.bean.Song>): Map<String, LocalSongTags> =
        withContext(Dispatchers.IO) {
            songs.mapNotNull { song ->
                val uri = song.localUri ?: return@mapNotNull null
                val tags = read(uri) ?: return@mapNotNull null
                if (tags.isEmpty) null else song.id to tags
            }.toMap()
        }

    suspend fun read(mediaUri: String): LocalSongTags? = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, Uri.parse(mediaUri))
            LocalSongTags(
                title = retriever.clean(MediaMetadataRetriever.METADATA_KEY_TITLE),
                artist = retriever.clean(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    ?: retriever.clean(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST),
                album = retriever.clean(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                coverBytes = retriever.embeddedPicture,
                // 系统 API 不解析歌词帧，单独读文件头部；读不到不影响其它字段。
                rawLyric = readEmbeddedLyric(Uri.parse(mediaUri)),
            )
        } catch (error: Exception) {
            CLog.w(TAG, "read local tags failed: $mediaUri, ${error.javaClass.simpleName}")
            null
        } finally {
            try {
                retriever.release()
            } catch (_: Throwable) {
                // release 抛异常没有任何补救手段，且不能覆盖上面的返回值。
            }
        }
    }

    /** 打开文件流交给 [EmbeddedLyricReader]；失败（无权限、文件损坏）返回 null。 */
    private fun readEmbeddedLyric(uri: Uri): String? = runCatching {
        context.contentResolver.openInputStream(uri)?.use(EmbeddedLyricReader::read)
    }.getOrElse { error ->
        CLog.w(TAG, "read embedded lyric failed: $uri, ${error.javaClass.simpleName}")
        null
    }

    /** `<unknown>`、空白、以及纯粹的占位串都视为「文件没写这一项」。 */
    private fun MediaMetadataRetriever.clean(key: Int): String? =
        extractMetadata(key)?.trim()?.takeIf { it.isNotEmpty() && it != UNKNOWN_PLACEHOLDER }

    private companion object {
        const val TAG = "LocalMetadataReader"
        const val UNKNOWN_PLACEHOLDER = "<unknown>"
    }
}
