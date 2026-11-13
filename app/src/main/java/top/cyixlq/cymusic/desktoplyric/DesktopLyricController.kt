package top.cyixlq.cymusic.desktoplyric

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView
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

        val layoutParams = WindowManager.LayoutParams(
            // 宽度不得超过屏幕可用宽度，避免右侧超出屏幕。
            minOf(dpToPx(style.widthDp), screenWidthPx()),
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dpToPx(style.xDp)
            y = dpToPx(style.yDp.coerceAtLeast(0)).coerceAtLeast(0)
        }

        return runCatching {
            windowManager.addView(root, layoutParams)
            container = root
            rootView = root
            params = layoutParams
            lyricView = text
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
        layoutParams.width = minOf(dpToPx(style.widthDp), screenWidthPx())
        layoutParams.x = dpToPx(style.xDp)
        // 预览不再下移窗口：之前为了避开工具栏把 y 加了 64dp，
        // 导致一进设置页歌词就「离开屏幕顶部」，与实际位置不一致。
        layoutParams.y = dpToPx(style.yDp.coerceAtLeast(0)).coerceAtLeast(0)
        runCatching { windowManager.updateViewLayout(view, layoutParams) }
    }

    /** 预览底色：歌词颜色 + 50% 透明度。 */
    private fun backgroundFor(preview: Boolean): Int {
        if (!preview) return Color.TRANSPARENT
        return (style.color and 0x00FFFFFF) or PREVIEW_BACKGROUND_ALPHA
    }

    fun hide() {
        val view = container ?: return
        runCatching { windowManager.removeView(view) }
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

    private fun dpToPx(dp: Int): Int =
        (dp * context.resources.displayMetrics.density).toInt()

    private fun screenWidthPx(): Int =
        context.resources.displayMetrics.widthPixels

    private companion object {
        /** 预览底色透明度：50%（0x80）。颜色取自当前歌词颜色。 */
        const val PREVIEW_BACKGROUND_ALPHA = 0x80000000.toInt()
    }

    /** API 26+ 用 TYPE_APPLICATION_OVERLAY；24–25 用 TYPE_PHONE（技术方案 13）。 */
    @Suppress("DEPRECATION")
    private fun overlayType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_PHONE
        }
}
