package top.cyixlq.cymusic.ui

import androidx.compose.ui.graphics.ImageBitmap
import coil3.Image

/**
 * 把 Coil 加载出来的图转成 Compose 的 [ImageBitmap]，供取色使用。
 *
 * 为什么要 expect/actual：`Image.toBitmap()` 两端返回的是不同平台的原生位图
 * （Android 是 `android.graphics.Bitmap`，桌面是 Skia 的 `Bitmap`），
 * 而 `Image` 接口本身只暴露 `draw()`，导不出像素。转换只能各端各写一次。
 *
 * 为什么不用 kmpalette 自带的 `rememberPainterPaletteState()`：它走 `PainterLoader`，
 * 把 `Painter` 画成位图；这条绘制路径在桌面（Skiko）上不生效，表现为「桌面永不取色」。
 * 位图级的 `rememberPaletteState()` 两端都正常。
 *
 * 失败返回 null 而不是抛异常：封面展示优先，取色只是锦上添花。
 */
expect fun Image.toImageBitmapOrNull(): ImageBitmap?
