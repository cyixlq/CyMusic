package top.cyixlq.cymusic.desktop.ui

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import top.cyixlq.cymusic.data.settings.DesktopLyricBounds
import top.cyixlq.cymusic.data.settings.DesktopLyricStyle

/** 歌词文字的上下内边距（单边），必须与 `DesktopLyricContent` 里的 padding 保持一致。 */
internal const val LYRIC_VERTICAL_PADDING_DP = 8

/**
 * 一次换算的产物：Compose Desktop 的 `WindowState` 只认 dp，所以这里全部是 [Dp]。
 *
 * 与 Android 的 `Geometry` 不同，桌面端多了一个 `height`——Android 的悬浮窗高度由
 * `WRAP_CONTENT` 交给系统测量，桌面窗口必须自己给出尺寸。
 */
internal data class LyricWindowPlacement(
    val width: Dp,
    val height: Dp,
    val x: Dp,
    val y: Dp,
)

/**
 * 把 AWT 报出的屏幕尺寸换算成**物理像素**。
 *
 * 这一步不能省，原因是一处很容易踩错、又很难靠目视发现的坐标空间差异：
 * - `GraphicsConfiguration.getBounds()` 给的是**用户空间**（已除以缩放比）的坐标，
 *   125% 缩放下 2560px 的屏会报成 2048；
 * - Compose Desktop 的窗口 `WindowState` 用 dp，而它写回 AWT 时是 1:1 当用户空间坐标用的，
 *   也就是说「dp 与 AWT 用户空间单位」是同一个空间；
 * - `LocalDensity.density` 恰好等于该显示器的缩放比（`defaultTransform.scaleX`）。
 *
 * 因此想要「窗口宽 = 屏幕宽 × 百分比」，喂给 `DesktopLyricBounds` 的 px 必须是
 * **物理像素**（用户空间 × 缩放比），再按 `dp = px / density` 换算，两边才能约掉缩放比。
 * 若把用户空间尺寸直接当 px 再除以 density，125% 下宽度会缩成设置值的 80%。
 *
 * 也正是因为分子分母用的是同一个缩放比，本函数对「bounds 到底是物理还是逻辑」并不敏感：
 * 只要两边同源，换算结果就落在正确的相对比例上。
 */
internal fun physicalScreenPx(boundsWidth: Int, boundsHeight: Int, scale: Float): IntSize {
    val safeScale = if (scale > 0f) scale else 1f
    return IntSize(
        (boundsWidth * safeScale).roundToInt().coerceAtLeast(1),
        (boundsHeight * safeScale).roundToInt().coerceAtLeast(1),
    )
}

/**
 * 把「百分比样式 + 屏幕尺寸 + density」换算成窗口的 dp 尺寸与位置。
 *
 * 单独抽成纯函数是为了可测：`WindowState` 依赖真实 AWT 窗口，在单测里造不出来，
 * 而 125%/150% 缩放下的单位混用恰恰是最容易出错、又最不容易被目视发现的地方。
 *
 * 单位关系（结论见 spec §5.4）：
 * - `DesktopLyricBounds` 给的是 **px**（沿用 Android 语义）；
 * - Compose 的 `WindowState` / `WindowPosition` 收的是 **dp**；
 * - 两者之间过一次 `dp = px / density`。
 *
 * 调用方必须传入**物理像素**（AWT `bounds × defaultTransform.scaleX`），
 * 原因见 [physicalScreenPx]：`density` 就等于那个缩放比，分子分母同源才能约掉。
 *
 * @param screenWidthPx / screenHeightPx 主显示器的物理像素尺寸
 * @param density 屏幕密度（`Density.density`，即 dp → px 的倍数），如 1.0 / 1.25 / 1.5
 * @param fontScale 系统字体缩放（`Density.fontScale`），sp → px 的另一半
 */
internal fun lyricWindowPlacement(
    style: DesktopLyricStyle,
    screenWidthPx: Int,
    screenHeightPx: Int,
    density: Float,
    fontScale: Float = 1f,
): LyricWindowPlacement {
    // 防御 0 密度（测试或极端环境下可能传进来），否则会除以 0 得到 Infinity。
    val safeDensity = density.coerceAtLeast(0.01f)

    val widthPx = DesktopLyricBounds.widthPx(style.widthPercent, screenWidthPx)
    // 文字高度按 sp → px 算（scaledDensity = density × fontScale），再补上下内边距。
    val textHeightPx = DesktopLyricBounds.lyricHeightPx(style.fontSizeSp, safeDensity * fontScale)
    val paddingPx = (LYRIC_VERTICAL_PADDING_DP * 2 * safeDensity).roundToInt()
    val heightPx = textHeightPx + paddingPx

    // 位置用**整个窗口**的尺寸算可移动距离，这样 100% 时窗口边缘正好贴屏幕边缘。
    val xPx = DesktopLyricBounds.xPx(style.xPercent, screenWidthPx, widthPx)
    val yPx = DesktopLyricBounds.yPx(style.yPercent, screenHeightPx, heightPx)

    return LyricWindowPlacement(
        width = (widthPx / safeDensity).dp,
        height = (heightPx / safeDensity).dp,
        x = (xPx / safeDensity).dp,
        y = (yPx / safeDensity).dp,
    )
}
