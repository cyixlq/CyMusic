package top.cyixlq.cymusic.ui.res

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.painter.Painter

/**
 * 共享 UI 的文案与图标来源。
 *
 * key 是字符串（等于 Android 的 `R.string` / `R.drawable` 名称），不是枚举：
 * 全项目有 200+ 条文案，枚举会让这个文件变成常量清单。
 *
 * 两端各自实现映射：
 * - Android：`R.string.xxx` / `R.drawable.xxx`
 * - 桌面：Compose Resources 的 `Res.string.xxx` / `Res.drawable.xxx`
 *
 * **映射必须用 `error()` 兜底**，不要静默返回 key 本身——否则漏映射会在真机上
 * 显示成 `play_all_songs` 这种，而测试全绿。
 */
object UiStrings

fun interface StringTable {
    @Composable
    fun string(name: String): String
}

fun interface IconTable {
    @Composable
    fun icon(name: String): Painter
}

object UiStringsProvider {
    @Volatile private var strings: StringTable? = null
    @Volatile private var icons: IconTable? = null

    fun install(strings: StringTable, icons: IconTable) {
        this.strings = strings
        this.icons = icons
    }

    fun strings(): StringTable = strings ?: FallbackStringTable
    fun icons(): IconTable = icons ?: FallbackIconTable
}

private val FallbackStringTable = StringTable { name -> name }
private val FallbackIconTable = IconTable { _ ->
    androidx.compose.ui.graphics.painter.ColorPainter(androidx.compose.ui.graphics.Color.Transparent)
}

val LocalStringTable = staticCompositionLocalOf { UiStringsProvider.strings() }
val LocalIconTable = staticCompositionLocalOf { UiStringsProvider.icons() }

@Composable
fun uiString(name: String): String = LocalStringTable.current.string(name)

@Composable
fun uiIcon(name: String): Painter = LocalIconTable.current.icon(name)