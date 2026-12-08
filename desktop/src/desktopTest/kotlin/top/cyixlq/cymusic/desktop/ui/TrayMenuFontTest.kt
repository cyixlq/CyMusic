package top.cyixlq.cymusic.desktop.ui

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.awt.Font
import java.awt.GraphicsEnvironment
import java.awt.image.BufferedImage

/**
 * 托盘菜单中文字体的可显示性守卫。
 *
 * ## 背景
 *
 * 托盘右键菜单曾显示成**方框**。排查过程排除了字体缺失与 java2d 渲染能力：
 *
 * - 系统菜单字体是 `Microsoft YaHei UI`（`canDisplay('文')` 为真）；
 * - 用 java2d 把中文画到 `BufferedImage` 上能正常出字形；
 * - `sun.jnu.encoding` 本来就是 GBK，单独改成 GBK 也无效。
 *
 * 真正的原因是 **`file.encoding`**：JBR 25 在 `UTF-8` 下把 AWT **原生菜单**的
 * 字符串转成 Windows ANSI 时出错。实测对比：
 *
 * | `file.encoding` | AWT 菜单「文件」 |
 * |---|---|
 * | UTF-8 | 方框 |
 * | **GBK** | 正常 |
 *
 * 修复放在构建配置里（`desktop/build.gradle.kts` 的 `jvmArgs += "-Dfile.encoding=GBK"`），
 * 因为换掉菜单实现会连带丢失原生菜单的位置修正与「点空白关闭」行为。
 *
 * ## 这个测试守住什么
 *
 * 1. 构建配置里的 `file.encoding=GBK` **真的生效了**——没有它菜单会退回方框；
 * 2. 该编码下系统菜单字体确实能画出**真字形**而不是豆腐块。
 *
 * 第 2 条的判据不能是「有像素」：豆腐块本身也有像素。用「与缺字形基线的差异」
 * 来判断，详见 [rendersRealGlyphNotTofu]。
 */
class TrayMenuFontTest {

    /**
     * 构建配置里的 `-Dfile.encoding=GBK` 必须生效。
     *
     * 这条断言看起来像在测环境而不是测代码——但它守的正是那条容易在重构中丢掉的
     * 构建配置。若有人「顺手」把 `jvmArgs` 改回 UTF-8 或删掉，这条会红。
     *
     * 注意 `file.encoding` 必须在 **JVM 启动时**设定才影响 AWT 的原生转换，
     * 运行时 `System.setProperty` 改不动（缓存已建立），所以只能这样测。
     */
    @Test
    fun jvmUsesGbkDefaultEncoding() {
        val encoding = System.getProperty("file.encoding")
        assert(encoding.equals("GBK", ignoreCase = true) || encoding.equals("GB18030", ignoreCase = true)) {
            "file.encoding 应为 GBK（AWT 原生菜单中文才能正常显示），实际 $encoding。" +
                "检查 desktop/build.gradle.kts 的 jvmArgs 是否包含 -Dfile.encoding=GBK"
        }
    }

    /**
     * 系统菜单字体能画出**真中文字形**而非豆腐块。
     *
     * 判据是「与缺字形基线的位图不同」，不是「有像素」——豆腐块也有像素。
     * 对比数据（实测）：
     *
     * | 字体 | canDisplay | 与豆腐块相同？ |
     * |---|---|---|
     * | Wingdings（无中文） | false | **相同**（画方框） |
     * | Microsoft YaHei UI | true | 不同 ✅ |
     */
    @Test
    fun systemMenuFontRendersRealGlyphs() {
        assumeTrue("需要图形环境", !GraphicsEnvironment.isHeadless())
        val font = menuFont()

        val tofuBaseline = signatureOf(font, PRIVATE_USE_CODEPOINT)
        val zan = signatureOf(font, '暂'.code)
        val tui = signatureOf(font, '退'.code)

        assert(zan != tofuBaseline) { "「暂」与缺字形基线相同——会被画成豆腐块" }
        assert(tui != tofuBaseline) { "「退」与缺字形基线相同——会被画成豆腐块" }
        assert(zan != tui) { "「暂」与「退」渲染成同一个图形，必然是同一个占位符" }
    }

    /**
     * 菜单字体本身支持中文。
     *
     * 与上一条互补：上一条测「画出来对不对」，这条测「字体报告支持不支持」。
     * 两者都可能单独失效，分开断言能更快定位是哪一环出问题。
     */
    @Test
    fun menuFontDeclaresChineseSupport() {
        assumeTrue("需要图形环境", !GraphicsEnvironment.isHeadless())
        val font = menuFont()
        listOf('暂', '退', '首', '界').forEach { ch ->
            assert(font.canDisplay(ch)) {
                "菜单字体 ${font.name} (${font.family}) 无法显示 '$ch'"
            }
        }
    }

    // ---- 辅助 ----

    /** 系统菜单字体：AWT 原生菜单用的就是它（`MenuItem.font` 默认值）。 */
    private fun menuFont(): Font =
        javax.swing.UIManager.getFont("MenuItem.font")
            ?: Font("Microsoft YaHei UI", Font.PLAIN, 12)

    /**
     * 把单个码点画成二值签名（逐像素 '0'/'1'）。
     *
     * 用签名而不是像素计数：豆腐块与真字形都「有像素」，只有比较形状才能区分。
     */
    private fun signatureOf(font: Font, codePoint: Int): String {
        val width = 60
        val height = 48
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        try {
            g.setRenderingHint(
                java.awt.RenderingHints.KEY_TEXT_ANTIALIASING,
                java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON,
            )
            g.color = java.awt.Color.BLACK
            g.font = font
            g.drawString(String(Character.toChars(codePoint)), 2, 32)
        } finally {
            g.dispose()
        }
        val sb = StringBuilder(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                sb.append(if ((image.getRGB(x, y) ushr 24) != 0) '1' else '0')
            }
        }
        return sb.toString()
    }

    private companion object {
        /**
         * 私用区码点（`U+E000`）：任何字体都不为它提供字形，
         * 因此它渲染出的必然是「缺字形」占位图（豆腐块），作为基线。
         */
        const val PRIVATE_USE_CODEPOINT = 0xE000
    }
}
