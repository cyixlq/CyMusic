package top.cyixlq.cymusic.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.ui.widget.AppToolBar
import top.cyixlq.cymusic.ui.widget.PlayerScaffold

/**
 * 关于与使用声明（Q17）。
 *
 * 文案说明数据来源为非官方接口、音频由内置音源插件解析、版权数据归原权利人所有，
 * 并给出对标项目的 Apache-2.0 署名。最终文案需法务确认（需求 R5、技术方案 14）。
 */
@Composable
fun AboutScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PlayerScaffold(
        modifier = modifier,
        // 关于页同样不展示迷你播放器。
        showPlayer = false,
        toolbar = {
            AppToolBar(
                title = stringResource(R.string.about_title),
                onBack = onBack,
            )
        },
    ) { _ ->
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { AboutSection(stringResource(R.string.about_data_source_title), stringResource(R.string.about_data_source)) }
            item { AboutSection(stringResource(R.string.about_audio_title), stringResource(R.string.about_audio)) }
            item { AboutSection(stringResource(R.string.about_copyright_title), stringResource(R.string.about_copyright)) }
            item {
                AboutSection(
                    stringResource(R.string.about_license_title),
                    stringResource(R.string.about_license),
                )
            }
            item {
                Text(
                    text = stringResource(R.string.about_version, BuildConfigCompat.versionName),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, top = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun AboutSection(title: String, body: String) {
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
        )
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(16.dp),
            )
        }
        HorizontalDivider(modifier = Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.surfaceVariant)
    }
}

/** 版本号在运行时从 `BuildConfig` 读取；单独包一层便于在 Robolectric 之外复用。 */
internal object BuildConfigCompat {
    val versionName: String
        get() = top.cyixlq.cymusic.BuildConfig.VERSION_NAME
}
