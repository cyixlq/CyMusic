package top.cyixlq.cymusic.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import top.cyixlq.cymusic.ui.res.uiIcon

/**
 * 从封面图提取的配色。
 *
 * 只承载最终两个颜色，不含位图类型——解码与取色都在平台侧完成。
 */
data class ArtworkPalette(
    /** 播放页背景渐变的两端。已按「白字可读」压暗。 */
    val backgroundColors: List<Color>,
    /** 歌词高亮色（取自封面）。 */
    val lyricColor: Color,
)

/**
 * 播放页的平台能力。
 *
 * 两个共 6 个界面里只有它需要这些：取色要解码位图、沉浸式只有 Android 有
 * systemBars、横屏判定原来读 `LocalConfiguration`（Android 专有 API）。
 */
interface PlayerPlatform {
    /** 当前是否横屏。 */
    @Composable
    fun isLandscape(): Boolean

    /** 进入 / 退出播放页时的系统栏处理；实现自行记住并恢复原状态。 */
    @Composable
    fun ImmersiveEffect(landscape: Boolean)

    /**
     * 封面组件。平台侧负责解码、取色，并用 [onPalette] 把结果交回来。
     *
     * 为什么不让共享层拿位图：`coil3.toBitmap` 与 `androidx.palette` 都没有
     * 跨平台实现，位图类型一旦进入 commonMain 就编译不过。
     */
    @Composable
    fun AlbumArt(
        pic: String?,
        modifier: Modifier,
        size: Dp,
        onPalette: (ArtworkPalette) -> Unit,
    )
}

/**
 * 默认实现：只画占位图，不取色。
 *
 * 截图测试会以 `pic = null` 直接渲染播放页组件，那里没有平台注入，
 * 也不该为了一个封面去要求整套应用装配。占位图走 `uiIcon`，与真实实现
 * 的 placeholder 是同一张资源，因此基线与线上表现一致。
 */
private object PlaceholderPlayerPlatform : PlayerPlatform {
    @Composable
    override fun isLandscape(): Boolean = false

    @Composable
    override fun ImmersiveEffect(landscape: Boolean) = Unit

    @Composable
    override fun AlbumArt(
        pic: String?,
        modifier: Modifier,
        size: Dp,
        onPalette: (ArtworkPalette) -> Unit,
    ) {
        Image(
            painter = uiIcon("ic_thumb_placeholder"),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier.size(size).clip(RoundedCornerShape(10.dp)),
        )
    }
}

val LocalPlayerPlatform = staticCompositionLocalOf<PlayerPlatform> { PlaceholderPlayerPlatform }

/** 封面组件。平台未注入时退化为占位图（见 [PlaceholderPlayerPlatform]）。 */
@Composable
fun AlbumArt(
    pic: String?,
    modifier: Modifier = Modifier,
    size: Dp = 140.dp,
    onPalette: (ArtworkPalette) -> Unit = {},
) {
    LocalPlayerPlatform.current.AlbumArt(
        pic = pic,
        modifier = modifier,
        size = size,
        onPalette = onPalette,
    )
}

// ==================== 可读性计算（纯数学，两端共用） ====================

/**
 * WCAG 相对亮度对比度。
 *
 * `androidx.core.graphics.ColorUtils.calculateContrast` 是 Android 专有；
 * 公式本身只涉及幂运算与权重，任何平台都能算，因此搬进 commonMain。
 */
fun contrastRatio(foreground: Color, background: Color): Float {
    val l1 = foreground.luminance() + 0.05f
    val l2 = background.luminance() + 0.05f
    return if (l1 > l2) l1 / l2 else l2 / l1
}

/** 连续向黑色混合，直到白字达到 4.5:1 对比度；最多压 20 次。 */
fun darkenForWhiteContent(color: Color): Color {
    var candidate = color
    var attempts = 0
    while (contrastRatio(Color.White, candidate) < 4.5f && attempts < 20) {
        candidate = lerp(candidate, Color.Black, 0.12f)
        attempts++
    }
    return candidate
}

/** 让 [color] 在一组背景上都达到 4.5:1；不改时返回原色。 */
fun contrastingColor(color: Color, backgrounds: List<Color>): Color {
    fun minimumContrast(foreground: Color) = backgrounds.minOf { contrastRatio(foreground, it) }

    if (minimumContrast(color) >= 4.5f) return color

    val target = if (minimumContrast(Color.White) >= minimumContrast(Color.Black)) {
        Color.White
    } else {
        Color.Black
    }
    for (step in 1..10) {
        val adjusted = lerp(color, target, step / 10f)
        if (minimumContrast(adjusted) >= 4.5f) return adjusted
    }
    return target
}

/** 由封面取到的主色 / 次色生成一套播放页配色。 */
fun paletteFromColors(dominant: Color, secondary: Color): ArtworkPalette {
    val representative = listOf(dominant, secondary)
    return ArtworkPalette(
        backgroundColors = representative.map(::darkenForWhiteContent),
        lyricColor = representative.last(),
    )
}
