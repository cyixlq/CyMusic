package top.cyixlq.cymusic.ui

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import coil3.Image
import coil3.toBitmap

/**
 * 桌面：`coil3.toBitmap()` 给出 Skia 的 `Bitmap`，再包成 Compose 位图。
 *
 * `asComposeImageBitmap()` 不复制像素（`SkiaBackedImageBitmap` 直接持有 Skia 位图），
 * 所以这里不会因为多一次转换而翻倍占内存。
 *
 * `runCatching`：`toBitmap()` 内部有 `check(allocPixels)` / `check(readPixels)`，
 * 失败会抛 `IllegalStateException`；统一收敛成 null，不让取色把播放页带崩。
 */
actual fun Image.toImageBitmapOrNull(): ImageBitmap? =
    runCatching { toBitmap().asComposeImageBitmap() }.getOrNull()
