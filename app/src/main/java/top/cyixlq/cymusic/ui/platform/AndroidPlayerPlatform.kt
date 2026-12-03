package top.cyixlq.cymusic.ui.platform

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.palette.graphics.Palette
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.bitmapConfig
import coil3.toBitmap
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.ui.ArtworkPalette
import top.cyixlq.cymusic.ui.PlayerPlatform
import top.cyixlq.cymusic.ui.paletteFromColors

/**
 * 播放页的 Android 实现。
 *
 * 取色走 `androidx.palette`：先从 `AsyncImage` 的成功回调拿到 Bitmap，
 * 取主色 / 次色后交给共享层的 [paletteFromColors] 做压暗与可读性计算——
 * 那部分是纯数学，两端共用，不必各写一遍。
 */
object AndroidPlayerPlatform : PlayerPlatform {

    @Composable
    override fun isLandscape(): Boolean =
        LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    @Composable
    override fun ImmersiveEffect(landscape: Boolean) {
        val view = LocalView.current
        val window = (view.context as? Activity)?.window
        DisposableEffect(window, landscape) {
            val controller = window?.let { WindowCompat.getInsetsController(it, view) }
            val previousBehavior = controller?.systemBarsBehavior
            val previousLightStatus = controller?.isAppearanceLightStatusBars
            val previousLightNav = controller?.isAppearanceLightNavigationBars
            if (controller != null) {
                // 播放页是深色背景，状态栏/导航栏图标固定用亮色。
                controller.isAppearanceLightStatusBars = false
                controller.isAppearanceLightNavigationBars = false
                if (landscape) {
                    controller.systemBarsBehavior =
                        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    controller.hide(WindowInsetsCompat.Type.systemBars())
                }
            }
            onDispose {
                if (landscape && controller != null) {
                    controller.show(WindowInsetsCompat.Type.systemBars())
                    previousBehavior?.let { controller.systemBarsBehavior = it }
                }
                if (controller != null) {
                    previousLightStatus?.let { controller.isAppearanceLightStatusBars = it }
                    previousLightNav?.let { controller.isAppearanceLightNavigationBars = it }
                }
            }
        }
    }

    @Composable
    override fun AlbumArt(
        pic: String?,
        modifier: Modifier,
        size: Dp,
        onPalette: (ArtworkPalette) -> Unit,
    ) {
        val context = LocalContext.current
        val request = remember(pic, context) {
            ImageRequest.Builder(context)
                .data(pic)
                .bitmapConfig(Bitmap.Config.ARGB_8888)
                .memoryCacheKeyExtra("player_artwork_bitmap_config", Bitmap.Config.ARGB_8888.name)
                .build()
        }
        AsyncImage(
            model = request,
            onSuccess = { state ->
                // 缩到 64×64 再取色：主色只需大致色相，原图解码在低端机上太重。
                onPalette(extractPalette(state.result.image.toBitmap(64, 64, Bitmap.Config.ARGB_8888)))
            },
            placeholder = painterResource(R.drawable.ic_thumb_placeholder),
            error = painterResource(R.drawable.ic_thumb_placeholder),
            contentDescription = stringResource(R.string.song_cover),
            contentScale = ContentScale.Crop,
            modifier = modifier.size(size).clip(RoundedCornerShape(10.dp)),
        )
    }

    /** 与迁移前的实现等价：主色 + 第一个不同的次要色。 */
    private fun extractPalette(bitmap: Bitmap): ArtworkPalette {
        val palette = Palette.from(bitmap).maximumColorCount(16).generate()
        val dominant = palette.dominantSwatch?.rgb
            ?: palette.mutedSwatch?.rgb
            ?: bitmap.getPixel(bitmap.width / 2, bitmap.height / 2)
        val secondary = listOf(
            palette.vibrantSwatch,
            palette.lightVibrantSwatch,
            palette.darkVibrantSwatch,
            palette.mutedSwatch,
            palette.lightMutedSwatch,
            palette.darkMutedSwatch,
        ).filterNotNull().firstOrNull { it.rgb != dominant }?.rgb ?: dominant
        return paletteFromColors(Color(dominant), Color(secondary))
    }
}
