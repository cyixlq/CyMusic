package top.cyixlq.cymusic.desktop.ui

import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 桌面歌词的**预览背景**开关：设置页拖动滑块时短暂给歌词窗口铺一层深色底。
 *
 * 与 Android 的 `DesktopLyricCoordinator` 语义保持一致：
 * - [enter]：进入二级设置页**不**点亮背景（Android 的 `enterPreview` 只同步样式），
 *   只把序号推进，让任何在途的 [flash] 计时作废；
 * - [exit]：离开时置 false，确保背景恢复透明；
 * - [flash]：拖动任意外观滑块时亮 500ms 后自动熄灭；拖动过程中反复调用会重置计时，
 *   不会中途闪掉。
 *
 * **不要让 [enter] 常驻点亮背景**：设置页只要开关开着，`DisposableEffect` 就会调
 * `enterLyricPreview`，常驻的话一进设置页歌词窗口就一直挂着不透明深色底，
 * 与 Android「背景只在拖动时闪一下」的观感不符。
 *
 * **只驱动预览背景**：不参与窗口显隐（显隐由 `DesktopLyricSettings.enabled` 决定），
 * 也不决定背景颜色（颜色在 `DesktopLyricContent` 里按当前是否预览取两档之一）。
 *
 * 线程安全：状态本身是 `MutableStateFlow`，AWT 事件线程与 Compose 线程都能安全写；
 * [flash] 的自动熄灭用单调递增的令牌判断「我是不是最新一次」，因此无需加锁，
 * 迟到的旧计时器只会空转一次、不会把新一次预览提前熄灭。
 */
object DesktopLyricPreview {

    /** 松手后背景保留时长，与 Android 的 `PREVIEW_BACKGROUND_DURATION_MS` 一致。 */
    private const val PREVIEW_BACKGROUND_DURATION_MS = 500L

    private val _background = MutableStateFlow(false)

    /** true 表示当前应显示预览背景。 */
    val background: StateFlow<Boolean> get() = _background.asStateFlow()

    /**
     * 预览序号：每次 [enter] / [exit] / [flash] 都 +1。
     *
     * 计时协程醒来时只有序号仍是自己发起的那一次才允许熄灭背景——
     * 这比「取消旧 Job」更简单，也避开了 AWT 线程上持锁取消协程的风险。
     */
    private val generation = AtomicLong(0)

    // 计时独立于任何组合作用域：设置页被销毁、窗口重组都不影响这 500ms。
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * 进入设置页：**不**点亮背景，只作废在途的 flash 计时。
     *
     * 与 Android 的 `enterPreview` 对齐——它只更新样式，背景由 `flash` 在拖动时短暂亮起。
     */
    fun enter() {
        generation.incrementAndGet()
        _background.value = false
    }

    /** 离开设置页：恢复透明背景。 */
    fun exit() {
        generation.incrementAndGet()
        _background.value = false
    }

    /** 拖动滑块时短暂亮起背景，500ms 后自动熄灭。 */
    fun flash() {
        val myGeneration = generation.incrementAndGet()
        _background.value = true
        scope.launch {
            delay(PREVIEW_BACKGROUND_DURATION_MS)
            // 期间如果又来了一次 flash / enter / exit，由更新的那次说了算。
            if (generation.get() == myGeneration) _background.value = false
        }
    }
}
