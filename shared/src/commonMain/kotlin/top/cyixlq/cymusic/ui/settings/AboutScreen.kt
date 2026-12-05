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
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.about_audio
import top.cyixlq.cymusic.resources.about_audio_title
import top.cyixlq.cymusic.resources.about_copyright
import top.cyixlq.cymusic.resources.about_copyright_title
import top.cyixlq.cymusic.resources.about_data_source
import top.cyixlq.cymusic.resources.about_data_source_title
import top.cyixlq.cymusic.resources.about_title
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
        toolbar = {
            AppToolBar(
                title = stringResource(Res.string.about_title),
                onBack = onBack,
                // 双窗格下左侧列表常驻，返回箭头多余。
                // 页面被单独渲染（截图基线、导航不可达的宿主）时读不到场景作用域，
                // **始终显示返回**：关于页只会从设置页再点进来，是第三栏的**子页**，
                // 不是第三栏的底页。用 `!isDetailPane()` 会在宽屏下把返回藏掉——
                // 而桌面没有系统返回键（Esc 只退全屏），用户就回不到设置页了。
                showBackButton = true,
            )
        },
    ) { contentPadding ->
        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 8.dp,
                // 全局卡片现在对所有非播放页都可见，列表底部要让它。
                bottom = 16.dp + contentPadding.calculateBottomPadding(),
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                AboutSection(
                    stringResource(Res.string.about_data_source_title),
                    stringResource(Res.string.about_data_source),
                )
            }
            item {
                AboutSection(
                    stringResource(Res.string.about_audio_title),
                    stringResource(Res.string.about_audio),
                )
            }
            item {
                AboutSection(
                    stringResource(Res.string.about_copyright_title),
                    stringResource(Res.string.about_copyright),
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

