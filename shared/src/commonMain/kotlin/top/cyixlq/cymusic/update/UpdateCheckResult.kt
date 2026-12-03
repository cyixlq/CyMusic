package top.cyixlq.cymusic.update

/**
 * 检查更新的结果。
 *
 * 放在 commonMain 而不是 Android 侧：导航层的更新检查切口
 * （[top.cyixlq.cymusic.navgation.AppNavPlatformHooks]）要跨端实现，
 * 桌面端也得能表达「没有更新」这件事。本类型不含任何平台 API。
 *
 * 包名沿用 `top.cyixlq.cymusic.update`，Android 侧既有 import 无需改动。
 */
sealed interface UpdateCheckResult {
    /** 有可用更新（version.json 的 code 大于当前 versionCode）。 */
    data class UpdateAvailable(
        val version: String,
        val desc: String,
        val url: String,
        val must: Boolean,
    ) : UpdateCheckResult

    /** 已是最新版本。 */
    data object UpToDate : UpdateCheckResult

    /** 请求失败（网络异常 / 响应不符合预期）。 */
    data object CheckFailed : UpdateCheckResult
}
