package top.cyixlq.cymusic.desktop

import java.io.File

/**
 * 本地文件 → 可以交给 libVLC / Coil 的 `file://` URI。
 *
 * **不要直接用 `File.toURI()`**：在 Windows 上它给出的是**单斜杠** `file:/D:/a.mp3`。
 * 这条地址有两处会坏：
 * - vlcj（4.12.1）用 `MediaResourceLocator.MRL_LOCATION_PATTERN = ".+://.*"` 判断
 *   这是不是网络地址，单斜杠不匹配 → 落到 `libvlc_media_new_path("file:/D:/a.mp3")`，
 *   libVLC 把 `file:` 当成相对路径的一部分，播不出来；
 * - Coil 解析 `file:/D:/…` 时会把 scheme 认成 `file:/D`，`isFileUri()` 为 false，
 *   封面静默加载失败。
 *
 * 三斜杠 `file:///D:/a.mp3` 两者都正常。
 *
 * 更早还修过「空地址」：空串同样落到 `new_path`，libVLC 会把当前工作目录当媒体
 * 播放（见 `VlcPlayerEngine.playCurrent` 的长注释）。单斜杠是同一个兜底函数的
 * 另一种触发方式。
 *
 * **UNC 路径要特殊处理**：`Path.toUri()` 把共享名放进 URI 的 authority
 * （`file://NAS/Music/x`），这样的 URI 喂给 `File(URI)` 会抛
 * 「URI has an authority component」——删除文件、读内嵌歌词都靠 `File(URI)` 还原路径。
 * `File.toURI()` 对 UNC 恰好给出 `file:////NAS/Music/x`（authority 为空、能被
 * `File(URI)` 解析，同时也匹配 `.+://.*`），所以 UNC 走它。
 *
 * @param file 本地文件（存在与否都行，这里只做路径格式化）
 */
fun File.toPlayableUri(): String {
    val path = absolutePath
    val isUnc = path.startsWith("\\\\") || path.startsWith("//")
    return if (isUnc) toURI().toString() else toPath().toUri().toString()
}
