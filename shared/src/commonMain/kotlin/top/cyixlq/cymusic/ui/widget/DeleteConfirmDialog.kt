package top.cyixlq.cymusic.ui.widget

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import top.cyixlq.cymusic.ui.res.UiStrings
import top.cyixlq.cymusic.ui.res.uiIcon
import top.cyixlq.cymusic.ui.res.uiString

/**
 * 删除确认框（本地歌曲与下载任务共用）。
 *
 * 默认只删列表记录，勾选「同时删除本地文件」才连文件一起删——
 * 删文件不可恢复，必须让用户显式勾选，不能靠默认值。
 *
 * [canDeleteFile] 为 false 时不显示勾选项（例如排队中的下载任务还没有文件）。
 */
@Composable
fun DeleteConfirmDialog(
    title: String = uiString(UiStrings.Key.DELETE),
    message: String = uiString(UiStrings.Key.DELETE_CONFIRM_MESSAGE),
    canDeleteFile: Boolean = true,
    onDismiss: () -> Unit,
    onConfirm: (deleteFile: Boolean) -> Unit,
) {
    var deleteFile by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = title) },
        text = {
            androidx.compose.foundation.layout.Column {
                Text(text = message)
                if (canDeleteFile) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            // 整行可点，不必精确点到小方框。
                            .clickable { deleteFile = !deleteFile },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Checkbox(checked = deleteFile, onCheckedChange = { deleteFile = it })
                        Text(
                            text = uiString(UiStrings.Key.DELETE_CONFIRM_WITH_FILE),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(deleteFile) }) {
                Text(text = uiString(UiStrings.Key.DELETE))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = uiString(UiStrings.Key.CANCEL))
            }
        },
    )
}
