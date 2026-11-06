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
        assertEquals(DesktopLyricStyle.DEFAULT_WIDTH_DP, style.widthDp)
        assertEquals(DesktopLyricStyle.DEFAULT_FONT_SIZE_SP, style.fontSizeSp)
        assertEquals(DesktopLyricStyle.DEFAULT_X_DP, style.xDp)
        assertEquals(DesktopLyricStyle.DEFAULT_Y_DP, style.yDp)
        assertEquals(DesktopLyricStyle.DEFAULT_COLOR, style.color)
    }

    @Test
    fun roundTripsAllFields() {
        val store = SettingsStore(MemoryStore())
        val style = DesktopLyricStyle(widthDp = 500, fontSizeSp = 24, xDp = 60, yDp = 300, color = 0xFF00FF00.toInt())
        store.putDesktopLyricStyle(style)
        assertEquals(style, store.desktopLyricStyle())
    }

    @Test
    fun clampsOutOfRangeValues() {
        val memory = MemoryStore()
        memory.putString("settings.desktopLyric.width", "99999")
        memory.putString("settings.desktopLyric.fontSize", "999")
        memory.putString("settings.desktopLyric.x", "-99999")
        memory.putString("settings.desktopLyric.y", "99999")
        val style = SettingsStore(memory).desktopLyricStyle()
        assertEquals(DesktopLyricStyle.MAX_WIDTH_DP, style.widthDp)
        assertEquals(DesktopLyricStyle.MAX_FONT_SIZE_SP, style.fontSizeSp)
        assertEquals(DesktopLyricStyle.MIN_X_DP, style.xDp)
        assertEquals(99999, style.yDp)
    }

    @Test
    fun negativeYIsClampedToMinimum() {
        val memory = MemoryStore()
        memory.putString("settings.desktopLyric.y", "-200")
        assertEquals(DesktopLyricStyle.MIN_Y_DP, SettingsStore(memory).desktopLyricStyle().yDp)
    }

    @Test
    fun invalidStoredValuesFallBackToDefaults() {
        val memory = MemoryStore()
        memory.putString("settings.desktopLyric.width", "abc")
        memory.putString("settings.desktopLyric.fontSize", "")
        memory.putString("settings.desktopLyric.color", "not-a-color")
        val style = SettingsStore(memory).desktopLyricStyle()
        assertEquals(DesktopLyricStyle.DEFAULT_WIDTH_DP, style.widthDp)
        assertEquals(DesktopLyricStyle.DEFAULT_FONT_SIZE_SP, style.fontSizeSp)
        assertEquals(DesktopLyricStyle.DEFAULT_COLOR, style.color)
    }

    @Test
    fun legacyNegativeYFromOlderBuildIsClampedToZero() {
        val memory = MemoryStore()
        memory.putString("settings.desktopLyric.y", "-58")
        assertEquals(0, SettingsStore(memory).desktopLyricStyle().yDp)
    }
}
