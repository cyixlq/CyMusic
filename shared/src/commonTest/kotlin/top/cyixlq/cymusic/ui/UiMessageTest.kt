package top.cyixlq.cymusic.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.import_done
import top.cyixlq.cymusic.resources.import_playlist_failed
import top.cyixlq.cymusic.ui.res.MessageType

class UiMessageTest {

    @Test
    fun messagesWithDifferentIdsAreDistinct() {
        // 两条相同文案的提示必须是两条，不能被去重成一条
        val a = UiMessage(id = 1L, res = Res.string.import_done, args = listOf(3))
        val b = UiMessage(id = 2L, res = Res.string.import_done, args = listOf(3))
        assertNotEquals(a, b)
    }

    @Test
    fun messageCarriesResourceAndArgs() {
        val m = UiMessage(id = 7L, res = Res.string.import_playlist_failed)
        assertEquals(Res.string.import_playlist_failed, m.res)
        assertEquals(emptyList(), m.args)
        assertEquals(MessageType.NORMAL, m.type)
    }
}
