package top.cyixlq.cymusic.update

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.cancel
import top.cyixlq.cymusic.resources.update_check_failed_message
import top.cyixlq.cymusic.resources.update_check_failed_title
import top.cyixlq.cymusic.resources.update_found_title
import top.cyixlq.cymusic.resources.update_join_group
import top.cyixlq.cymusic.resources.update_no
import top.cyixlq.cymusic.resources.update_yes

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
                        stringResource(Res.string.update_found_title, result.version),
                    )
                },
                text = { Text(result.desc) },
                confirmButton = {
                    TextButton(onClick = { onUpdate(result.url) }) {
                        Text(stringResource(Res.string.update_join_group))
                    }
                },
                // must=true 时不显示取消按钮。
                dismissButton = {
                    if (!result.must) {
                        TextButton(onClick = onDismiss) {
                            Text(stringResource(Res.string.cancel))
                        }
                    }
                },
            )
        }

        UpdateCheckResult.CheckFailed -> {
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text(stringResource(Res.string.update_check_failed_title)) },
                text = { Text(stringResource(Res.string.update_check_failed_message)) },
                confirmButton = {
                    TextButton(onClick = { onUpdate(FALLBACK_GROUP_URL) }) {
                        Text(stringResource(Res.string.update_yes))
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(Res.string.update_no))
                    }
                },
            )
        }

        UpdateCheckResult.UpToDate -> Unit
    }
}

/**
 * 检查更新失败时引导用户去加群查看的固定链接。
 *
 * UpdateChecker（Android 的版本检查实现）也用它，所以放在这里做单一来源。
 */
const val FALLBACK_GROUP_URL =
    "mqqopensdkapi://bizAgent/qm/qr?url=http%3A%2F%2Fqm.qq.com%2Fcgi-bin%2Fqm%2Fqr%3Ffrom%3Dapp%26p%3Dandroid%26jump_from%3Dwebapi%26k%3D2H-z3dLpYuUVv8JoNR4XISbyjRcbZTlw"
