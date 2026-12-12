package top.cyixlq.cymusic.update

import com.google.gson.annotations.SerializedName
import top.cyixlq.cymusic.platform.PlatformHttp
import top.cyixlq.cymusic.utils.CLog

/** version.json 的字段结构。各端共用同一份服务端数据。 */
data class VersionInfo(
    @SerializedName("code") val code: Int,
    @SerializedName("version") val version: String,
    @SerializedName("desc") val desc: String,
    @SerializedName("url") val url: String,
    @SerializedName("must") val must: Boolean,
)

/**
 * 检查更新的**唯一实现**，Android 与桌面共用。
 *
 * 两端只有两件事不同，且都在平台侧：
 * - 当前版本号从哪来（Android 是 `PackageManager`，桌面是构建时写死的常量）；
 * - 拿到 url 后怎么把用户送走（Android 是 `Intent`，桌面是 `java.awt.Desktop`）。
 *
 * 因此「请求哪个地址、怎么比版本、失败算什么结果」全部收在这里，
 * 平台切口（`AppNavPlatformHooks`）只负责适配上面那两点。
 */
object UpdateChecker {

    private const val TAG = "UpdateCheck"

    /** 版本清单地址。两端共用。 */
    const val VERSION_URL = "https://www.cyixlq.top/StaticWeb/cymusic/version.json"

    private val http = PlatformHttp()

    /**
     * 请求版本清单并与 [currentVersionCode] 比较。
     *
     * 网络异常 / 响应不符合预期 → [UpdateCheckResult.CheckFailed]（**不抛异常**）；
     * 服务端 code 更大 → [UpdateCheckResult.UpdateAvailable]；否则 [UpdateCheckResult.UpToDate]。
     */
    suspend fun check(currentVersionCode: Int): UpdateCheckResult = try {
        val info = http.getJson(VERSION_URL, VersionInfo::class.java)
        evaluate(info, currentVersionCode).also {
            CLog.d(TAG, "检查更新完成：$it（当前 versionCode=$currentVersionCode）")
        }
    } catch (e: Exception) {
        // 检查更新失败不该阻止用户使用应用，统一退化为 CheckFailed 由界面处理。
        // 必须留日志：这里曾静默吞掉异常，「每次启动都失败」时完全无从定位。
        CLog.w(TAG, "检查更新失败：$VERSION_URL", e)
        UpdateCheckResult.CheckFailed
    }

    /**
     * 纯比较逻辑（不依赖网络，便于单测）：
     * code 大于当前版本 → [UpdateCheckResult.UpdateAvailable]，否则 [UpdateCheckResult.UpToDate]。
     */
    internal fun evaluate(info: VersionInfo, currentVersionCode: Int): UpdateCheckResult =
        if (info.code > currentVersionCode) {
            UpdateCheckResult.UpdateAvailable(
                version = info.version,
                desc = info.desc,
                url = info.url,
                must = info.must,
            )
        } else {
            UpdateCheckResult.UpToDate
        }
}
