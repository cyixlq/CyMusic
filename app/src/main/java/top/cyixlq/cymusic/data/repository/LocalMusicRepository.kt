package top.cyixlq.cymusic.data.repository

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.utils.CLog

/**
 * 本地音乐扫描（我的 → 本地）。
 *
 * 媒体库是索引来源，扫描结果写入 `local_song` 表（[LocalMusicStore]）：
 * 界面只读表，进程重启不重新扫描，只有用户点「扫描歌曲」才刷新。
 *
 * **元信息优先级：文件内嵌标签 > 媒体库索引 > 占位文案。**
 * 媒体库只索引系统扫描时提取的少量字段（没有封面与歌词），
 * 而下载到本地的歌通常在文件里带着完整标签，所以逐首读一次内嵌标签去覆盖。
 */
class LocalMusicRepository(
    private val context: Context,
    private val metadataReader: LocalMetadataReader = LocalMetadataReader(context),
    private val coverStore: LocalCoverStore = LocalCoverStore(context),
) {

    /** 扫描媒体库并用内嵌标签补全，结果**不落库**，由调用方决定是否写入。 */
    suspend fun scan(): List<Song> = withContext(Dispatchers.IO) {
        val rows = queryMediaStore()
        // 内嵌标签读取要逐个打开文件，放在这里一次做完，UI 侧只拿最终结果。
        val tagsByKey = metadataReader.readAll(rows)
        rows.map { song ->
            val tags = tagsByKey[song.id] ?: return@map song
            song.withEmbeddedTags(tags, coverStore)
        }
    }

    /**
     * 删除本地歌曲：先删媒体库条目，勾选时连文件一起删。
     *
     * 文件删除通过 ContentResolver 的 delete 完成（MediaStore 会同时移除物理文件），
     * 因此不需要存储权限之外的额外处理。返回值表示文件是否确实删掉。
     */
    suspend fun deleteFromDevice(song: Song, deleteFile: Boolean): Boolean = withContext(Dispatchers.IO) {
        if (!deleteFile) return@withContext true
        val uri = song.localUri?.let(Uri::parse) ?: return@withContext false
        runCatching { context.contentResolver.delete(uri, null, null) >= 0 }
            .onFailure { CLog.w(TAG, "delete local file failed: $uri, ${it.javaClass.simpleName}") }
            .getOrDefault(false)
    }

    private fun queryMediaStore(): List<Song> {
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.ALBUM_ID,
        )
        val songs = mutableListOf<Song>()
        runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                // IS_MUSIC 会把铃声、通知音排除在外。
                "${MediaStore.Audio.Media.IS_MUSIC} != 0",
                null,
                "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC",
            )?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val displayColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                val artistColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val durationColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val albumIdColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                while (cursor.moveToNext()) {
                    songs += LocalSongMapper.create(
                        id = cursor.getLong(idColumn),
                        title = cursor.getString(titleColumn),
                        displayName = cursor.getString(displayColumn),
                        artist = cursor.getString(artistColumn),
                        album = cursor.getString(albumColumn),
                        durationMs = cursor.getLong(durationColumn),
                        albumId = cursor.getLong(albumIdColumn),
                    )
                }
            }
        }.onFailure {
            CLog.e(TAG, "scan local music failed", it)
        }
        return songs
    }

    private companion object {
        const val TAG = "LocalMusicRepository"
    }
}

/**
 * 用文件内嵌标签覆盖媒体库字段。
 *
 * 逐字段覆盖而不是整条替换：内嵌标签经常只写了歌名和歌手，
 * 没有封面时仍要保留媒体库给的专辑封面。
 */
internal fun Song.withEmbeddedTags(tags: LocalSongTags, coverStore: LocalCoverStore): Song {
    val embeddedCover = tags.coverBytes?.let { coverStore.save(id, it) }
    return copy(
        name = tags.title ?: name,
        artist = tags.artist ?: artist,
        album = tags.album ?: album,
        cover = embeddedCover ?: cover,
    )
}

/**
 * MediaStore 行 → 公用歌曲实体。
 *
 * 抽成对象是为了脱离 ContentResolver 做单测：媒体库里 TITLE 可能为空、
 * ARTIST 常见 `<unknown>`，这两种情况都要落到可读的兜底文案。
 */
internal object LocalSongMapper {

    private const val UNKNOWN_ARTIST = "未知艺术家"
    private const val UNKNOWN_SONG = "未知歌曲"
    private const val UNKNOWN_PLACEHOLDER = "<unknown>"
    private const val MEDIA_URI_PREFIX = "content://media/external/audio/media/"
    private const val ALBUM_ART_PREFIX = "content://media/external/audio/albumart/"

    fun create(
        id: Long,
        title: String?,
        displayName: String?,
        artist: String?,
        album: String?,
        durationMs: Long,
        albumId: Long,
    ): Song = Song(
        platform = Platform.LOCAL,
        id = id.toString(),
        name = title.clean() ?: fileNameWithoutExtension(displayName) ?: UNKNOWN_SONG,
        artist = artist.clean() ?: UNKNOWN_ARTIST,
        album = album.clean(),
        duration = durationMs.coerceAtLeast(0L),
        cover = albumId.takeIf { it > 0 }?.let { ALBUM_ART_PREFIX + it },
        // 本地文件没有平台音质概念；留空可让播放失败逻辑不去做无意义的降级重试。
        availableQualities = emptyList(),
        localUri = MEDIA_URI_PREFIX + id,
    )

    private fun String?.clean(): String? =
        this?.trim()?.takeIf { it.isNotEmpty() && it != UNKNOWN_PLACEHOLDER }

    private fun fileNameWithoutExtension(displayName: String?): String? =
        displayName?.trim()?.takeIf { it.isNotEmpty() }?.substringBeforeLast('.')?.trim()?.takeIf { it.isNotEmpty() }
}

/** 与 [LocalSongMapper] 中拼接的地址保持一致，供下载列表删除文件等场景复用。 */
internal fun localMediaUri(id: Long): Uri = Uri.parse("content://media/external/audio/media/$id")
