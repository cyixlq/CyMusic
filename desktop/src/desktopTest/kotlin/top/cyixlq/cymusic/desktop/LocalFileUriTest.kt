package top.cyixlq.cymusic.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * [toPlayableUri]：本地文件必须给出**三斜杠** `file:///` 形式。
 *
 * 这个测试的价值全在「能失败」：`File.toURI()` 在 Windows 上给的是单斜杠
 * `file:/D:/…`，而 libVLC 靠 `.+://.*` 判断要不要走 `new_location`——
 * 单斜杠不匹配，会落到 `libvlc_media_new_path` 播不出来。
 *
 * 断言方式刻意从「libVLC 真的能播」退到「格式正确 + 单斜杠分支确实不匹配」：
 * 前者需要加载原生库（CI / 无 VLC 的机器上跑不了），而格式错误是**唯一**的
 * 触发条件，钉住它就够了。若有人把实现改回 `File.toURI()`，第一条断言立刻失败。
 */
class LocalFileUriTest {

    /** 用真实的 Windows 绝对路径构造 File，避免平台差异。 */
    private fun windowsFile() = File("D:/Music/CyMusic/示例 歌曲.flac")

    @Test
    fun localPathProducesTripleSlashFileUri() {
        val uri = windowsFile().toPlayableUri()

        assertTrue("必须是 file:/// 形式，实际 $uri", uri.startsWith("file:///"))
        // 三斜杠之外不能再出现「file:/」形式（即 file:// + / 之外的单斜杠）
        assertFalse("不能是单斜杠 file:/ 形式，实际 $uri", uri.matches(Regex("^file:/[^/].*")))
    }

    /** 与 `File.toURI()` 的输出明确不同——这正是该函数存在的理由。 */
    @Test
    fun differsFromPlainFileToUriWhenPlatformProducesSingleSlash() {
        val file = windowsFile()
        val playable = file.toPlayableUri()
        val plain = file.toURI().toString()

        // 在给单斜杠的平台上，两者必须不同；在三斜杠平台（如 Linux）上相同。
        if (plain.startsWith("file:/") && !plain.startsWith("file:///")) {
            assertFalse(
                "平台给出单斜杠时，toPlayableUri 必须修正它（plain=$plain）",
                playable == plain,
            )
        }
        assertTrue("无论如何都要是三斜杠", playable.startsWith("file:///"))
    }

    /**
     * UNC 路径必须给出 `file:////host/...`：既匹配 `.+://.*`（VLC 才当网络地址），
     * 又能被 `File(URI)` 还原（删除文件、读内嵌歌词靠它）。
     *
     * 直接用 `Path.toUri()` 会得到 `file://NAS/...`（authority=NAS），
     * `File(URI)` 会抛「URI has an authority component」。
     */
    @Test
    fun uncPathIsBothPlayableAndRoundTrippable() {
        val file = File("//NAS/Music/song.mp3")
        val uri = file.toPlayableUri()

        assertTrue("UNC 也要满足 .+://.*，实际 $uri", uri.matches(Regex(".+://.*")))
        // authority 为空才能被 File(URI) 还原
        val parsed = runCatching { java.io.File(java.net.URI(uri)) }
        assertTrue("File(URI) 必须能还原，实际 $uri -> $parsed", parsed.isSuccess)
        assertFalse("UNC 不能出现 authority 形式 file://host，实际 $uri", uri.matches(Regex("^file://[^/].*")))
    }

    /**
     * 空格必须被编码；中文原样保留是可接受的。
     *
     * `Path.toUri()` 只对**必须**编码的字符（空格等）做百分号编码，非 ASCII
     * 保持原样——这与 `File.toURI()` 一致，不是本函数要解决的问题。
     * 带 scheme 的 MRL 不会经过 vlcj 的 `NativeUri.encodeUri`（它只处理无 scheme
     * 的路径），但 libVLC 本身接受 UTF-8 的 file URL，空格才是必须编码的那个。
     */
    @Test
    fun spaceIsPercentEncoded() {
        val uri = windowsFile().toPlayableUri()
        assertFalse("空格必须被编码，实际：$uri", uri.contains(" "))
        assertTrue("空格应编码成 %20，实际：$uri", uri.contains("%20"))
        assertEquals("仍应是一个可解析的 file URI", "file", java.net.URI(uri).scheme)
    }
}
