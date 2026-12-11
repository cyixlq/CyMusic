package top.cyixlq.cymusic.desktop.update

import java.awt.Desktop
import java.net.URI
import top.cyixlq.cymusic.desktop.DesktopChannel
import top.cyixlq.cymusic.navgation.AppNavPlatformHooks
import top.cyixlq.cymusic.update.UpdateCheckResult
import top.cyixlq.cymusic.update.UpdateChecker
import top.cyixlq.cymusic.utils.CLog

/**
 * 桌面端的导航层切口实现。
 *
 * 与 Android 共用同一份 [UpdateChecker]（同一接口、同一比较逻辑、同一份
 * `version.json`），差别只有两处平台细节：
 *
 * 1. **版本号从哪来**：桌面是纯 JVM、没有 `PackageManager`，用构建期生成的
 *    [DesktopChannel.VERSION_CODE]（见 `desktop/build.gradle.kts`）。
 * 2. **怎么把用户送走**：用 `java.awt.Desktop.browse` 交给系统默认浏览器。
 *
 * [checkUpdate] 恒返回一个结果（不返回 null），与 Android 行为一致：
 * `UpToDate` 由弹框自己忽略。
 */
class DesktopAppNavPlatformHooks : AppNavPlatformHooks {

    override suspend fun checkUpdate(): UpdateCheckResult =
        UpdateChecker.check(DesktopChannel.VERSION_CODE)

    /**
     * 用系统默认浏览器打开链接。
     *
     * 三种失败都要处理，且**不能抛**：
     * - 当前平台不支持 `Desktop.Action.BROWSE`（部分 Linux 无桌面环境）；
     * - 根本没有桌面环境（headless / 远程 shell）——`Desktop.isDesktopSupported()`
     *   本身在部分 JRE 上就会抛 `HeadlessException`；
     * - 浏览器进程启动失败。
     *
     * 返回 `false` 表示「没送走」，调用方据此决定是否提示。
     */
    override fun openUpdateUrl(url: String): Boolean = try {
        if (Desktop.isDesktopSupported() &&
            Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)
        ) {
            Desktop.getDesktop().browse(URI(url))
            true
        } else {
            CLog.w(TAG, "当前桌面环境不支持 BROWSE，无法打开：$url")
            false
        }
    } catch (error: Throwable) {
        CLog.w(TAG, "打开更新链接失败：$url", error)
        false
    }

    private companion object {
        const val TAG = "DesktopUpdate"
    }
}
