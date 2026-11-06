package top.cyixlq.cymusic

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener

/**
 * 按 URI 分流：本地文件（`content://`、`file://`）直接读取，不进入播放缓存链；其余走远端数据源。
 * 已下载的歌曲本身就在本地，再写入播放缓存只会重复占用空间。
 */
@UnstableApi
internal class LocalAwareDataSource(
    private val local: DataSource,
    private val remote: DataSource,
) : DataSource {

    private var active: DataSource? = null

    override fun addTransferListener(transferListener: TransferListener) {
        local.addTransferListener(transferListener)
        remote.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val source = if (isLocal(dataSpec.uri)) local else remote
        active = source
        return source.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        active?.read(buffer, offset, length) ?: throw IllegalStateException("read before open")

    override fun getUri(): Uri? = active?.uri

    override fun getResponseHeaders(): Map<String, List<String>> = active?.responseHeaders.orEmpty()

    override fun close() {
        active?.close()
        active = null
    }

    private fun isLocal(uri: Uri): Boolean = uri.scheme == "content" || uri.scheme == "file"
}
