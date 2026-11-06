package top.cyixlq.cymusic.desktoplyric

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import top.cyixlq.cymusic.data.repository.PreferenceStringStore
import top.cyixlq.cymusic.data.settings.DesktopLyricStyle
import top.cyixlq.cymusic.data.settings.SettingsStore
import top.cyixlq.cymusic.model.bean.LyricItem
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
     * - 有当前播放且歌词已就绪：显示正在播放的那一行。
     * - 否则（没有播放、歌词还没到）：显示兜底歌词，让用户在设置里调外观时能看到效果。
     */
    private fun displayText(state: top.cyixlq.cymusic.utils.PlaybackState): String {
        val playing = currentLine(state.position)
        return playing.ifBlank { FALLBACK_LYRIC }
    }

    /** 进入设置页调节外观：打开预览背景，并在没有播放时展示兜底歌词。 */
    fun enterPreview(style: DesktopLyricStyle? = null) {
        style?.let { controller.updateStyle(it) }
        controller.setPreviewBackground(true)
        if (parsedLines.isEmpty()) controller.setLyric(FALLBACK_LYRIC)
    }

    /** 离开设置页：去掉预览背景，恢复透明显示。 */
    fun exitPreview() {
        controller.setPreviewBackground(false)
    }

    /** 设置页修改外观后即时生效。 */
    fun applyStyle(style: DesktopLyricStyle) = controller.updateStyle(style)

    fun stop() {
        observeJob?.cancel()
        observeJob = null
        controller.hide()
    }

    /** 播放位置对应的歌词行；无歌词时返回空串。 */
    internal fun currentLine(positionMs: Long): String = lineAt(parsedLines, positionMs)

    companion object {
        /** 未播放或歌词未就绪时展示的兜底歌词（文案见 `desktop_lyric_preview_text`）。 */
        val FALLBACK_LYRIC: String
            get() = top.cyixlq.cymusic.R.string.desktop_lyric_preview_text.getString()

        /**
         * 在按时间升序的歌词中定位 [positionMs] 所在行。
         *
         * 位置早于首行时返回首行文本（而不是空串），避免刚开播时桌面歌词闪烁。
         */
        internal fun lineAt(lines: List<LyricItem>, positionMs: Long): String {
            if (lines.isEmpty()) return ""
            var current = lines.first()
            for (line in lines) {
                if (line.time <= positionMs) current = line else break
            }
            return textOf(current)
        }

        /** `LyricItem` 是 sealed class，只有 [LyricItem.NormalLyric] 带纯文本内容。 */
        internal fun textOf(item: LyricItem): String = when (item) {
            is LyricItem.NormalLyric -> item.content
            is LyricItem.WordsLyric -> item.words.joinToString("") { it.content }
        }
    }
}
