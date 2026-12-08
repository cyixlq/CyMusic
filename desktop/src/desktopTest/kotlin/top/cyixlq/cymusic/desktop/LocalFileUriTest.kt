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
     * UNC 路径必须给出 **5 个斜杠** 的 `file://///host/...`。
     *
     * 这是唯一三种消费者都满意、且互相一致的形式：
     * - 匹配 `.+://.*`（VLC 当网络地址处理）；
     * - `File(URI)` 能还原成 `\\host\...`；
     * - libVLC 的 `vlc_uri2path` 也解成 `\\host\...`（4 斜杠会被解成 `\host\...`，
     *   把主机名当相对路径，可能播到同名的本地文件）。
     *
     * 断言「还原路径相等」而不是「能解析」：只判能解析的话，一个丢掉主机名的实现
     * 也会通过。
     */
    @Test
    fun uncPathRoundTripsToTheSameUncPath() {
        val file = File("//NAS/Music/song.mp3")
        val uri = file.toPlayableUri()

        assertTrue("UNC 要满足 .+://.*，实际 $uri", uri.matches(Regex(".+://.*")))
        assertTrue("UNC 必须是 5 斜杠 file://///，实际 $uri", uri.startsWith("file://///"))

        val restored = runCatching { java.io.File(java.net.URI(uri)) }
        assertTrue("File(URI) 必须能还原，实际 $uri -> $restored", restored.isSuccess)
        assertEquals(
            "还原回来的必须还是同一个 UNC 路径（主机名不能被丢掉）",
            file.absolutePath,
            restored.getOrNull()?.absolutePath,
        )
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

    /**
     * **非 ASCII 路径必须百分号编码**——这是「本地歌播放失败」的真正根因。
     *
     * 实测 bundled libVLC 3.0.24：
     * ```
     * file:///D:/Music/太阳之子/I_Do.flac      prepare=true  state=ERROR
     * file:///D:/Music/%E5%A4%AA%E9%98%B3...   prepare=true  state=PLAYING
     * ```
     * `Path.toUri()` 不编码中文，而 vlcj 的 `NativeUri.encodeUri` 只处理无 scheme 的
     * 路径——`file:` 开头直接放行。所以必须在生成时就编码好。
     */
    @Test
    fun nonAsciiPathIsPercentEncoded() {
        val uri = File("D:/Music/周杰伦/太阳之子/I_Do-周杰伦.flac").toPlayableUri()

        assertFalse("中文必须被编码，实际 $uri", uri.any { it.code > 127 })
        assertTrue("应含 UTF-8 百分号编码，实际 $uri", uri.contains("%E5%91%A8%E6%9D%B0%E4%BC%A6"))
        // 编码后仍要能被 File(URI) 还原（删除文件、读内嵌歌词依赖它）。
        val restored = runCatching { java.io.File(java.net.URI(uri)) }
        assertTrue("File(URI) 必须能还原，实际 $restored", restored.isSuccess)
        assertEquals(
            "还原回来必须是原路径",
            File("D:/Music/周杰伦/太阳之子/I_Do-周杰伦.flac").absolutePath,
            restored.getOrNull()?.absolutePath,
        )
    }

    /** 驱动器冒号不能被编码成 %3A，否则 File(URI) 认不出盘符。 */
    @Test
    fun driveLetterColonIsPreserved() {
        val uri = File("D:/Music/plain.mp3").toPlayableUri()
        assertTrue("盘符冒号应保留，实际 $uri", uri.contains("/D:/"))
        assertFalse("盘符冒号不应被编码，实际 $uri", uri.contains("%3A"))
    }

    /** 空格编成 %20 而不是 +（URLEncoder 的默认输出）。 */
    @Test
    fun spaceUsesPercentTwentyNotPlus() {
        val uri = File("D:/Music/a b.mp3").toPlayableUri()
        assertTrue("空格应为 %20，实际 $uri", uri.contains("%20"))
        assertFalse("不能出现 +，实际 $uri", uri.contains("+"))
    }

    /**
     * 数据库里的**旧记录**（修复前扫描写入的未编码中文）必须能被规范化成可播形式。
     *
     * 这是漏掉的一环：`localUri` 是扫描时写进库的，改 `toPlayableUri()` 只影响
     * 新扫描的数据。用户不重新扫描，旧记录就永远播不出来。
     */
    @Test
    fun legacyUnencodedUriIsNormalized() {
        val legacy = "file:///D:/Users/a/Music/周杰伦/Mojito-周杰伦-226544163.flac"

        val normalized = legacy.normalizeLocalFileUri()

        assertFalse("旧记录里的中文必须被编码，实际 $normalized", normalized.any { it.code > 127 })
        assertTrue("必须是三斜杠 file:///", normalized.startsWith("file:///"))
        assertEquals(
            "应等于直接对同一文件调用 toPlayableUri",
            File("D:/Users/a/Music/周杰伦/Mojito-周杰伦-226544163.flac").toPlayableUri(),
            normalized,
        )
    }

    /** 非 file: 的地址不能被动：http 与 cymusic 必须原样返回。 */
    @Test
    fun nonFileUrisAreReturnedUnchanged() {
        val http = "https://cdn.example.com/a%20b.flac"
        val cy = "cymusic://kw/1?q=320k"

        assertEquals("HTTP 地址不应被改写", http, http.normalizeLocalFileUri())
        assertEquals("cymusic 地址不应被改写", cy, cy.normalizeLocalFileUri())
    }

    /** 已经是正确形式的地址经过规范化应保持不变（幂等）。 */
    @Test
    fun normalizationIsIdempotent() {
        val once = File("D:/Music/示例 歌曲.flac").toPlayableUri()
        assertEquals("规范化必须幂等", once, once.normalizeLocalFileUri())
    }
}
