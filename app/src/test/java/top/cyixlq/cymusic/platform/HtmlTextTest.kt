package top.cyixlq.cymusic.platform

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 平台文本的 HTML 实体解码。
 *
 * QQ 音乐歌单搜索结果出现过 `Jay&#32;Chou`、`Roc&#32;Nation`、`Jay&#45;Z`
 * 这类未解码的实体直接显示在界面上，这里锁定对应规则。
 */
class HtmlTextTest {

    @Test
    fun decodesDecimalEntityToSpace() {
        assertEquals("Jay Chou", HtmlText.decode("Jay&#32;Chou"))
    }

    @Test
    fun decodesDecimalEntityToHyphen() {
        assertEquals("Jay-Z", HtmlText.decode("Jay&#45;Z"))
    }

    @Test
    fun decodesHexEntity() {
        assertEquals("A B", HtmlText.decode("A&#x20;B"))
    }

    @Test
    fun decodesNamedEntities() {
        assertEquals("a & b", HtmlText.decode("a &amp; b"))
        assertEquals("<tag>", HtmlText.decode("&lt;tag&gt;"))
        assertEquals("\"x\"", HtmlText.decode("&quot;x&quot;"))
    }

    @Test
    fun keepsUnknownEntityAsIs() {
        assertEquals("&foobar;", HtmlText.decode("&foobar;"))
    }

    @Test
    fun handlesNullOrEmpty() {
        assertEquals("", HtmlText.decode(null))
        assertEquals("", HtmlText.decode(""))
    }

    @Test
    fun leavesPlainTextUntouched() {
        assertEquals("周杰伦 LIVE 精选", HtmlText.decode("周杰伦 LIVE 精选"))
    }
}
