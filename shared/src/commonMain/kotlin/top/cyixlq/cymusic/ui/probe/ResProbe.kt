package top.cyixlq.cymusic.ui.probe

import androidx.compose.runtime.Composable
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.play_all_songs

/**
 * 探针：验证 `:shared` 生成的 `Res` 可直接在 commonMain 以类型安全方式使用。
 *
 * 之前这里是 `internal` + 默认包名，跨模块（`:app`）拿不到；
 * 现在改成 `publicResClass = true` + 固定包名后，`Res.string.xxx`
 * 在 `:shared` 内部与 `:app` 都可用，IDE 也能点进去看文案。
 */
@Composable
internal fun ResProbe() {
    val s = stringResource(Res.string.play_all_songs)
    println(s)
}
