package top.cyixlq.cymusic.desktop

import java.io.File

/**
 * 本地文件 → 可以交给 libVLC 的 `file://` URI。
 *
 * **不要用 `File.toURI()`**：Windows 上它给出的是单斜杠形式 `file:/D:/a.mp3`。
 * 而 vlcj（4.12.1）判断「这是一个 location 还是本地路径」用的是
 * `MediaResourceLocator.MRL_LOCATION_PATTERN = ".+://.*"`——单斜杠不匹配，
 * 于是落到 `libvlc_media_new_path("file:/D:/a.mp3")`，libVLC 把 `file:` 当成
 * 相对路径的一部分，报错播不出来。三斜杠 `file:///D:/a.mp3` 才匹配、走
 * `libvlc_media_new_location`，正常。
 *
 * 注意这与「空地址」是同一个坑的两面：两者都会落到 `new_path`。空串时 libVLC
 * 把当前工作目录当媒体播放（见 `VlcPlayerEngine.playCurrent` 的长注释），
 * 单斜杠时则解析失败。
 *
 * `Path.toUri()` 在 Windows 上给出 `file:///D:/...`，是我们要的形式。
 *
 * @param file 本地文件（存在与否都行，这里只做路径格式化）
 */
fun File.toPlayableUri(): String = toPath().toUri().toString()
