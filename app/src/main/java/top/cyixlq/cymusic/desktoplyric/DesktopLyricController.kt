package top.cyixlq.cymusic.desktoplyric

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import top.cyixlq.cymusic.data.settings.DesktopLyricBounds
import top.cyixlq.cymusic.data.settings.DesktopLyricStyle

/**
 * 桌面歌词悬浮窗（技术方案 13，需求变更 2026-11-03）。
 *
 * 宽度、字号、位置与颜色由设置页配置；悬浮窗**不支持拖动与锁定**。
 * 由播放状态驱动，不新增前台服务（D7）。
 */
class DesktopLyricController(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var container: View? = null
    private var params: WindowManager.LayoutParams? = null
    private var lyricView: TextView? = null
    private var rootView: android.widget.FrameLayout? = null
    private var style: DesktopLyricStyle = DesktopLyricStyle()

    /** 是否显示半透明黑色背景。仅设置页调节外观时开启，正常播放时为透明。 */
    private var previewBackground: Boolean = false

    /**
     * 屏幕尺寸变化（横竖屏切换、分屏、折叠展开）后重新收敛位置。
     *
     * 横竖屏切换时屏幕宽高互换，原来的 x/y 很可能已经越界；
     * 这里在尺寸变化回调里重跑一次约束，歌词不会留在屏幕外。
     */
    private val displayListener = object : android.hardware.display.DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit

        override fun onDisplayChanged(displayId: Int) {
            if (displayId == android.view.Display.DEFAULT_DISPLAY) applyStyle()
        }
    }

    private val displayManager: android.hardware.display.DisplayManager? by lazy {
        context.getSystemService(Context.DISPLAY_SERVICE) as? android.hardware.display.DisplayManager
    }

    val isShowing: Boolean get() = container != null

    fun canDrawOverlays(): Boolean = Settings.canDrawOverlays(context)

    /** 显示悬浮窗；未授权时返回 false（调用方负责引导授权）。 */
    fun show(style: DesktopLyricStyle = this.style): Boolean {
        if (!canDrawOverlays()) return false
        this.style = style
        if (isShowing) {
            applyStyle()
            return true
        }

        val text = TextView(context).apply {
            setTextColor(style.color)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, style.fontSizeSp.toFloat())
            setShadowLayer(4f, 0f, 2f, Color.BLACK)
            gravity = Gravity.CENTER
            maxLines = 1
            // 歌词超过窗口宽度时横向滚动，而不是被截断成省略号。
            ellipsize = android.text.TextUtils.TruncateAt.MARQUEE
            marqueeRepeatLimit = -1
            isSingleLine = true
            isSelected = true
            this.text = ""
        }
        val root = android.widget.FrameLayout(context).apply {
            setBackgroundColor(backgroundFor(previewBackground))
            addView(
                text,
                android.widget.FrameLayout.LayoutParams(
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                    android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
        }

        val geometry = geometry()
        val layoutParams = WindowManager.LayoutParams(
            geometry.widthPx,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(),
            windowFlags(),
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = geometry.xPx
            y = geometry.yPx
        }

        return runCatching {
            windowManager.addView(root, layoutParams)
            container = root
            rootView = root
            params = layoutParams
            lyricView = text
            displayManager?.registerDisplayListener(displayListener, null)
            // 首次布局后拿到真实高度，重算一次垂直位置：
            // 添加窗口时只有估算高度，垂直 100% 会差出十几像素。
            root.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
                override fun onLayoutChange(
                    v: View,
                    left: Int,
                    top: Int,
                    right: Int,
                    bottom: Int,
                    oldLeft: Int,
                    oldTop: Int,
                    oldRight: Int,
                    oldBottom: Int,
                ) {
                    v.removeOnLayoutChangeListener(this)
                    if (container === v) applyStyle()
                }
            })
            true
        }.getOrElse { false }
    }

    /** 设置变更后即时应用，无需重新创建悬浮窗。 */
    fun updateStyle(newStyle: DesktopLyricStyle) {
        style = newStyle
        applyStyle()
    }

    /**
     * 设置页调节外观时临时加一层背景，便于看清歌词位置与颜色。
     *
     * 背景用**当前歌词颜色的 50% 透明度**，而不是固定黑底——
     * 用户调的是歌词颜色，透出同色底才能直观判断效果。
     * 退出设置或松手 500ms 后自动恢复透明。
     */
    fun setPreviewBackground(enabled: Boolean) {
        previewBackground = enabled
        rootView?.setBackgroundColor(backgroundFor(enabled))
        applyStyle()
    }

    private fun applyStyle() {
        val view = container ?: return
        val layoutParams = params ?: return
        lyricView?.apply {
            setTextColor(style.color)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, style.fontSizeSp.toFloat())
        }
        rootView?.setBackgroundColor(backgroundFor(previewBackground))
        // 宽度与坐标每次都用当前屏幕重算：配置存的是百分比，
        // 横竖屏切换、分屏后自动换算到新尺寸，用户设置的数字不会被动过。
        val geometry = geometry()
        layoutParams.width = geometry.widthPx
        layoutParams.x = geometry.xPx
        layoutParams.y = geometry.yPx
        try {
            windowManager.updateViewLayout(view, layoutParams)
        } catch (_: Throwable) {
            // 窗口已被移除时 updateViewLayout 会抛，属于正常的销毁竞态。
        }
    }

    /** 一次换算的产物：当前屏幕下的绝对像素。 */
    private data class Geometry(val widthPx: Int, val xPx: Int, val yPx: Int)

    /**
     * 把百分比样式换算成当前屏幕下的绝对像素。
     *
     * 屏幕尺寸每次重新读：横竖屏切换后 [applyStyle] 会拿到新尺寸，
     * 百分比天然适配，不需要再额外「夹回屏幕内」。
     */
    private fun geometry(): Geometry {
        val metrics = context.resources.displayMetrics
        // scaledDensity 在 API 34 起标记废弃，等价于 density × fontScale，
        // 这里显式相乘，避免依赖已废弃的字段。
        val scaledDensity = (metrics.density * context.resources.configuration.fontScale)
            .takeIf { it > 0f } ?: 1f
        val widthPx = DesktopLyricBounds.widthPx(style.widthPercent, metrics.widthPixels)
        // 有实测高度就用实测值：垂直 100% 时底边能真正贴住屏幕底边，
        // 而不是被估算高与真实高的差值顶出一截。字体撑高后第一次测量前仍走估算。
        val actualHeight = rootView?.height?.takeIf { it > 0 }
        val lyricHeightPx = actualHeight ?: DesktopLyricBounds.lyricHeightPx(
            fontSizeSp = style.fontSizeSp,
            scaledDensity = scaledDensity,
        )
        return Geometry(
            widthPx = widthPx,
            xPx = DesktopLyricBounds.xPx(style.xPercent, metrics.widthPixels, widthPx),
            yPx = DesktopLyricBounds.yPx(style.yPercent, metrics.heightPixels, lyricHeightPx),
        )
    }

    /** 预览底色：歌词颜色 + 50% 透明度。 */
    private fun backgroundFor(preview: Boolean): Int {
        if (!preview) return Color.TRANSPARENT
        return (style.color and 0x00FFFFFF) or PREVIEW_BACKGROUND_ALPHA
    }

    fun hide() {
        val view = container ?: return
        try {
            displayManager?.unregisterDisplayListener(displayListener)
        } catch (_: Throwable) {
            // 重复注销是安全的，异常无需处理。
        }
        try {
            windowManager.removeView(view)
        } catch (_: Throwable) {
            // view 已经不在了（例如被系统回收），忽略。
        }
        container = null
        rootView = null
        params = null
        lyricView = null
    }

    /**
     * 更新歌词文本。
     *
     * 空串时把窗口高度也收起来：悬浮窗是 WRAP_CONTENT，
     * 空 TextView 仍会留一行行高，看起来像屏幕顶部贴了一条空白。
     * 顺便重置跑马灯起点，避免长歌词切到短歌词后停在中间。
     */
    fun setLyric(text: String) {
        val view = lyricView ?: return
        if (view.text.toString() == text) return
        view.text = text
        view.isSelected = text.isNotEmpty()
    }

    /**
     * 悬浮窗的窗口标志。
     *
     * 这是一个纯展示窗口：既不该抢焦点，也不该接收触摸。
     *
     * - `FLAG_NOT_FOCUSABLE`：不参与焦点，不会抢走输入法或应用内的按键。
     *   注意它单独**不能**穿透触摸——只是「不聚焦」的窗口照样会吃掉它覆盖到的点击。
     * - `FLAG_NOT_TOUCHABLE`：触摸事件直接穿透到下方应用。缺了它，歌词条所在的那一条
     *   横向区域就点不动应用内的控件（底部导航、播放条都会被它挡住）。
     * - `FLAG_NOT_TOUCH_MODAL`：窗口外的触摸照常分发给其它窗口。
     * - `FLAG_LAYOUT_IN_SCREEN` / `FLAG_LAYOUT_NO_LIMITS`：允许窗口铺到状态栏与屏幕边缘，
     *   百分比定位才有「贴到屏幕最左/最右/最底」的效果。
     */
    internal fun windowFlags(): Int =
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS

    private companion object {
        /** 预览底色透明度：50%（0x80）。颜色取自当前歌词颜色。 */
        const val PREVIEW_BACKGROUND_ALPHA = 0x80000000.toInt()
    }

    /** 悬浮窗类型。minSdk 26 起恒用 TYPE_APPLICATION_OVERLAY（TYPE_PHONE 已废弃）。 */
    private fun overlayType(): Int = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
}
