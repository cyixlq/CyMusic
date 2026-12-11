package top.cyixlq.cymusic.update

import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import top.cyixlq.cymusic.navgation.AppNavPlatformHooks

/**
 * Android 侧的导航层切口实现。
 *
 * 两件事都回到本包原有的实现上：版本号来自 `PackageManager`，
 * 跳转靠裸 `Intent`（QQ 的 intent-filter 无 action 标签，只能匹配 null action）。
 *
 * [checkUpdate] 恒返回一个结果（不返回 null）：Android 端始终具备检查更新的条件，
 * `UpToDate` 由弹框自己忽略，这与改造前的行为逐字一致。
 */
class AndroidAppNavPlatformHooks(private val context: Context) : AppNavPlatformHooks {

    override suspend fun checkUpdate(): UpdateCheckResult =
        UpdateChecker.check(currentVersionCode(context))

    /**
     * 跳转到更新链接（QQ 群 / 下载页）。
     *
     * 对标 toUpdate：只设 data 不设 action；未安装手 Q 或版本不支持时
     * `startActivity` 抛异常，这里吞掉返回 false，不崩溃。
     */
    override fun openUpdateUrl(url: String): Boolean = try {
        context.startActivity(Intent(Intent.ACTION_VIEW).apply { data = url.toUri() })
        true
    } catch (_: Exception) {
        // 未安装手 Q 或安装的版本不支持
        false
    }
}
