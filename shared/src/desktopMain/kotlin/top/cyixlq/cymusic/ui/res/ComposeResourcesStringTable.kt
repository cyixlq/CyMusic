package top.cyixlq.cymusic.ui.res

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.allDrawableResources
import top.cyixlq.cymusic.resources.allStringResources

/**
 * 桌面端的文案表 / 图标表：直接用 Compose Resources 生成的 `Res`。
 *
 * **不再是 250+ 条手写 `when` 映射**。官方生成了
 * `Res.allStringResources: Map<String, StringResource>` 与
 * `Res.allDrawableResources: Map<String, DrawableResource>`，
 * 按资源名直接查表即可——新增文案只改 `strings.xml`，
 * 不用再同步两份手写映射（此前两边各 257 条，漏一条就把 key 名显示到界面上）。
 *
 * 查不到时 `error()`：宁可当场炸，也不要静默显示成 `tab_playlists`。
 */
object ComposeResourcesStringTable : StringTable {
    @Composable
    override fun string(name: String): String = stringResource(resourceOf(name))

    @Composable
    override fun string(name: String, vararg args: Any): String =
        stringResource(resourceOf(name), *args)

    private fun resourceOf(name: String): StringResource =
        Res.allStringResources[name] ?: error("未映射的文案: $name")
}

object ComposeResourcesIconTable : IconTable {
    @Composable
    override fun icon(name: String): Painter {
        val resource: DrawableResource =
            Res.allDrawableResources[name] ?: error("未映射的图标: $name")
        return painterResource(resource)
    }
}
