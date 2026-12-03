package top.cyixlq.cymusic.ui.platform

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import top.cyixlq.cymusic.data.repository.LocalMusicRepository
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.ui.LocalMusicPlatform

/**
 * 本地音乐的 Android 实现：运行时权限 + MediaStore 扫描 + 文件删除。
 */
class AndroidLocalMusicPlatform(context: Context) : LocalMusicPlatform {

    private val app = context.applicationContext
    private val repository = LocalMusicRepository(app)

    private val readPermission: String
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

    override fun hasReadPermission(): Boolean =
        app.checkSelfPermission(readPermission) == PackageManager.PERMISSION_GRANTED

    @Composable
    override fun rememberPermissionRequester(): (onResult: (Boolean) -> Unit) -> Unit {
        // 必须先建 launcher 再返回 lambda：RequestPermission 的注册发生在组合期，
        // 不能在点击回调里临时创建。
        val launcher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { granted -> pendingCallback?.invoke(granted) }
        return { onResult ->
            pendingCallback = onResult
            launcher.launch(readPermission)
        }
    }

    override suspend fun scan(): List<Song> = repository.scan()

    override suspend fun deleteFromDevice(song: Song, deleteFile: Boolean): Boolean =
        repository.deleteFromDevice(song, deleteFile)
}

/**
 * 最近一次权限请求的回调。
 *
 * `rememberLauncherForActivityResult` 的结果回调是组合期注册的，拿不到调用方
 * 当次传入的 lambda，只能用一个可变槽位转交。同一时刻只会有一个权限请求在飞，
 * 因此单个槽位足够。
 */
private var pendingCallback: ((Boolean) -> Unit)? = null
