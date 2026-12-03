package top.cyixlq.cymusic.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import top.cyixlq.cymusic.data.settings.DesktopLyricSettings
import top.cyixlq.cymusic.data.settings.DesktopLyricStyle
import top.cyixlq.cymusic.desktoplyric.LyricLineLocator
import top.cyixlq.cymusic.model.bean.LyricItem
import top.cyixlq.cymusic.utils.LrcParser

/**
 * 桌面歌词：一个无边框、置顶、不抢占焦点的独立窗口。
 *
 * 与 Android 的悬浮窗是同一个产品概念，但实现方式完全不同——Android 走
 * `WindowManager` + 悬浮窗权限，桌面直接用第二个 `Window`。窗口属性：
 * - `undecorated`：没有标题栏，只显示一行字
 * - `alwaysOnTop`：盖在其它窗口之上
 * - `transparent`：背景透明，不遮挡底下内容
 * - `focusable = false`：点它不会把焦点从用户正在做的事情上抢走
 *
 * 歌词文本按当前播放进度实时定位，逻辑与 Android 共用 [LyricLineLocator]。
 */
@Composable
fun DesktopLyricWindow(
    state: top.cyixlq.cymusic.playback.PlaybackState,
    visible: Boolean,
    onCloseRequest: () -> Unit,
) {
    if (!visible) return

    val style by DesktopLyricSettings.style.collectAsState()
    val enabled by DesktopLyricSettings.enabled.collectAsState()
    if (!enabled) return

    // 歌词原文变化时重新解析；切歌与歌词到达是两个独立事件，
    // 只比较 songKey 会让刚切歌那一下显示空白（Android 侧踩过这个坑）。
    val lines: List<LyricItem> = remember(state.currentLrc) {
        runCatching { LrcParser.parse(state.currentLrc) }.getOrDefault(emptyList())
    }
    val text = LyricLineLocator.lineAt(lines, state.position)
    // 没有歌词就不显示窗口内容，避免顶部一直挂着一段兜底文字。
    if (text.isBlank()) return

    Window(
        onCloseRequest = onCloseRequest,
        undecorated = true,
        transparent = true,
        alwaysOnTop = true,
        resizable = false,
        focusable = false,
        title = "桌面歌词",
        state = rememberWindowState(
            position = WindowPosition(Alignment.BottomCenter),
            width = style.widthPercent.dp,
            height = 56.dp,
        ),
    ) {
        DesktopLyricContent(text = text, style = style)
    }
}

@Composable
private fun DesktopLyricContent(text: String, style: DesktopLyricStyle) {
    // 颜色在设置里存成一个 ARGB int（与 Android 共用同一份设置）。
    val color = Color(style.color)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.35f))
            .padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = color,
            fontSize = style.fontSizeSp.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleMedium,
        )
    }
}
