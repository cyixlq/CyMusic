package top.cyixlq.cymusic.desktop.ui

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import top.cyixlq.cymusic.data.repository.PreferenceStringStore

/**
 * 窗口几何的持久化。
 *
 * 为什么要一个 `create()` 而不是 `rememberWindowState()`：
 * `application { }` 的作用域不是 `@Composable`，而 `rememberWindowState` 是，
 * 因此窗口状态必须在进入 `application` 之前就建好。
 *
 * 存到既有的 `PreferenceStringStore`（桌面端背后是
 * `~/.cymusic/preferences.properties`），不另建存储——用户备份时拷一个目录即可。
 */
object WindowStateStore {

    /** 与迁移前一致的默认尺寸，老用户第一次打开不会觉得变样。 */
    private val DEFAULT_SIZE = DpSize(1180.dp, 760.dp)

    /** 下限对齐窗口的 `minimumSize`，防止把窗口拖没了导致下次启动开不出来。 */
    private const val MIN_WIDTH = 880
    private const val MIN_HEIGHT = 560

    private const val KEY_WIDTH = "desktop.window.width"
    private const val KEY_HEIGHT = "desktop.window.height"
    private const val KEY_X = "desktop.window.x"
    private const val KEY_Y = "desktop.window.y"
    private const val KEY_MAXIMIZED = "desktop.window.maximized"

    /** 按上次退出时的样子建窗口状态。 */
    fun create(): WindowState {
        val width = int(KEY_WIDTH, DEFAULT_SIZE.width.value.toInt()).coerceAtLeast(MIN_WIDTH)
        val height = int(KEY_HEIGHT, DEFAULT_SIZE.height.value.toInt()).coerceAtLeast(MIN_HEIGHT)
        val x = PreferenceStringStore.getString(KEY_X)?.toIntOrNull()
        val y = PreferenceStringStore.getString(KEY_Y)?.toIntOrNull()

        return WindowState(
            placement = if (PreferenceStringStore.getString(KEY_MAXIMIZED) == "true") {
                WindowPlacement.Maximized
            } else {
                WindowPlacement.Floating
            },
            isMinimized = false,
            position = if (x != null && y != null) {
                WindowPosition(x.dp, y.dp)
            } else {
                // 没有记录时交给系统居中，不要硬编码 (0,0)。
                WindowPosition.Aligned(Alignment.Center)
            },
            size = DpSize(width.dp, height.dp),
        )
    }

    private fun int(key: String, default: Int) =
        PreferenceStringStore.getString(key)?.toIntOrNull() ?: default

    /**
     * 持续把窗口变化写回偏好。
     *
     * **去抖 400ms**：拖动窗口时位置每帧都在变，逐帧落盘既慢又没必要；
     * 松手后写一次即可。最小化时尺寸/位置不可靠，直接跳过。
     *
     * 在 `Window { }` 内部调用一次。
     */
    @OptIn(FlowPreview::class)
    @androidx.compose.runtime.Composable
    fun persist(state: WindowState) {
        LaunchedEffect(state) {
            snapshotFlow { state.toSnapshot() }
                .distinctUntilChanged()
                .filter { !state.isMinimized }
                .debounce(400)
                .collect { it.save() }
        }
    }
}

private data class WindowSnapshot(
    val width: Int,
    val height: Int,
    val offset: IntOffset?,
    val maximized: Boolean,
) {
    fun save() {
        PreferenceStringStore.putString("desktop.window.width", width.toString())
        PreferenceStringStore.putString("desktop.window.height", height.toString())
        offset?.let { o ->
            PreferenceStringStore.putString("desktop.window.x", o.x.toString())
            PreferenceStringStore.putString("desktop.window.y", o.y.toString())
        }
        PreferenceStringStore.putString("desktop.window.maximized", maximized.toString())
    }
}

private fun WindowState.toSnapshot(): WindowSnapshot {
    val size = size
    val position = position
    return WindowSnapshot(
        width = size.width.value.toInt().coerceAtLeast(880),
        height = size.height.value.toInt().coerceAtLeast(560),
        // 位置不可用时写 null：下次启动继续居中，而不是回到 (0,0)。
        offset = if (position.isSpecified) {
            IntOffset(position.x.value.toInt(), position.y.value.toInt())
        } else {
            null
        },
        maximized = placement == WindowPlacement.Maximized,
    )
}
