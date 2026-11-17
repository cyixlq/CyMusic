package top.cyixlq.cymusic

/**
 * 渠道能力配置（Std / Pro）。
 *
 * 两个渠道是同一应用的两种能力档位，共用 applicationId、互相覆盖安装、数据共享。
 * 差异由 `BuildConfig.DOWNLOADS_ENABLED` 驱动：
 *
 * - **Pro**：完整功能，含下载 / 批量下载 / 下载列表。
 * - **Std**：隐藏所有下载相关入口（歌曲菜单的「下载」、批量页的「下载」、
 *   播放页的下载按钮、我的页「本地」入口里的「下载」页签、设置页的批量下载音质）。
 *
 * 业务侧统一读这里，不要在 UI 里直接判断 flavor 名——加渠道时只改 build.gradle.kts。
 */
object ChannelConfig {

    /** 当前渠道是否开放下载能力。Std=false，Pro=true。 */
    val downloadsEnabled: Boolean = BuildConfig.DOWNLOADS_ENABLED
}
