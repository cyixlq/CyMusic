package top.cyixlq.cymusic.ui.res

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.painter.Painter

/**
 * 共享 UI 组件的文案与图标来源。
 *
 * **为什么是组合本地而不是 Compose Resources**：
 * AGP 9 的 `com.android.kotlin.multiplatform.library` 尚未打通 Compose 资源的 Android 管线——
 * commonMain 的 `composeResources` 不进 AAR 的 assets，
 * `copyAndroidMainComposeResourcesToAndroidAssets` 执行时因 `outputDirectory` 未配置直接失败，
 * androidMain/res 也不生成 `R`（`R.txt` 为空）。
 *
 * 因此改为运行期注入：
 * - Android：`CyMusicApp` 在启动时用 `R.string.*` / `R.drawable.*` 装配。
 * - 桌面：`main` 用 Compose Resources 装配。
 *
 * 共享组件只认 [UiStrings.Key] / [UiStrings.Icon] 这两个枚举，与资源系统解耦。
 */
object UiStrings {

    /** 共享组件会用到的全部文案键。 */
    enum class Key {
        BACK, CANCEL, CLEAR, DELETE, SEARCH,
        PLAY_ALL_SONGS, NO_LYRIC, TOGGLE_PLAY_MODE, BATCH_MODE,
        DELETE_CONFIRM_MESSAGE, DELETE_CONFIRM_WITH_FILE,
    }

    /** 共享组件会用到的全部图标键。 */
    enum class Icon {
        PLAY_CIRCLE_FILL, ARROW_BACK, CHECKLIST, REORDER,
        REPEAT, REPEAT_ONE, SHUFFLE, SEARCH, CLEAR,
    }
}

/** 由平台提供的文案表。 */
fun interface StringTable {
    @Composable
    fun string(key: UiStrings.Key): String
}

/** 由平台提供的图标表。 */
fun interface IconTable {
    @Composable
    fun icon(key: UiStrings.Icon): Painter
}

/**
 * 进程级的兜底表。
 *
 * 平台入口（Android 的 `CyMusicApp`、桌面的 `main`、以及 Robolectric 测试的
 * `@Before`）调用 [install] 装入真实实现；Compose 树顶层的
 * `CompositionLocalProvider` 仍然是首选，这里的全局值只是让
 * 「直接 setContent { 某组件 }」这种写法也能拿到正确文案，而不必层层包裹。
 *
 * 未安装时退化为键名 / 透明图标——界面能渲染，不会崩。
 */
object UiStringsProvider {

    @Volatile
    private var strings: StringTable? = null

    @Volatile
    private var icons: IconTable? = null

    fun install(strings: StringTable, icons: IconTable) {
        this.strings = strings
        this.icons = icons
    }

    fun strings(): StringTable = strings ?: FallbackStringTable
    fun icons(): IconTable = icons ?: FallbackIconTable
}

private val FallbackStringTable = StringTable { key -> key.name }

private val FallbackIconTable = IconTable { _ ->
    androidx.compose.ui.graphics.painter.ColorPainter(androidx.compose.ui.graphics.Color.Transparent)
}

val LocalStringTable = staticCompositionLocalOf { UiStringsProvider.strings() }
val LocalIconTable = staticCompositionLocalOf { UiStringsProvider.icons() }

/** 取文案。 */
@Composable
fun uiString(key: UiStrings.Key): String = LocalStringTable.current.string(key)

/** 取图标。 */
@Composable
fun uiIcon(key: UiStrings.Icon): Painter = LocalIconTable.current.icon(key)
