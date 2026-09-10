package top.cyixlq.cymusic.model.bean

import androidx.annotation.Keep
import kotlinx.serialization.Serializable

@Keep
@Serializable
data class SongInfo(
    val rid: String,
    val name: String,
    val artist: String,
    val pic: String,
    val src: String,
    val downurl: List<String>
) {

    private var downloadItem: MutableList<Pair<String, String>> ? = null

    fun getDownloadItem(): List<Pair<String, String>> {
        if (downloadItem == null) {
            downloadItem = mutableListOf()
            for (url in downurl) {
                val array = url.split("$$")
                downloadItem?.add(array[0] to array[1])
            }
        }
        downloadItem?.let {
            return it
        }
        return emptyList()
    }

}
