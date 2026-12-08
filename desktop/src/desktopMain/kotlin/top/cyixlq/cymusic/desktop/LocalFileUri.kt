package top.cyixlq.cymusic.desktop

import java.io.File
import java.net.URI
import java.net.URLEncoder

/**
 * 本地文件 → 可以交给 libVLC / Coil 的 `file://` URI。
 *
 * 三个坑叠在一起，缺一个都播不出来（都用 bundled libVLC 3.0.24 实测过）：
 *
 * **1. 单斜杠**。`File.toURI()` 在 Windows 上给 `file:/D:/a.mp3`。vlcj 用
 * `MediaResourceLocator.MRL_LOCATION_PATTERN = ".+://.*"` 判断这是不是网络地址，
 * 单斜杠不匹配 → 落到 `libvlc_media_new_path("file:/D:/a.mp3")`，播不出来。
 * Coil 也会把 scheme 认成 `file:/D`，封面静默加载失败。Unix 上同样给单斜杠。
 *
 * **2. 非 ASCII 必须百分号编码**。`Path.toUri()` 只编码空格这类「必须」编码的字符，
 * **中文原样保留**；而 vlcj 的 `NativeUri.encodeUri` 只处理「无 scheme」的路径——
 * `file:` 开头会让它直接放行。中文路径进 `libvlc_media_new_location` 就失败：
 *
 * ```
 * file:///D:/Music/太阳之子/I_Do.flac        prepare=true  state=ERROR
 * file:///D:/Music/%E5%A4%AA%E9%98%B3...    prepare=true  state=PLAYING
 * ```
 *
 * 这一条最隐蔽：文件存在、路径正确、日志看着也对，只有真正交给 libVLC 才失败。
 *
 * **3. UNC 要 5 个斜杠**。`Path.toUri()` 与 `File.toURI()` 分别给 2 / 4 个斜杠，
 * 而 libVLC 的 `vlc_uri2path` 对 4 斜杠会丢主机名（`\NAS\...`），可能播到同名本地文件。
 * 只有 5 个斜杠同时满足「`File(URI)` 能还原」「匹配 `.+://.*`」「libVLC 解码一致」。
 *
 * 更早还修过「空地址」：空串同样落到 `new_path`，libVLC 会把当前工作目录当媒体
 * 播放（见 `VlcPlayerEngine.playCurrent` 的长注释）。
 *
 * @param file 本地文件（存在与否都行，这里只做路径格式化）
 */
fun File.toPlayableUri(): String {
    // 用 `canonicalPath` 而不是 `absolutePath`：
    //
    // Windows 上 `absolutePath` 可能保留 **8.3 短名**（例如
    // `C:\Users\721567~1.VIV\AppData\...`，真实目录是 `72156747.VIVO`）。
    // 短名在某些路径（尤其是用户目录下的深层路径）上解析不可靠，交给 MPV 会
    // 直接 `mpv_error=-17 (LOADING_FAILED)`——实测复现过，文件明明存在却打不开。
    //
    // `canonicalPath` 会解析掉 `.`/`..` 与短名，拿到真实路径。失败时回退到
    // `absolutePath`：格式化路径本身不该因为 canonicalize 抛异常而失败。
    val path = runCatching { canonicalPath }.getOrElse { absolutePath }
    val isUnc = path.startsWith("\\\\") || path.startsWith("//")
    // 统一成正斜杠后再逐段编码。驱动器冒号（`D:`）是 URI 里合法的，
    // 所以整段编码后要还原 `%3A`，否则 `file:///D%3A/...` 反解不回来。
    val normalized = path.replace('\\', '/')
    val encoded = normalized.split('/').joinToString("/") { segment ->
        if (segment.isEmpty()) segment
        else URLEncoder.encode(segment, "UTF-8")
            .replace("+", "%20")   // URLEncoder 把空格编成 +，URI 里必须是 %20
            .replace("%3A", ":")   // 驱动器冒号保留
    }
    return if (isUnc) {
        // file://///NAS/...（scheme 后 5 个斜杠）：authority 为空，File(URI) 能还原，
        // libVLC 也解得出 \\NAS\...
        "file:" + "////" + encoded
    } else {
        // 归一化后 `absolutePath` 以 `D:` 开头（Windows）或 `/` 开头（Unix），
        // 统一补成 `file:///` + 去开头的路径，得到三斜杠形式。
        "file:///" + encoded.trimStart('/')
    }
}

/**
 * 把任意来源的 `file:` URI 规范化成 libVLC 能播的形式。
 *
 * 为什么播放时还要再来一次：`localUri` 是**扫描或下载时写进数据库**的。
 * 修复之前写进去的旧记录仍是未编码的中文路径，用户不重新扫描就一直播不出来。
 * 与其要求用户清数据重扫，不如在交给 libVLC 之前统一规范化一遍——
 * 这条路径覆盖数据库旧值、快照恢复、以及将来任何新的写入方。
 *
 * 非 `file:` 的地址原样返回（`http(s)://`、`cymusic://` 等不该被碰）。
 * 解析失败也原样返回：宁可让上层按原地址失败，也不要因为格式化把可用地址弄坏。
 */
fun String.normalizeLocalFileUri(): String {
    if (!startsWith("file:", ignoreCase = true)) return this
    val file = runCatching { File(URI(this)) }.getOrNull() ?: return this
    return file.toPlayableUri()
}
