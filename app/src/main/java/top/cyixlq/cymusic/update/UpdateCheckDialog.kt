package top.cyixlq.cymusic.update

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import top.cyixlq.cymusic.R

/**
 * 检查更新弹框。
 *
 * 两种形态：
 * - [UpdateCheckResult.UpdateAvailable]：标题「发现新版本 {version}」，内容为 desc，
 *   底部「取消」+「加群更新」。`must=true` 时不可取消：不显示取消按钮，点空白也不消失。
 * - [UpdateCheckResult.CheckFailed]：标题「自动检测更新失败」，内容为「是否加群查看是否有新版本？」，
 *   底部「否」+「是」，「是」跳转固定 QQ 群链接。
 *
 * [onUpdate] 由调用方接到 Activity 的 `startActivity(Intent.ACTION_VIEW, url)`。
 */
@Composable
fun UpdateCheckDialog(
    result: UpdateCheckResult,
    onDismiss: () -> Unit,
    onUpdate: (url: String) -> Unit,
) {
    when (result) {
        is UpdateCheckResult.UpdateAvailable -> {
            AlertDialog(
                // must=true 时点空白不消失。
                onDismissRequest = { if (!result.must) onDismiss() },
                title = {
                    Text(
                        stringResource(
                            R.string.update_found_title,
                            result.version,
                        ),
                    )
                },
                text = { Text(result.desc) },
                confirmButton = {
                    TextButton(onClick = { onUpdate(result.url) }) {
                        Text(stringResource(R.string.update_join_group))
                    }
                },
                // must=true 时不显示取消按钮。
                dismissButton = {
                    if (!result.must) {
                        TextButton(onClick = onDismiss) {
                            Text(stringResource(R.string.cancel))
                        }
                    }
                },
            )
        }

        UpdateCheckResult.CheckFailed -> {
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text(stringResource(R.string.update_check_failed_title)) },
                text = { Text(stringResource(R.string.update_check_failed_message)) },
                confirmButton = {
                    TextButton(onClick = { onUpdate(UpdateChecker.FALLBACK_GROUP_URL) }) {
                        Text(stringResource(R.string.update_yes))
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.update_no))
                    }
                },
            )
        }

        UpdateCheckResult.UpToDate -> Unit
    }
}
