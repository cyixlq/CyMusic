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
 * 注意这不止 Windows：Unix 上 `File.toURI()` 同样给 `file:/home/...`，一样落到
 * `new_path`。三斜杠 `file:///D:/a.mp3` 两端都正常。
 *
 * 更早还修过「空地址」：空串同样落到 `new_path`，libVLC 会把当前工作目录当媒体
 * 播放（见 `VlcPlayerEngine.playCurrent` 的长注释）。单斜杠是同一个兜底函数的
 * 另一种触发方式。
 *
 * **UNC 路径要用 5 个斜杠**，这是唯一同时满足三个条件的写法：
 * - `File(URI)` 能还原（删除文件、读内嵌歌词都靠它）；
 * - 匹配 `.+://.*`（vlcj 才会走 `libvlc_media_new_location`）；
 * - **libVLC 的 `vlc_uri2path` 解出来的路径与 `File(URI)` 一致**。
 *
 * 实测（直接调 bundled libVLC 3.0.24 的 `vlc_uri2path`，目标 `\\NAS\Music\song.mp3`）：
 *
 * ```
 * file:////NAS/Music/song.mp3   File=\\NAS\Music\song.mp3   vlc=\NAS\Music\song.mp3   主机名被当成相对路径（错）
 * file://///NAS/Music/song.mp3  File=\\NAS\Music\song.mp3   vlc=\\NAS\Music\song.mp3  正确
 * file://NAS/Music/song.mp3     File 抛异常                  vlc=\\NAS\Music\song.mp3  删除/歌词失效
 * ```
 *
 * `Path.toUri()` 给 2 斜杠（authority 形式），`File.toURI()` 给 4 斜杠——两者都不满足，
 * 因此 UNC 这里手工补成 5 斜杠。
 *
 * @param file 本地文件（存在与否都行，这里只做路径格式化）
 */
fun File.toPlayableUri(): String {
    val path = absolutePath
    val isUnc = path.startsWith("\\\\") || path.startsWith("//")
    // 非 UNC：Path.toUri() 给出 file:///D:/...（三斜杠）。
    val uri = toPath().toUri().toString()
    if (!isUnc) return uri
    // UNC：Path.toUri() 给出 file://NAS/...（authority=NAS）。把 scheme 后面统一补到
    // 5 个斜杠，得到 file://///NAS/...：authority 为空（File(URI) 能还原），
    // 且 libVLC 的 vlc_uri2path 解出 \\NAS\... 与 File(URI) 一致。
    return "file:" + "///" + uri.removePrefix("file:")
}
