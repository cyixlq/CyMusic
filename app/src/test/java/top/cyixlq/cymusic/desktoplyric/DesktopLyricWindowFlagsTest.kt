package top.cyixlq.cymusic.desktoplyric

import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 状态栏歌词悬浮窗的窗口标志。
 *
 * 回归：歌词条是一块横跨屏幕的浮层，如果它接收触摸，会把下方应用内同一条横向区域的
 * 点击全部吃掉（底栏、播放条都点不动）。它必须是一个「只看不摸」的窗口。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DesktopLyricWindowFlagsTest {

    private val flags = DesktopLyricController(ApplicationProvider.getApplicationContext()).windowFlags()

    /** 触摸必须穿透到下方应用，否则会挡住应用内控件。 */
    @Test
    fun windowDoesNotReceiveTouch() {
        assertEquals(
            "缺少 FLAG_NOT_TOUCHABLE 时歌词条会吃掉它覆盖区域的点击",
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
        )
    }

    /** 不参与焦点：不会抢输入法，也不会拿到按键。 */
    @Test
    fun windowIsNotFocusable() {
        assertEquals(
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
        )
    }

    /**
     * 布局相关的标志必须保留：去掉它们歌词就贴不到状态栏与屏幕边缘，
     * 垂直/水平 0%–100% 的百分比定位会失真。
     */
    @Test
    fun layoutFlagsAreKept() {
        assertEquals(
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            flags and WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        )
        assertEquals(
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            flags and WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        )
    }
}
