package top.cyixlq.cymusic.ui.batch

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import top.cyixlq.cymusic.R

/**
 * 批量换源的进度 / 结果对话框。
 *
 * 换源没有「用户逐首挑选」这一层，所以进度必须看得见：全选几百首时
 * 界面只显示一个转圈会让人以为卡死。这里显示「已处理 / 总数」，
 * 完成后在同一个对话框里给成功、未找到、跳过的三段汇总。
 */
@Composable
internal fun BatchSwitchDialog(
    running: Boolean,
    processed: Int,
    total: Int,
    switched: Int,
    notFound: Int,
    skipped: Int,
    notFoundNames: List<String>,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!running) onDismiss() },
        title = { Text(text = stringResource(R.string.batch_switch_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (running) {
                    Text(
                        text = stringResource(R.string.batch_switch_running, processed, total),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    // 进度分母为 0 时给一个固定进度，避免出现 NaN。
                    val progress = if (total > 0) processed.toFloat() / total else 0f
                    LinearProgressIndicator(
                        progress = { progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Text(
                        text = stringResource(
                            R.string.batch_switch_result,
                            switched,
                            notFound,
                            if (skipped > 0) {
                                stringResource(R.string.batch_switch_result_skipped, skipped)
                            } else {
                                ""
                            },
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (notFoundNames.isNotEmpty()) {
                        Spacer(Modifier.width(0.dp))
                        Text(
                            text = stringResource(R.string.batch_switch_not_found_title),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        // 只列前若干首：几百首的失败清单没人会逐条读，详情在日志里。
                        notFoundNames.take(MAX_LISTED).forEach { name ->
                            Text(
                                text = "· $name",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (notFoundNames.size > MAX_LISTED) {
                            Text(
                                text = "…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (!running) {
                TextButton(onClick = onDismiss) {
                    Text(text = stringResource(R.string.batch_close))
                }
            }
        },
    )
}

/** 结果里最多列出的失败歌名数。 */
private const val MAX_LISTED = 5
