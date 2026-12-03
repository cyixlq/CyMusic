package top.cyixlq.cymusic.navgation

import top.cyixlq.cymusic.update.UpdateCheckResult

/**
 * 导航层的平台切口。
 *
 * `AppNav` 里只有两件事是平台专属的，其余全是 Compose + Navigation3：
 * 1. **检查更新** —— Android 读 `PackageManager` 拿 versionCode 再请求 version.json；
 *    桌面端没有「应用商店版本」这个概念。
 * 2. **打开更新链接** —— Android 用 `Intent` 交给手 Q / 浏览器；桌面端是 `Desktop.browse`。
 *
 * 抽成接口后，`AppNav` 本身可以留在 `:app`（它还引用了尚未迁移的 Screen，
 * 见 Task 3 报告里对 AppNav 归属的裁决），而这两件事已经可以两端各自实现，
 * 为 Task 7 桌面接入铺路。
 *
 * **实现方约定**：
 * - [checkUpdate] 不应抛异常。网络失败要返回 [UpdateCheckResult.CheckFailed]，
 *   而不是让启动路径崩掉——检查更新失败不该阻止用户用应用。
 * - [openUpdateUrl] 返回 `false` 表示「没打开」，而不是「打开失败要重试」。
 *   调用方据此决定是否提示，不需要自己 try/catch。
 */
interface AppNavPlatformHooks {

    /**
     * 启动时检查更新。
     *
     * @return 需要提示用户的结果；返回 `null` 表示这次不提示（已是最新、或该端不支持检查更新）。
     */
    suspend fun checkUpdate(): UpdateCheckResult?

    /**
     * 跳转到更新链接（QQ 群 / 下载页）。
     *
     * @return 是否成功把用户送走。`false` 表示没有可用的处理者（如未安装手 Q）。
     */
    fun openUpdateUrl(url: String): Boolean
}

/** 什么也不做的实现：不检查更新、不打开链接。桌面端在接入自己的更新机制前用它。 */
object NoOpAppNavPlatformHooks : AppNavPlatformHooks {
    override suspend fun checkUpdate(): UpdateCheckResult? = null
    override fun openUpdateUrl(url: String): Boolean = false
}
