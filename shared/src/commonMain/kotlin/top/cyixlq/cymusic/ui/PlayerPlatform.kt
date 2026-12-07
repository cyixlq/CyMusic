package top.cyixlq.cymusic.ui

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.ImageBitmap
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import com.kmpalette.PaletteResult
import com.kmpalette.rememberPaletteState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.ic_thumb_placeholder
import top.cyixlq.cymusic.resources.song_cover
import top.cyixlq.cymusic.utils.CLog

/**
 * 从封面图提取的配色。
 *
 * 只承载最终颜色，不含位图类型——解码与取色都由共享层用跨平台库完成。
 */
data class ArtworkPalette(
    /** 播放页背景渐变的两端。已按「白字可读」压暗。 */
    val backgroundColors: List<Color>,
    /** 歌词高亮色（取自封面）。 */
    val lyricColor: Color,
)

/**
 * 播放页里只能由平台提供的那两件事。
 *
 * 取色原本也在这里，但 `kmpalette` 提供了 `ImageBitmap` 级的跨平台实现，
 * 因此已收回共享层（见 [AlbumArt]）。剩下这两项确实是平台语义：
 * 沉浸式只有 Android 有 systemBars，横屏判定原来读 `LocalConfiguration`。
 */
interface PlayerPlatform {
    /** 当前是否横屏。 */
    @Composable
    fun isLandscape(): Boolean

    /** 进入 / 退出播放页时的系统栏处理；实现自行记住并恢复原状态。 */
    @Composable
    fun ImmersiveEffect(landscape: Boolean)
}

/** 默认实现：预览与测试用，横屏恒 false、不碰系统栏。 */
private object NoopPlayerPlatform : PlayerPlatform {
    @Composable
    override fun isLandscape(): Boolean = false

    @Composable
    override fun ImmersiveEffect(landscape: Boolean) = Unit
}


val LocalPlayerPlatform = staticCompositionLocalOf<PlayerPlatform> { NoopPlayerPlatform }

/**
 * 封面组件：加载 + 取色，两端同一份实现，只把「转位图」这一步下放到平台。
 *
 * 路径：Coil 加载成功后拿到 `coil3.Image`，经 [toImageBitmapOrNull] 转成
 * Compose 的 `ImageBitmap`，再交给 kmpalette 的 `rememberPaletteState()` 取色。
 *
 * 为什么不用 `rememberPainterPaletteState()`：它走 kmpalette 的 `PainterLoader`，
 * 内部把 `Painter` 画一遍来得到像素。这条绘制路径在桌面（Skiko）上不生效，
 * 表现为「桌面端永远取不到色」。位图级的 `rememberPaletteState()` 两端都正常。
 *
 * `Image` 接口本身只暴露 `draw()`、导不出字节，而 `toBitmap()` 两端返回不同平台
 * 的原生位图，所以转换必须是 expect/actual——见 [toImageBitmapOrNull]。
 */
@Composable
fun AlbumArt(
    pic: String?,
    modifier: Modifier = Modifier,
    size: Dp = 140.dp,
    onPalette: (ArtworkPalette) -> Unit = {},
) {
    val context = LocalPlatformContext.current
    val request = remember(pic, context) {
        ImageRequest.Builder(context).data(pic).build()
    }
    val painter = rememberAsyncImagePainter(
        model = request,
        // 与迁移前的实现保持一致：本地无图或加载失败时显示同一张占位图。
        // 截图基线依赖这一点（albumArt_default_placeholder 用例传 pic = null）。
        placeholder = painterResource(Res.drawable.ic_thumb_placeholder),
        error = painterResource(Res.drawable.ic_thumb_placeholder),
        fallback = painterResource(Res.drawable.ic_thumb_placeholder),
    )
    val paletteState = rememberPaletteState()

    // `painter.state` 是一个 `StateFlow`，必须 collect 成 Compose 状态才会随加载重组；
    // 直接 `painter.state is State.Success` 永远是 false（曾经就是个静默失效的写法）。
    val imageState by painter.state.collectAsState()
    val successState = imageState as? AsyncImagePainter.State.Success
    // effect 的 key 只取布尔量，不取 `State.Success` 本身：后者是带 `Painter` 实例的
    // 数据类，拿它当 key 等于赌它的 `equals` 跨帧稳定。
    val success = successState != null
    // 取色与「换封面清空」合并成一个 effect，按 `pic` 做 key。
    //
    // 拆成两个 `LaunchedEffect(pic)` 是错的：它们都会在首次组合时各跑一次，
    // 谁先谁后由 Compose 内部的执行顺序决定——`reset()` 一旦排在 `generate()`
    // 后面，刚生成的颜色就被清掉了，表现为「取色永远不生效」。
    // 合并后顺序是确定的：先 reset（清上一首），再 generate。
    LaunchedEffect(pic, success) {
        // `Success` 里带着 Coil 解码好的图，直接取来转位图，不必再画一遍。
        // 转位图失败（解码异常 / 平台不支持）只记日志，封面照常显示，
        // 背景退回默认配色——取色失败不该让播放页看不见封面。
        val bitmap = successState?.result?.image?.toImageBitmapOrNull()
        if (bitmap == null) {
            CLog.w("AlbumArt", "cover to ImageBitmap unavailable for $pic")
            return@LaunchedEffect
        }
        // 换封面之前先清空，避免把上一首的颜色带过来。
        paletteState.reset()
        // `generate` 不抛异常：加载/取色失败会变成 `PaletteResult.Error` 塞进 state。
        paletteState.generate(bitmap)
        when (val result = paletteState.state) {
            is PaletteResult.Error -> {
                CLog.w(
                    "AlbumArt",
                    "palette generate failed for $pic: ${result.cause.message}",
                    result.cause,
                )
                return@LaunchedEffect
            }

            is PaletteResult.Success -> {
                val palette = result.palette
                // 主色 + 一个不同的强调色；都取不到时退回主色，仍取不到就放弃。
                val dominant = palette.dominantSwatch?.rgb
                    ?: palette.mutedSwatch?.rgb
                    ?: return@LaunchedEffect
                val secondary = listOfNotNull(
                    palette.vibrantSwatch,
                    palette.lightVibrantSwatch,
                    palette.darkVibrantSwatch,
                    palette.mutedSwatch,
                    palette.lightMutedSwatch,
                    palette.darkMutedSwatch,
                ).map { it.rgb }.firstOrNull { it != dominant } ?: dominant
                onPalette(paletteFromColors(Color(dominant), Color(secondary)))
            }

            else -> Unit
        }
    }

    Image(
        painter = painter,
        contentDescription = stringResource(Res.string.song_cover),
        contentScale = ContentScale.Crop,
        modifier = modifier.size(size).clip(RoundedCornerShape(10.dp)),
    )
}

// ==================== 可读性计算（纯数学，两端共用） ====================

/**
 * WCAG 相对亮度对比度。
 *
 * `androidx.core.graphics.ColorUtils.calculateContrast` 是 Android 专有；
 * 公式本身只涉及幂运算与权重，任何平台都能算，因此放在 commonMain。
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
