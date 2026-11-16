package top.cyixlq.cymusic.update

import android.content.Context
import android.os.Build
import com.google.gson.annotations.SerializedName
import top.cyixlq.cymusic.platform.PlatformHttp

/** version.json 的字段结构。 */
data class VersionInfo(
    @SerializedName("code") val code: Int,
    @SerializedName("version") val version: String,
    @SerializedName("desc") val desc: String,
    @SerializedName("url") val url: String,
    @SerializedName("must") val must: Boolean,
)

/** 检查更新的结果。 */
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

object UpdateChecker {

    private const val VERSION_URL = "https://www.cyixlq.top/StaticWeb/cymusic/version.json"

    /** 请求失败时「加群查看」用的固定 QQ 群链接。 */
    const val FALLBACK_GROUP_URL =
        "mqqopensdkapi://bizAgent/qm/qr?url=http%3A%2F%2Fqm.qq.com%2Fcgi-bin%2Fqm%2Fqr%3Ffrom%3Dapp%26p%3Dandroid%26jump_from%3Dwebapi%26k%3D2H-z3dLpYuUVv8JoNR4XISbyjRcbZTlw"

    private val http = PlatformHttp()

    /**
     * 检查更新：请求 version.json，比较 code 与当前 [currentVersionCode]。
     *
     * code 大于当前版本 → [UpdateCheckResult.UpdateAvailable]；
     * 否则 → [UpdateCheckResult.UpToDate]；
     * 请求失败 → [UpdateCheckResult.CheckFailed]。
     */
    suspend fun check(currentVersionCode: Int): UpdateCheckResult = try {
        val info = http.getJson(VERSION_URL, VersionInfo::class.java)
        evaluate(info, currentVersionCode)
    } catch (e: Exception) {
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

    /** 当前应用的 versionCode（API 28+ 用 longVersionCode，避免 deprecation）。 */
    fun currentVersionCode(context: Context): Int = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode.toInt()
        } else {
            @Suppress("DEPRECATION")
            info.versionCode
        }
    }.getOrDefault(0)
}
