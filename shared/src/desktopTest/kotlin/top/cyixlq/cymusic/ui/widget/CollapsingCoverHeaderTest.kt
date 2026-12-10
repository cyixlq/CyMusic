package top.cyixlq.cymusic.ui.widget

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * 回归守卫（QA #22）：详情页封面必须让开浮动的工具栏。
 *
 * ## 缺陷形态
 *
 * 歌单详情 / 榜单详情 / 本地歌单详情都用 [CollapsingCoverHeader] 当列表首项，
 * 而 `FloatingToolbarPlayerScaffold` 把工具栏**叠在内容之上**、内容从屏幕最顶端开始绘制。
 *
 * 旧的预留高度是写死的 `56.dp`，只算了工具栏的**内容**高度，
 * 漏掉了 `AppToolBar` 里的 `windowInsetsPadding(statusBars)` 那一截。
 * 于是封面顶部正好落在工具栏（含状态栏）的区域内 —— 返回箭头直接压在图片上。
 *
 * ## 本测试的判据
 *
 * 封面顶边距屏幕顶部必须 ≥ 工具栏内容高度 + 状态栏高度。
 * 状态栏高度在不同设备上不同，所以直接断言「远大于纯工具栏高度」比写死数值可靠：
 * 旧实现在无状态栏的桌面环境下也会失败（56 恰好等于工具栏高度，没有余量），
 * 而在真机上差距更大。
 */
@OptIn(ExperimentalTestApi::class)
class CollapsingCoverHeaderTest {

    private fun content(fraction: Float): @Composable () -> Unit = {
        Box(Modifier.fillMaxSize()) {
            CollapsingCoverHeader(
                cover = null,
                title = "测试歌单",
                collapsedFraction = fraction,
                songCount = 12,
            )
        }
    }

    private fun content(): @Composable () -> Unit = content(0f)

    @Test
    fun coverClearsTheFloatingToolbar() = runSkikoComposeUiTest {
        setContent(content())
        waitForIdle()

        val cover = onNodeWithTag(COLLAPSING_COVER_TEST_TAG).getUnclippedBoundsInRoot()
        val top = cover.top

        // 工具栏内容高度 56dp + 呼吸空间 12dp = 68dp 是下限（不含状态栏）。
        // 旧实现的 56dp 会让这里恰好等于或小于 56，测试即失败。
        assertTrue(
            top >= 68.dp,
            "封面顶边应在 ${68.dp} 下方（工具栏 56dp + 间距 12dp），实际 $top。" +
                "过小说明工具栏会盖住封面。",
        )
    }

    @Test
    fun coverIsStillInsideItsRow() = runSkikoComposeUiTest {
        // 负向保护：padding 不能大到把封面挤出可视区或压成 0 尺寸。
        setContent(content())
        waitForIdle()

        val cover = onNodeWithTag(COLLAPSING_COVER_TEST_TAG).getUnclippedBoundsInRoot()
        val h = cover.bottom - cover.top
        assertTrue(h > 0.dp, "封面高度不应为 0，实际 $h")
        assertTrue(cover.left >= 0.dp, "封面不应超出左边界")
    }

    // ---- 缩放实现：锚点左上、布局恒定 ----

    /**
     * 头部的**布局**尺寸不随收起变化——这是「用缩放而不是改宽高」的核心判据。
     *
     * 旧实现里封面走 `size(coverSize)`，测量宽度每帧都在变，右侧文字被推挤；
     * 现在布局恒为展开态，只有 `graphicsLayer.scale` 在绘制阶段变。
     */
    @Test
    fun layoutSizeIsConstantWhileCollapsing() = runSkikoComposeUiTest {
        fun measure(f: Float): Pair<androidx.compose.ui.unit.Dp, androidx.compose.ui.unit.Dp> {
            setContent(content(f))
            waitForIdle()
            // 动画落终值后再量。
            mainClock.advanceTimeBy(1_000)
            waitForIdle()
            val b = onNodeWithTag(COLLAPSING_COVER_TEST_TAG).getUnclippedBoundsInRoot()
            return b.left to (b.right - b.left)
        }

        val (left0, width0) = measure(0f)
        val (left1, width1) = measure(1f)

        // 封面本身的布局框（未缩放时）尺寸恒定：缩放只作用于外层容器。
        kotlin.test.assertEquals(
            width0, width1,
            "封面布局宽度不应随收起变化（$width0 → $width1）。" +
                "变化说明仍在改控件宽高，而不是用缩放。",
        )
        kotlin.test.assertEquals(
            left0, left1,
            "封面左边界应保持不变（锚点在左上角），实际 $left0 → $left1",
        )
    }

    /**
     * 收起后内容必须贴着**左上顶点**缩小，而不是向中心收拢。
     *
     * `transformOrigin = TransformOrigin(0f, 0f)` 保证这一点。
     * 若锚点默认（0.5, 0.5），缩放后可见内容的左上角会向右下偏移。
     */
    @Test
    fun scaledContentStaysAnchoredAtTopLeft() = runSkikoComposeUiTest {
        setContent(content(1f))
        waitForIdle()
        mainClock.advanceTimeBy(1_000)
        waitForIdle()

        val cover = onNodeWithTag(COLLAPSING_COVER_TEST_TAG).getUnclippedBoundsInRoot()
        // 展开态时封面左边界是 16dp（容器 padding）附近；
        // 若锚点居中，收起后可见的左边界会明显右移。
        assertTrue(
            cover.left <= 20.dp,
            "收起后封面左边界是 ${cover.left}，应仍贴近左边（锚点在左上角）。" +
                "右移说明缩放锚点变成了中心。",
        )
    }

    /**
     * 收起过程中，**所有节点的布局尺寸**都必须保持不变。
     *
     * 这是「用缩放而不是改宽高」最直接的判据：既然动画完全在绘制阶段，
     * 任何一个参与布局的节点都不该因为 fraction 变化而改变测量结果。
     *
     * 覆盖封面与标题两个关键节点——旧实现里封面 `size(coverSize)` 会让它变，
     * 文字列在 `if (alpha>0.01f)` 里会让它消失。
     */
    @Test
    fun noNodeChangesLayoutSizeWhileCollapsing() = runSkikoComposeUiTest {
        data class Key(val w: androidx.compose.ui.unit.Dp, val h: androidx.compose.ui.unit.Dp)

        fun measure(f: Float): Pair<Key, Key> {
            setContent(content(f))
            waitForIdle()
            mainClock.advanceTimeBy(1_000)
            waitForIdle()
            fun keyOf(tag: String): Key {
                val b = onNodeWithTag(tag).getUnclippedBoundsInRoot()
                return Key(b.right - b.left, b.bottom - b.top)
            }
            return keyOf(COLLAPSING_COVER_TEST_TAG) to keyOf(COLLAPSING_TITLE_TEST_TAG)
        }

        val (cover0, title0) = measure(0f)
        val (cover1, title1) = measure(1f)

        kotlin.test.assertEquals(cover0, cover1, "封面布局尺寸不应随 fraction 变化：$cover0 → $cover1")
        kotlin.test.assertEquals(title0, title1, "标题布局尺寸不应随 fraction 变化：$title0 → $title1")
    }

    /** 外层占位框尺寸必须恒定——这保证文字不会被封面推挤。 */
    @Test
    fun coverPlaceholderSizeIsConstant() = runSkikoComposeUiTest {
        setContent(content(0f))
        waitForIdle()
        val a = onNodeWithTag(COLLAPSING_COVER_TEST_TAG).getUnclippedBoundsInRoot()

        setContent(content(1f))
        waitForIdle()
        val b = onNodeWithTag(COLLAPSING_COVER_TEST_TAG).getUnclippedBoundsInRoot()

        kotlin.test.assertEquals(
            a.right - a.left, b.right - b.left,
            "封面占位框尺寸不应随收起变化（否则会推挤右侧文字）",
        )
    }
}
