package top.cyixlq.cymusic.ui

import androidx.compose.ui.graphics.ImageBitmap
import coil3.ColorImage
import coil3.Image
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.toBitmap
import com.kmpalette.generatePalette
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 桌面端 `Image.toImageBitmapOrNull()` 的实机验证。
 *
 * 取色链路在桌面上曾经整条失效（`PainterLoader` 的绘制路径在 Skiko 上不生效），
 * 所以这里必须走**真实的 Coil 解码**：字节 → `SkiaImageDecoder` → `BitmapImage`，
 * 再断言能转出 Compose 的 `ImageBitmap`。自己 new 一个 `BitmapImage` 替身证明不了
 * 解码产物能被转换——那正是曾经坏掉的一环。
 *
 * 反向用例用 `ColorImage`（无内在尺寸）：`toBitmap()` 内部 `check(allocPixels)`
 * 必然失败并抛异常，用来锁住 actual 里的 `runCatching`——取色失败只能得到 null，
 * 不能把播放页带崩。
 */
class ImageBitmapConvertTest {

    /**
     * 8x8 的纯色 PNG（74 字节）。用 `ByteArray` 直接喂给 Coil，
     * 避开「工作目录相对路径第几层」这种与测试目的无关的不确定性；
     * 类路径读不到时再退回相对路径（Gradle 的测试工作目录是模块根）。
     */
    private fun pngBytes(): ByteArray =
        javaClass.getResourceAsStream("/cover_8x8.png")?.use { it.readBytes() }
            ?: File("src/desktopTest/resources/cover_8x8.png").readBytes()

    private fun decodeWithCoil(bytes: ByteArray): Image {
        val loader = ImageLoader.Builder(PlatformContext.INSTANCE)
            // 测试不需要跨用例的缓存；关掉磁盘缓存也避免往临时目录里写文件。
            .memoryCachePolicy(CachePolicy.DISABLED)
            .diskCachePolicy(CachePolicy.DISABLED)
            .build()
        return runBlocking {
            val result = loader.execute(
                ImageRequest.Builder(PlatformContext.INSTANCE).data(bytes).build()
            )
            (result as SuccessResult).image
        }
    }

    @Test
    fun decodedImageConvertsToImageBitmap() {
        val image = decodeWithCoil(pngBytes())

        // 先确认 Coil 真的解码了，而不是把原始字节原样塞进某个包装类。
        assertEquals("Coil 应解码出 8x8 的图", 8, image.width)
        assertEquals(8, image.height)

        val bitmap: ImageBitmap? = image.toImageBitmapOrNull()

        assertNotNull("桌面端对已解码图片必须能转出 ImageBitmap", bitmap)
        bitmap!!
        assertEquals(8, bitmap.width)
        assertEquals(8, bitmap.height)
    }

    @Test
    fun unconvertibleImageYieldsNullInsteadOfThrowing() {
        // 无内在尺寸的 ColorImage：宽高是 -1，`toBitmap()` 的 allocPixels 必然失败。
        // 先证明这个替身对 bare `toBitmap()` 确实会抛，否则本用例是空转。
        val thrown = runCatching { ColorImage().toBitmap() }.isFailure
        assertTrue("ColorImage 应真的让 toBitmap() 抛异常，否则本用例没有意义", thrown)

        // 同一个对象走 actual：异常被 runCatching 收敛成 null。
        assertNull(ColorImage().toImageBitmapOrNull())
    }

    /**
     * 端到端：解码 → 转位图 → kmpalette 取色，必须拿到 `Success` 且主色非空。
     *
     * 这一条是 Task 7 的核心断言——只测「能转出 ImageBitmap」还不够，
     * 之前坏掉的正是「位图交给 kmpalette 后取不出色」这一步。
     * 桌面端此前用 `PainterLoader` 走绘制路径，在这里必然取不到色。
     */
    @Test
    fun decodedImageProducesPalette() {
        val bitmap = decodeWithCoil(pngBytes()).toImageBitmapOrNull()
        assertNotNull(bitmap)

        val palette = runBlocking { bitmap!!.generatePalette() }

        // 8x8 的纯品红图（0xCC22CC）：主色应当接近品红，
        // 即 R 与 B 明显高于 G。断言通道关系而不是精确色值，
        // 免得量化/舍入带来的微小偏差让用例变脆。
        val swatch = palette.dominantSwatch
        assertNotNull("桌面端取色必须拿到主色", swatch)
        val rgb = swatch!!.rgb
        val r = (rgb shr 16) and 0xFF
        val g = (rgb shr 8) and 0xFF
        val b = rgb and 0xFF
        assertTrue("主色应偏品红，实测 r=$r g=$g b=$b", r > g && b > g)
    }
}
