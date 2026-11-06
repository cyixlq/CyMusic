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
            ellipsize = android.text.TextUtils.TruncateAt.END
            this.text = ""
        }
        val root = android.widget.FrameLayout(context).apply {
            setBackgroundColor(if (previewBackground) PREVIEW_BACKGROUND else Color.TRANSPARENT)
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
            y = visibleY(style.yDp, previewBackground)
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
     * 设置页调节外观时临时加一层半透明黑底，便于看清歌词位置与颜色；
     * 退出设置后恢复透明，正常播放时不影响观看。
     */
    fun setPreviewBackground(enabled: Boolean) {
        previewBackground = enabled
        rootView?.setBackgroundColor(if (enabled) PREVIEW_BACKGROUND else Color.TRANSPARENT)
        applyStyle()
    }

    private fun applyStyle() {
        val view = container ?: return
        val layoutParams = params ?: return
        lyricView?.apply {
            setTextColor(style.color)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, style.fontSizeSp.toFloat())
        }
        layoutParams.width = minOf(dpToPx(style.widthDp), screenWidthPx())
        layoutParams.x = dpToPx(style.xDp)
        layoutParams.y = visibleY(style.yDp, previewBackground)
        runCatching { windowManager.updateViewLayout(view, layoutParams) }
    }

    /**
     * 悬浮窗顶边的像素 y：预览时临时下移以避开设置页工具栏，但结果永远不小于 0，
     * 防止窗口被移出屏幕顶部后只在预览时可见（已出现过 y=-58dp 导致退出设置页后消失的问题）。
     */
    private fun visibleY(yDp: Int, preview: Boolean): Int {
        val offset = if (preview) dpToPx(PREVIEW_Y_OFFSET_DP) else 0
        return (dpToPx(yDp.coerceAtLeast(0)) + offset).coerceAtLeast(0)
    }

    fun hide() {
        val view = container ?: return
        runCatching { windowManager.removeView(view) }
        container = null
        rootView = null
        params = null
        lyricView = null
    }

    fun setLyric(text: String) {
        lyricView?.text = text
    }

    private fun dpToPx(dp: Int): Int =
        (dp * context.resources.displayMetrics.density).toInt()

    private fun screenWidthPx(): Int =
        context.resources.displayMetrics.widthPixels

    private companion object {
        /** 设置页预览用的半透明黑底。 */
        const val PREVIEW_BACKGROUND = 0x78000000

        /** 预览时相对配置位置下移的偏移，避开标题栏。 */
        const val PREVIEW_Y_OFFSET_DP = 64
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
