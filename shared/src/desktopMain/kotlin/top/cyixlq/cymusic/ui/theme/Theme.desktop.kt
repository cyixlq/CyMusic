package top.cyixlq.cymusic.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable

/**
 * 桌面端暂无系统壁纸取色能力，返回 null 退回内置配色。
 *
 * 后续若要做「跟随系统强调色」，可在此读 macOS 的 `NSColor.controlAccentColor`
 * 或 Windows 的 `DwmGetColorizationColor`，共享层无需改动。
 */
@Composable
actual fun platformColorScheme(darkTheme: Boolean): ColorScheme? = null
