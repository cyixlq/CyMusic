package top.cyixlq.cymusic.ui.mylist

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.cancel
import top.cyixlq.cymusic.resources.confirm
import top.cyixlq.cymusic.resources.import_playlist
import top.cyixlq.cymusic.resources.import_playlist_hint
import top.cyixlq.cymusic.resources.importing_playlist

/**
 * 导入歌单对话框：只让用户填链接，平台与歌单 ID 由解析器推断。
 *
 * 导入要拉整张在线歌单，耗时可能较长，因此导入中禁用按钮并显示进度。
 */
@Composable
internal fun ImportPlaylistDialog(
    importing: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (link: String) -> Unit,
) {
    var link by remember { mutableStateOf("") }
    val canConfirm = link.isNotBlank() && !importing
    AlertDialog(
        onDismissRequest = { if (!importing) onDismiss() },
        title = { Text(text = stringResource(Res.string.import_playlist)) },
        text = {
            Column {
                OutlinedTextField(
                    value = link,
                    onValueChange = { link = it },
                    singleLine = true,
                    enabled = !importing,
                    label = { Text(text = stringResource(Res.string.import_playlist_hint)) },
                )
                if (importing) {
                    CircularProgressIndicator(
                        modifier = Modifier.padding(top = 12.dp),
                        strokeWidth = 2.dp,
                    )
                    Text(
                        text = stringResource(Res.string.importing_playlist),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(link) },
                enabled = canConfirm,
            ) {
                Text(text = stringResource(Res.string.confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !importing) {
                Text(text = stringResource(Res.string.cancel))
            }
        },
    )
}
