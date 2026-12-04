package top.cyixlq.cymusic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.provideRoborazziContext
// captureRoboImage 在 io. 包（见 roborazzi-compose-desktop 源码），
// 选项类在 com. 包 —— 这两个包的划分是 Roborazzi 自身的不一致，不是笔误。
import io.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import java.io.File

/**
 * 桌面端四形态截图基线（**真实 Compose Desktop / Skiko 渲染**）。
 *
 * 与 app 侧 `HomeScreenFormFactorScreenshotTest` 的分工：
 * - app 侧：Robolectric 模拟 Android，走 layoutlib 渲染
 * - 这里：真实 Skiko + JVM，就是桌面用户实际看到的渲染路径
 *
 * 字体度量、图片解码、布局取整在两条路径上可能不同，只测一条不足以证明
 * 「同一套自适应布局在 Android 与桌面都正确」。
 *
 * 桌面端没有「设备」概念，直接给窗口像素尺寸：`runSkikoComposeUiTest(size = ...)`
 * 的 `size` 就是渲染画布尺寸（density 取 1，所以 1dp == 1px）。
 */
@OptIn(ExperimentalTestApi::class)
class DesktopFormFactorScreenshotTest {

    /**
     * 基线目录放在源码树里（与 app 侧 `app/src/test/screenshots/` 对齐），
     * 而不是 `build/`——`build/` 会被 gitignore，基线就会丢失，
     * 「设基线」也就失去了意义。
     */
    private val outDir = File("src/desktopTest/screenshots")

    /**
     * 四形态的窗口尺寸（px，density=1）。
     * 数值与 `app/src/test/.../FormFactor.kt` 的 `FormFactors` 保持一致。
     */
    private val formFactors = listOf(
        "phone" to (360f to 780f),
        "foldable" to (673f to 841f),
        "tablet" to (1280f to 800f),
        "desktop" to (1440f to 900f),
    )

    /**
     * 自适应网格探针。
     *
     * 用与 `PlaylistsPage` 相同的 `GridCells.Adaptive(104.dp)`，
     * 这样基线同时守住「列数随窗口宽度变化」这件事。
     * 真实页面依赖十几个 CompositionLocal，桌面测试里搭全套代价过高，
     * 且那测的是数据装配而非布局，所以用等价的最小网格代替。
     */
    @Composable
    private fun GridProbe(label: String) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().padding(12.dp)) {
                Text("$label · 形态探针", style = MaterialTheme.typography.titleMedium)
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(104.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                ) {
                    items(12) { i ->
                        Column {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(1f)
                                    .background(Color(0xFF2B2B2B)),
                            )
                            Text("卡片 $i", Modifier.padding(top = 6.dp))
                        }
                    }
                }
            }
        }
    }

    private fun capture(name: String, widthPx: Float, heightPx: Float) {
        runSkikoComposeUiTest(size = androidx.compose.ui.geometry.Size(widthPx, heightPx)) {
            setContent {
                MaterialTheme { GridProbe(name) }
            }
            outDir.mkdirs()
            onRoot().captureRoboImage(
                file = File(outDir, "$name.png"),
                roborazziOptions = provideRoborazziContext().options.copy(
                    // 桌面端没有 Roborazzi 的 Gradle 任务开关，必须显式指定写入。
                    taskType = RoborazziTaskType.Record,
                ),
            )
        }
    }

    @Test
    fun allFormFactors() {
        formFactors.forEach { (name, dims) ->
            capture(name, dims.first, dims.second)
        }
    }
}
