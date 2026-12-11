package top.cyixlq.cymusic.update

import android.content.Context
import android.os.Build

// VersionInfo / UpdateChecker.check / evaluate 已下沉到 :shared 的 commonMain
// （同包名，见 shared/.../update/UpdateChecker.kt），两端共用同一份请求与比较逻辑。
// 本文件只保留 Android 特有的「当前版本号从哪来」。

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
