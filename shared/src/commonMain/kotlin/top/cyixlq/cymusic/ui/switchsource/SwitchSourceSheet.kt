package top.cyixlq.cymusic.ui.switchsource

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.SheetValue.Expanded
import androidx.compose.material3.SheetValue.Hidden
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.home_retry
import top.cyixlq.cymusic.resources.switch_source
import top.cyixlq.cymusic.resources.switch_source_confirm
import top.cyixlq.cymusic.resources.switch_source_done
import top.cyixlq.cymusic.resources.switch_source_empty
import top.cyixlq.cymusic.resources.switch_source_failed
import top.cyixlq.cymusic.resources.switch_source_searching
import top.cyixlq.cymusic.resources.switch_source_subtitle
import top.cyixlq.cymusic.ui.LocalPlaybackUi
import top.cyixlq.cymusic.ui.LocalToaster
import top.cyixlq.cymusic.ui.appViewModel

/**
 * 换源弹窗（对标 lx-music 的 `MusicToggleModal`）。
 *
 * 结构：页签（可用平台）→ 该平台的匹配结果 → 底部固定「原曲 → 换成」对照 + 确认按钮。
 * 页签顺序就是匹配结果里平台的顺序，第一个平台默认选中并且默认选中它的第一首。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwitchSourceSheet(
    song: Song,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    playlistId: Long? = null,
) {
    // 播放能力从组合里读：`appViewModel` 的工厂 lambda 不是可组合的，读不了
    // CompositionLocal，所以先取值再传进构造函数。ViewModel 本身不再接 `Toaster`
    // ——提示由本页交给 Sonner（见下）。
    val playback = LocalPlaybackUi.current
    val viewModel: SwitchSourceViewModel =
        appViewModel(key = "switch:${song.platform.id}:${song.id}") { deps ->
            SwitchSourceViewModel(
                origin = song,
                playlistId = playlistId,
                switcher = deps.sourceSwitcher,
                library = deps.library,
                playback = playback,
            )
        }
    val toaster = LocalToaster.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val sheetState = rememberBottomSheetState(initialValue = Hidden, enabledValues = setOf(Hidden, Expanded))

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = modifier,
    ) {
        Text(
            text = stringResource(Res.string.switch_source),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 4.dp),
        )
        Text(
            text = stringResource(Res.string.switch_source_subtitle, song.name, song.artist),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
        )

        when {
            state.loading -> Box(
                modifier = Modifier.fillMaxWidth().height(200.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(
                        text = stringResource(Res.string.switch_source_searching),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            state.error -> Box(
                modifier = Modifier.fillMaxWidth().height(200.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = stringResource(Res.string.switch_source_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = { viewModel.load(refresh = true) }) {
                        Text(text = stringResource(Res.string.home_retry))
                    }
                }
            }
            else -> SourceCandidatePicker(
                origin = song,
                groups = state.groups,
                picked = state.picked,
                selectedPlatform = state.selected,
                onSelectPlatform = viewModel::selectPlatform,
                onPick = viewModel::pick,
            )
        }

        Button(
            onClick = {
                viewModel.confirm { ok ->
                    if (ok) {
                        toaster.showRes(Res.string.switch_source_done)
                        onDismiss()
                    } else {
                        toaster.showRes(Res.string.switch_source_failed)
                    }
                }
            },
            enabled = state.picked != null,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Text(text = stringResource(Res.string.switch_source_confirm))
        }
        Spacer(modifier = Modifier.height(8.dp))
    }
}
