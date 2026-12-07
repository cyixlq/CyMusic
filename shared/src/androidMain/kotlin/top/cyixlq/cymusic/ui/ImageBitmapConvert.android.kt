package top.cyixlq.cymusic.ui

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import coil3.Image
import coil3.toBitmap

/**
 * Android：`coil3.toBitmap()` 给出 `android.graphics.Bitmap`，再包成 Compose 位图。
 *
 * `runCatching`：解码失败、硬件位图、已回收的位图都可能在转换时抛，统一收敛成 null。
 */
actual fun Image.toImageBitmapOrNull(): ImageBitmap? =
    runCatching { toBitmap().asImageBitmap() }.getOrNull()
