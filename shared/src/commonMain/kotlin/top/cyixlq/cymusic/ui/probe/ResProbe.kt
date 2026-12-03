package top.cyixlq.cymusic.ui.probe

import androidx.compose.runtime.Composable
import cymusic.shared.generated.resources.Res
import cymusic.shared.generated.resources.play_all_songs
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ResProbe() {
    val s = stringResource(Res.string.play_all_songs)
    println(s)
}
