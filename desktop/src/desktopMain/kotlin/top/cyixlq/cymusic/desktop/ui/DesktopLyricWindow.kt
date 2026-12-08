package top.cyixlq.cymusic.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import java.awt.GraphicsEnvironment
import kotlinx.coroutines.delay
import top.cyixlq.cymusic.data.settings.DesktopLyricSettings
import top.cyixlq.cymusic.data.settings.DesktopLyricStyle
import top.cyixlq.cymusic.desktoplyric.LyricLineLocator
import top.cyixlq.cymusic.model.bean.LyricItem
import top.cyixlq.cymusic.utils.LrcParser
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.desktop_lyric_window_title

/** 拿不到显示器信息时的兜底屏幕尺寸（px）。常见 1080p，至少不会算出 0 宽。 */
private val FALLBACK_SCREEN_PX = IntSize(1920, 1080)

/** 轮询显示器尺寸的间隔：显示器插拔 / 改缩放都不是高频事件，一秒一次足够。 */
private const val SCREEN_POLL_INTERVAL_MS = 1000L

/** marquee 每滚完一圈停顿多久：要够读完整句，又不至于让人以为卡住了。 */
private const val MARQUEE_REPEAT_DELAY_MS = 2_500

/** 首次出现时的启动延迟：切歌瞬间文字刚换，立刻滚动会让人看不清开头。 */
private const val MARQUEE_INITIAL_DELAY_MS = 1_200

/** 滚动速度：每秒平移「字号 × 该系数」dp。18sp 时约 30dp/s，读起来不吃力。 */
private const val MARQUEE_SPEED_FACTOR = 1.6f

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
 *
 * 尺寸与位置由设置里的**百分比**决定，每次样式、屏幕或密度变化都重算并写回
 * `WindowState`（`rememberWindowState` 只在首次组合时读初值，之后必须写回才会动）。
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

    val density = LocalDensity.current
    val screenPx = rememberPrimaryScreenPx()
    // 换算在组合里先算一次，让窗口**第一次出现**就落在正确尺寸/位置，
    // 避免「先闪一下默认大小再跳过去」。纯函数、开销可忽略。
    val placement = remember(style, screenPx, density) {
        lyricWindowPlacement(
            style = style,
            screenWidthPx = screenPx.width,
            screenHeightPx = screenPx.height,
            density = density.density,
            fontScale = density.fontScale,
        )
    }
    // 初值直接用算好的绝对坐标；`rememberWindowState` 只在首次组合时读它。
    val windowState = rememberWindowState(
        position = WindowPosition(placement.x, placement.y),
        size = DpSize(placement.width, placement.height),
    )

    // 之后的每次变化（拖滑块、换显示器、改缩放）都写回 WindowState。
    // density 也在 key 里：把窗口拖到另一台不同缩放的显示器后会重算，不会整体偏移。
    LaunchedEffect(placement) {
        // 尺寸与位置都通过 size / position 写回（1.13 起 width/height 已并入 DpSize）。
        windowState.size = DpSize(placement.width, placement.height)
        // 必须用绝对坐标：`WindowPosition(Alignment.*)` 会让对齐方式覆盖算出的位置。
        windowState.position = WindowPosition(placement.x, placement.y)
    }

    Window(
        onCloseRequest = onCloseRequest,
        undecorated = true,
        transparent = true,
        alwaysOnTop = true,
        resizable = false,
        focusable = false,
        title = stringResource(Res.string.desktop_lyric_window_title),
        state = windowState,
    ) {
        // 点击穿透。
        //
        // `focusable = false` 只保证「不抢焦点」，**不保证点击漏到下层窗口**：
        // 窗口本身仍然参与鼠标命中测试，于是歌词覆盖的那一块区域点不动下面的界面。
        // 真正的穿透要在 Win32 上给原生窗口加 `WS_EX_TRANSPARENT`（见 [ClickThrough]）。
        //
        // 放在 `Window` 内容里而不是外面：只有这里能通过 `window` 拿到这个窗口自己的
        // AWT 实例。句柄要等窗口 displayable 才有，所以传的是取值函数、由它轮询。
        LaunchedEffect(Unit) {
            ClickThrough.enableWhenReady(hwndProvider = { window.windowHandle })
        }
        DesktopLyricContent(text = text, style = style)
    }
}

/**
 * 主显示器尺寸（px），每秒轮询一次。
 *
 * 为什么用轮询而不是 AWT 的显示器变更监听：`GraphicsEnvironment` 的监听在
 * headless 环境下拿不到、回调线程也不确定，跨线程再回写 Compose 状态容易出竞态。
 * 显示器插拔、改缩放都不是高频操作，一秒一次的读开销可以忽略。
 */
@Composable
private fun rememberPrimaryScreenPx(): IntSize {
    var screenPx by remember { mutableStateOf(primaryScreenPx()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(SCREEN_POLL_INTERVAL_MS)
            val latest = primaryScreenPx()
            if (latest != screenPx) screenPx = latest
        }
    }
    return screenPx
}

/**
 * 读一次主显示器尺寸（**物理像素**）；headless 或读数失败时退回 [FALLBACK_SCREEN_PX]。
 *
 * `bounds` 是用户空间尺寸（已按缩放比除过），要乘回 `defaultTransform.scaleX` 才是
 * 物理像素——配合 `dp = px / density` 使用，详见 [physicalScreenPx] 的说明。
 */
private fun primaryScreenPx(): IntSize {
    if (GraphicsEnvironment.isHeadless()) return FALLBACK_SCREEN_PX
    val config = runCatching {
        GraphicsEnvironment.getLocalGraphicsEnvironment()
            .defaultScreenDevice.defaultConfiguration
    }.getOrNull() ?: return FALLBACK_SCREEN_PX
    val bounds = runCatching { config.bounds }.getOrNull() ?: return FALLBACK_SCREEN_PX
    if (bounds.width <= 0 || bounds.height <= 0) return FALLBACK_SCREEN_PX
    val scale = runCatching { config.defaultTransform.scaleX.toFloat() }
        .getOrDefault(1f)
    return physicalScreenPx(bounds.width, bounds.height, scale)
}

@Composable
private fun DesktopLyricContent(text: String, style: DesktopLyricStyle) {
    // 颜色在设置里存成一个 ARGB int（与 Android 共用同一份设置）。
    val color = Color(style.color)
    // 背景与 Android 的 `backgroundFor()` 一致：平时完全透明，
    // 拖动外观滑块时铺一层歌词颜色的半透明底（看清颜色与位置），松手后恢复透明。
    val previewing by DesktopLyricPreview.background.collectAsState()
    val background = if (previewing) color.copy(alpha = 0.35f) else Color.Transparent
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(background)
            // 上下内边距参与窗口高度计算（见 LyricWindowPlacement），改这里要一起改。
            .padding(horizontal = 16.dp, vertical = LYRIC_VERTICAL_PADDING_DP.dp),
        contentAlignment = Alignment.Center,
    ) {
        // **只显示一行**：`maxLines = 1` 是硬约束，换行会让文字溢出这个单行高度的
        // 窗口（高度由 `lyricWindowPlacement` 按一行字号算死），表现为上下被裁掉。
        //
        // 超出宽度的部分用 marquee 横向滚动，而不是省略号：歌词被截断读不全，
        // 而滚动能让人读完整句。`basicMarquee` 只在文字真的溢出时才动，
        // 短句保持静止——这也是它比手写 `Animatable` 偏移更合适的地方。
        //
        // **必须 `fillMaxWidth()`**：marquee 靠「文字固有宽度 > 可用宽度」判定要不要
        // 滚动，而 Text 在 Box 里的默认测量约束是 `min = 0`——不撑满的话它们同宽，
        // 永远判不出溢出，表现为「长歌词直接被裁掉、不滚」。
        Text(
            text = text,
            color = color,
            fontSize = style.fontSizeSp.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
            modifier = Modifier
                .fillMaxWidth()
                .basicMarquee(
                    // 停顿久一点，让人有时间读开头；单圈速度跟字号走，字大字快。
                    repeatDelayMillis = MARQUEE_REPEAT_DELAY_MS,
                    initialDelayMillis = MARQUEE_INITIAL_DELAY_MS,
                    velocity = with(LocalDensity.current) {
                        (style.fontSizeSp * MARQUEE_SPEED_FACTOR).dp
                    },
                ),
            style = MaterialTheme.typography.titleMedium,
        )
    }
}
