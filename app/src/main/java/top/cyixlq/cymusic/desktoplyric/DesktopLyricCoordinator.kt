package top.cyixlq.cymusic.desktoplyric

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import top.cyixlq.cymusic.data.repository.PreferenceStringStore
import top.cyixlq.cymusic.data.settings.DesktopLyricStyle
import top.cyixlq.cymusic.data.settings.SettingsStore
import top.cyixlq.cymusic.model.bean.LyricItem
import top.cyixlq.cymusic.playback.PlaybackState
import top.cyixlq.cymusic.desktoplyric.LyricLineLocator
import top.cyixlq.cymusic.utils.LrcParser
import top.cyixlq.cymusic.utils.PlaybackRepository
import top.cyixlq.cymusic.utils.getString

/**
 * 把播放状态同步到桌面歌词悬浮窗（技术方案 13，需求变更 2026-11-03）。
 *
 * 外观由设置页配置，不再支持拖动与锁定。
 * 由播放状态驱动，不新增前台服务（D7）。
 */
class DesktopLyricCoordinator(private val context: Context) {

    private val controller = DesktopLyricController(context)
    private val settings = SettingsStore(PreferenceStringStore)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observeJob: Job? = null
    /** 设置页拖动滑块后临时显示背景的计时任务。 */
    private var previewJob: Job? = null
    private var parsedSongKey: String? = null
    /** 上次解析时使用的歌词原文；歌词可能在切歌后才异步到达，需要据此重新解析。 */
    private var parsedLrc: String? = null
    private var parsedLines: List<LyricItem> = emptyList()

    val isShowing: Boolean get() = controller.isShowing

    fun canDrawOverlays(): Boolean = controller.canDrawOverlays()

    /** 显示并开始同步；未授权时返回 false，调用方负责引导授权。 */
    fun start(): Boolean {
        if (!controller.show(settings.desktopLyricStyle())) return false
        observeJob?.cancel()
        observeJob = scope.launch {
            PlaybackRepository.state.collectLatest { state ->
                val songKey = state.currentPlayInfo?.songKey
                // 切歌与歌词到达是两个事件：切歌时 currentLrc 往往还是空的，
                // 因此只要原文变化就重新解析，不能只比较 songKey。
                if (songKey != parsedSongKey || state.currentLrc != parsedLrc) {
                    parsedSongKey = songKey
                    parsedLrc = state.currentLrc
                    parsedLines = runCatching { LrcParser.parse(state.currentLrc) }.getOrDefault(emptyList())
                }
                controller.setLyric(displayText(state))
            }
        }
        return true
    }

    /**
     * 悬浮窗要显示的文本。
     *
     * 当前歌曲没有歌词时**什么都不显示**（空串），不再用兜底文案占据屏幕顶部——
     * 用户反馈过「没有歌词却一直显示示例文案」。空串的 TextView 高度很小，
     * 视觉上等于不存在。
     */
    private fun displayText(state: PlaybackState): String =
        LyricLineLocator.lineAt(parsedLines, state.position)

    /**
     * 进入设置页：不主动显示背景与示例文案。
     *
     * 歌词仍按播放状态正常显示；背景只在用户拖动滑块时短暂出现。
     */
    fun enterPreview(style: DesktopLyricStyle? = null) {
        style?.let { controller.updateStyle(it) }
    }

    /** 离开设置页：确保背景恢复透明。 */
    fun exitPreview() {
        previewJob?.cancel()
        previewJob = null
        controller.setPreviewBackground(false)
    }

    /**
     * 拖动任意外观滑块时短暂亮一下背景，让用户看到颜色与位置。
     *
     * 用当前歌词颜色的 50% 透明度铺底；松手后 [PREVIEW_BACKGROUND_DURATION_MS] 自动消失。
     * 拖动过程中反复调用会重置计时，不会中途闪掉。
     */
    fun flashPreviewBackground() {
        controller.setPreviewBackground(true)
        previewJob?.cancel()
        previewJob = scope.launch {
            delay(PREVIEW_BACKGROUND_DURATION_MS)
            controller.setPreviewBackground(false)
        }
    }

    /** 设置页修改外观后即时生效。 */
    fun applyStyle(style: DesktopLyricStyle) = controller.updateStyle(style)

    fun stop() {
        observeJob?.cancel()
        observeJob = null
        controller.hide()
    }

    /** 播放位置对应的歌词行；无歌词时返回空串。 */
    internal fun currentLine(positionMs: Long): String =
        LyricLineLocator.lineAt(parsedLines, positionMs)

    companion object {
        /** 委托给共享实现：Android 悬浮窗与桌面歌词必须显示同一句话。 */
        internal fun lineAt(lines: List<LyricItem>, positionMs: Long): String =
            LyricLineLocator.lineAt(lines, positionMs)

        internal fun textOf(item: LyricItem): String = LyricLineLocator.textOf(item)

        /** 拖动滑块后背景保留时长：松手 500ms 后消失。 */
        const val PREVIEW_BACKGROUND_DURATION_MS = 500L


    }
}
