package top.cyixlq.cymusic.ui.mylist

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.utils.getString
import top.cyixlq.cymusic.utils.toastShort

/** 歌单名长度上限，与参考 UI 的「12/16」一致。 */
private const val PLAYLIST_NAME_MAX = 16

/**
 * 「新建歌单」页的入参快照。
 *
 * 从「添加到歌单」页进来时会带上要收藏的歌：建完歌单顺手把它们放进去，
 * 用户不需要再点一次。
 */
object CreatePlaylistSnapshot {
    var songs: List<Song> = emptyList()
}

/**
 * 新建歌单页。
 *
 * 只做两件事：填名字、建歌单。名称限长与「导入外部歌单」入口照参考 UI：
 * 计数器跟在输入框下方右侧，导入入口居中放在下方。
 */
@Composable
fun CreatePlaylistScreen(
    onBack: () -> Unit,
    viewModel: PlaylistPickerViewModel = viewModel {
        PlaylistPickerViewModel(CreatePlaylistSnapshot.songs)
    },
    mineViewModel: MineViewModel = viewModel(),
) {
    val songs = remember { CreatePlaylistSnapshot.songs }
    var name by rememberSaveable { mutableStateOf("") }
    var showImport by remember { mutableStateOf(false) }
    val importing by mineViewModel.importing.collectAsStateWithLifecycle()
    val canConfirm = name.isNotBlank()

    // 过场是「新页滑入 + 旧页缩小」，这里必须铺不透明背景，否则会透出上一页。
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    painter = painterResource(R.drawable.outline_arrow_back_24),
                    contentDescription = stringResource(R.string.back),
                )
            }
            Text(
                text = stringResource(R.string.new_playlist),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Center,
            )
            TextButton(
                onClick = {
                    viewModel.createAndAdd(name) { added ->
                        onBack()
                        if (added > 0) {
                            R.string.batch_add_to_playlist.getString().toastShort()
                        }
                    }
                },
                enabled = canConfirm,
            ) {
                Text(text = stringResource(R.string.done))
            }
        }

        TextField(
            value = name,
            onValueChange = { if (it.length <= PLAYLIST_NAME_MAX) name = it },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            placeholder = {
                Text(
                    text = stringResource(R.string.playlist_name_hint),
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            textStyle = MaterialTheme.typography.titleLarge,
            trailingIcon = {
                if (name.isNotEmpty()) {
                    IconButton(onClick = { name = "" }) {
                        Icon(
                            painter = painterResource(R.drawable.baseline_clear_24),
                            contentDescription = stringResource(R.string.clear),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            },
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        )

        // 字数计数靠右，到上限时不再有「还能再输」的错觉。
        Text(
            text = stringResource(R.string.playlist_name_counter, name.length, PLAYLIST_NAME_MAX),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        Spacer(Modifier.size(24.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { showImport = true }
                .padding(vertical = 16.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.import_external_playlist),
                style = MaterialTheme.typography.titleMedium,
            )
            Icon(
                painter = painterResource(R.drawable.ic_chevron_right_24),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
        }
    }

    if (showImport) {
        ImportPlaylistDialog(
            importing = importing,
            onDismiss = { showImport = false },
            onConfirm = { link ->
                mineViewModel.importPlaylist(link) { playlistId ->
                    showImport = false
                    if (playlistId != null) onBack()
                }
            },
        )
    }
}
