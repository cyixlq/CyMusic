package top.cyixlq.cymusic.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val DarkColorScheme = darkColorScheme(
    primary = Purple80,
    secondary = PurpleGrey80,
    tertiary = Pink80,
)

private val LightColorScheme = lightColorScheme(
    primary = Purple40,
    secondary = PurpleGrey40,
    tertiary = Pink40,
)

/**
 * 应用主题，三端共用。
 *
 * 动态取色（Material You）由各平台通过 [platformColorScheme] 提供：
 * Android 12+ 读取系统壁纸色，桌面返回 null 退回内置配色。
 */
@Composable
fun CyMusicTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val dynamic = if (dynamicColor) platformColorScheme(darkTheme) else null
    val colorScheme = dynamic ?: if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content,
    )
}

/** 平台动态配色；不支持时返回 null，由 [CyMusicTheme] 退回内置配色。 */
@Composable
expect fun platformColorScheme(darkTheme: Boolean): ColorScheme?
