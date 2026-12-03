package top.cyixlq.cymusic.desktop.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState
import top.cyixlq.cymusic.data.repository.PreferenceStringStore

/**
 * 全屏切换。
 *
 * 交互与桌面应用的通行做法一致：
 * - **F11** 切换全屏（Windows/Linux 的事实标准）
 * - **Esc** 退出全屏（而不是关窗口）
 *
 * 全屏时隐藏标题栏与系统装饰，内容铺满整屏；退出后回到进入前的状态
 * （最大化还是浮动）。这里用一个「进入前的位置」变量记住它，而不是假设
 * 一定是 Floating——用户可能从最大化状态按 F11。
 */
object FullscreenController {

    private const val KEY_LAST_NON_FULLSCREEN = "desktop.window.placement.before.fullscreen"

    /** 当前是否全屏。 */
    fun isFullscreen(state: WindowState): Boolean =
        state.placement == WindowPlacement.Fullscreen

    /** 在「全屏」与「进入全屏前的状态」之间切换。 */
    fun toggle(state: WindowState) {
        state.placement = if (isFullscreen(state)) {
            restorePlacement()
        } else {
            rememberPlacement(state.placement)
            WindowPlacement.Fullscreen
        }
    }

    /** Esc：只退出全屏，不做别的事。返回是否处理了这次按键。 */
    fun exitIfFullscreen(state: WindowState): Boolean {
        if (!isFullscreen(state)) return false
        state.placement = restorePlacement()
        return true
    }

    private fun rememberPlacement(placement: WindowPlacement) {
        // 只记非全屏的状态；否则「全屏 → F11」会记成 Fullscreen，
        // 下次退出时无状态可回。
        if (placement == WindowPlacement.Fullscreen) return
        PreferenceStringStore.putString(KEY_LAST_NON_FULLSCREEN, placement.name)
    }

    private fun restorePlacement(): WindowPlacement =
        parsePlacement(PreferenceStringStore.getString(KEY_LAST_NON_FULLSCREEN))
}

/**
 * 把偏好里存的字符串还原成 [WindowPlacement]。
 *
 * 单独抽出来是为了可测：`WindowState` 依赖 AWT 窗口，在单测里造不出来；
 * 而「存了 Fullscreen 或垃圾字符串时该退到哪一档」正是容易出错的地方。
 */
internal fun parsePlacement(saved: String?): WindowPlacement {
    val parsed = runCatching { WindowPlacement.valueOf(saved ?: "") }.getOrNull()
    // Fullscreen 不是合法的「恢复目标」：拿它当恢复值会让 Esc 退出后立刻又进全屏，
    // 用户会觉得按键失灵。这种情况退回 Floating。
    return if (parsed == null || parsed == WindowPlacement.Fullscreen) {
        WindowPlacement.Floating
    } else {
        parsed
    }
}

/**
 * 处理一次按键；返回 true 表示已消费。
 *
 * 挂在 `Window(onPreviewKeyEvent = ...)` 上——preview 阶段先于焦点链，
 * 因此不管当前焦点在搜索框还是列表上，F11 / Esc 都能生效。
 */
fun handleFullscreenKey(state: WindowState, key: Key, type: KeyEventType): Boolean {
    if (type != KeyEventType.KeyDown) return false
    return when (key) {
        Key.F11 -> {
            FullscreenController.toggle(state)
            true
        }
        Key.Escape -> FullscreenController.exitIfFullscreen(state)
        else -> false
    }
}
