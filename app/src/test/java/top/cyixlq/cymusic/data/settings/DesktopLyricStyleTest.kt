package top.cyixlq.cymusic.data.settings

import org.junit.Assert.assertEquals
import org.junit.Test
import top.cyixlq.cymusic.data.repository.StringStore

class DesktopLyricStyleTest {

    private class MemoryStore : StringStore {
        val map = mutableMapOf<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) { map[key] = value }
    }

    @Test
    fun defaultsWhenNothingStored() {
        val style = SettingsStore(MemoryStore()).desktopLyricStyle()
        assertEquals(DesktopLyricStyle.DEFAULT_WIDTH_PERCENT, style.widthPercent)
        assertEquals(DesktopLyricStyle.DEFAULT_FONT_SIZE_SP, style.fontSizeSp)
        assertEquals(DesktopLyricStyle.DEFAULT_X_PERCENT, style.xPercent)
        assertEquals(DesktopLyricStyle.DEFAULT_Y_PERCENT, style.yPercent)
        assertEquals(DesktopLyricStyle.DEFAULT_COLOR, style.color)
    }

    @Test
    fun roundTripsAllFields() {
        val store = SettingsStore(MemoryStore())
        val style = DesktopLyricStyle(
            widthPercent = 55,
            fontSizeSp = 24,
            xPercent = 60,
            yPercent = 30,
            color = 0xFF00FF00.toInt(),
        )
        store.putDesktopLyricStyle(style)
        assertEquals(style, store.desktopLyricStyle())
    }

    @Test
    fun clampsOutOfRangeValues() {
        val memory = MemoryStore()
        memory.putString("settings.desktopLyric.widthPercent", "99999")
        memory.putString("settings.desktopLyric.fontSize", "999")
        memory.putString("settings.desktopLyric.xPercent", "-99999")
        memory.putString("settings.desktopLyric.yPercent", "99999")
        val style = SettingsStore(memory).desktopLyricStyle()
        assertEquals(DesktopLyricStyle.MAX_WIDTH_PERCENT, style.widthPercent)
        assertEquals(DesktopLyricStyle.MAX_FONT_SIZE_SP, style.fontSizeSp)
        assertEquals(DesktopLyricStyle.MIN_PERCENT, style.xPercent)
        assertEquals(DesktopLyricStyle.MAX_PERCENT, style.yPercent)
    }

    /** 宽度下限是 10%：再小就完全看不清了。 */
    @Test
    fun widthBelowMinimumIsRaisedToTenPercent() {
        val memory = MemoryStore()
        memory.putString("settings.desktopLyric.widthPercent", "1")
        assertEquals(10, SettingsStore(memory).desktopLyricStyle().widthPercent)
    }

    @Test
    fun invalidStoredValuesFallBackToDefaults() {
        val memory = MemoryStore()
        memory.putString("settings.desktopLyric.widthPercent", "abc")
        memory.putString("settings.desktopLyric.fontSize", "")
        memory.putString("settings.desktopLyric.color", "not-a-color")
        val style = SettingsStore(memory).desktopLyricStyle()
        assertEquals(DesktopLyricStyle.DEFAULT_WIDTH_PERCENT, style.widthPercent)
        assertEquals(DesktopLyricStyle.DEFAULT_FONT_SIZE_SP, style.fontSizeSp)
        assertEquals(DesktopLyricStyle.DEFAULT_COLOR, style.color)
    }

    /**
     * 旧版（dp 绝对值）的 key 不再被读取。
     *
     * 旧值里 width 常见 320、x/y 是几百 dp，若与新版的百分比混读会得到「宽度 320%」，
     * 所以换了 key 名，旧配置直接走默认值。
     */
    @Test
    fun legacyDpKeysAreIgnored() {
        val memory = MemoryStore()
        memory.putString("settings.desktopLyric.width", "320")
        memory.putString("settings.desktopLyric.x", "500")
        memory.putString("settings.desktopLyric.y", "300")

        val style = SettingsStore(memory).desktopLyricStyle()

        assertEquals(DesktopLyricStyle.DEFAULT_WIDTH_PERCENT, style.widthPercent)
        assertEquals(DesktopLyricStyle.DEFAULT_X_PERCENT, style.xPercent)
        assertEquals(DesktopLyricStyle.DEFAULT_Y_PERCENT, style.yPercent)
    }
}
