package top.cyixlq.cymusic.ui.settings

import android.content.Context

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import top.cyixlq.cymusic.data.AppContainer
import top.cyixlq.cymusic.data.settings.DesktopLyricStyle
import kotlin.math.roundToInt
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import top.cyixlq.cymusic.ChannelConfig
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.data.settings.CacheLimit
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.ui.widget.AppToolBar
import top.cyixlq.cymusic.ui.widget.PLAYER_CARD_RESERVED_HEIGHT
import top.cyixlq.cymusic.ui.widget.PlayerScaffold
import top.cyixlq.cymusic.utils.getString
import top.cyixlq.cymusic.utils.toastShort

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenDesktopLyric: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val appContext = context.applicationContext
    val viewModel: SettingsViewModel = viewModel {
        SettingsViewModel(appContext, AppContainer.desktopLyric(appContext))
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var showLimitPicker by remember { mutableStateOf(false) }
    var showQualityPicker by remember { mutableStateOf(false) }
    var showBatchQualityPicker by remember { mutableStateOf(false) }
    var showPlatformPicker by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }

    PlayerScaffold(
        modifier = modifier,
        // 设置页不需要迷你播放器。
        showPlayer = false,
        toolbar = {
            AppToolBar(
                title = stringResource(R.string.settings),
                onBack = onBack,
            )
        },
    ) { _ ->
        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 8.dp,
                bottom = 16.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SettingsGroup(title = stringResource(R.string.setting_group_playback)) {
                    SwitchRow(
                        label = stringResource(R.string.setting_auto_cache),
                        checked = state.cacheEnabled,
                        onCheckedChange = viewModel::setCacheEnabled,
                    )
                    HorizontalDivider()
                    ValueRow(
                        label = stringResource(R.string.setting_cache_limit),
                        value = cacheLimitLabel(state.cacheLimit, state.customCacheBytes),
                        onClick = { showLimitPicker = true },
                    )
                    HorizontalDivider()
                    ValueRow(
                        label = stringResource(R.string.setting_default_quality),
                        value = stringResource(qualityLabel(state.quality)),
                        onClick = { showQualityPicker = true },
                    )
                    // 批量下载音质只对下载有意义，Std 渠道不显示。
                    if (ChannelConfig.downloadsEnabled) {
                        HorizontalDivider()
                        ValueRow(
                            label = stringResource(R.string.batch_quality_preferred),
                            value = stringResource(qualityLabel(state.batchQuality)),
                            onClick = { showBatchQualityPicker = true },
                        )
                    }
                    HorizontalDivider()
                    ValueRow(
                        label = stringResource(R.string.setting_clear_cache),
                        value = formatBytes(state.cacheSizeBytes),
                        onClick = { showClearConfirm = true },
                    )
                }
            }
            item {
                SettingsGroup(title = stringResource(R.string.setting_group_source)) {
                    ValueRow(
                        label = stringResource(R.string.setting_source_platform),
                        value = stringResource(platformLabel(state.platform)),
                        onClick = { showPlatformPicker = true },
                    )
                }
            }
            item {
                SettingsGroup(title = stringResource(R.string.setting_group_about)) {
                    ValueRow(
                        label = stringResource(R.string.about_title),
                        value = "",
                        onClick = onOpenAbout,
                    )
                }
            }
            item {
                SettingsGroup(title = stringResource(R.string.setting_group_display)) {
                    ValueRow(
                        label = stringResource(R.string.setting_desktop_lyric),
                        value = if (state.desktopLyric) stringResource(R.string.setting_desktop_lyric_on) else stringResource(R.string.setting_desktop_lyric_off),
                        onClick = onOpenDesktopLyric,
                    )
                }
            }
        }
    }

    if (showLimitPicker) {
        ChoiceDialog(
            title = stringResource(R.string.setting_cache_limit),
            options = CacheLimit.entries.map { it to cacheLimitLabel(it, state.customCacheBytes) },
            selected = state.cacheLimit,
            onDismiss = { showLimitPicker = false },
            onSelect = { limit ->
                viewModel.setCacheLimit(limit)
                showLimitPicker = false
            },
        )
    }

    if (showQualityPicker) {
        ChoiceDialog(
            title = stringResource(R.string.setting_default_quality),
            options = top.cyixlq.cymusic.model.bean.AVAILABLE_QUALITIES
                .sortedByDescending { it.ordinal }
                .map { it to stringResource(qualityLabel(it)) },
            selected = state.quality,
            onDismiss = { showQualityPicker = false },
            onSelect = { quality ->
                viewModel.setQuality(quality)
                showQualityPicker = false
            },
        )
    }

    if (showBatchQualityPicker) {
        ChoiceDialog(
            title = stringResource(R.string.batch_quality_preferred),
            options = top.cyixlq.cymusic.model.bean.AVAILABLE_QUALITIES
                .sortedByDescending { it.ordinal }
                .map { it to stringResource(qualityLabel(it)) },
            selected = state.batchQuality,
            onDismiss = { showBatchQualityPicker = false },
            onSelect = { quality ->
                viewModel.setBatchQuality(quality)
                showBatchQualityPicker = false
            },
        )
    }

    if (showPlatformPicker) {
        ChoiceDialog(
            title = stringResource(R.string.setting_source_platform),
            // 只列出可播放平台（技术方案 9.0）；当前五个平台均可解析播放地址。
            options = top.cyixlq.cymusic.platform.PlatformRegistry.playable
                .map { it to stringResource(platformLabel(it)) },
            selected = state.platform,
            onDismiss = { showPlatformPicker = false },
            onSelect = { platform ->
                viewModel.setPlatform(platform)
                showPlatformPicker = false
            },
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text(stringResource(R.string.setting_clear_cache)) },
            text = { Text(stringResource(R.string.clear_cache_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    showClearConfirm = false
                    scope.launch {
                        viewModel.clearCache()
                        R.string.cache_cleared.getString().toastShort()
                    }
                }) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun SettingsGroup(title: String, content: @Composable () -> Unit) {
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
            Column { content() }
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ValueRow(label: String, value: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun <T> ChoiceDialog(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onDismiss: () -> Unit,
    onSelect: (T) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEach { (value, label) ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { onSelect(value) }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = value == selected, onClick = { onSelect(value) })
                        Text(text = label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

private fun qualityLabel(quality: top.cyixlq.cymusic.model.bean.Quality): Int = when (quality) {
    top.cyixlq.cymusic.model.bean.Quality.FLAC24, top.cyixlq.cymusic.model.bean.Quality.FLAC -> R.string.quality_flac
    top.cyixlq.cymusic.model.bean.Quality.K320 -> R.string.quality_320k
    top.cyixlq.cymusic.model.bean.Quality.K128 -> R.string.quality_128k
}

private fun platformLabel(platform: Platform): Int = when (platform) {
    // 本地不是可选音源，进不了设置页的可选项；这里仅为穷尽分支。
    Platform.LOCAL -> R.string.local_music
    Platform.KW -> R.string.platform_kw
    Platform.KG -> R.string.platform_kg
    Platform.TX -> R.string.platform_tx
    Platform.WY -> R.string.platform_wy
    Platform.MG -> R.string.platform_mg
}

@Composable
private fun cacheLimitLabel(limit: CacheLimit, customBytes: Long): String = when (limit) {
    CacheLimit.OFF -> stringResource(R.string.cache_limit_off)
    CacheLimit.MB500 -> stringResource(R.string.cache_limit_mb500)
    CacheLimit.GB1 -> stringResource(R.string.cache_limit_gb1)
    CacheLimit.GB2 -> stringResource(R.string.cache_limit_gb2)
    CacheLimit.GB4 -> stringResource(R.string.cache_limit_gb4)
    CacheLimit.GB8 -> stringResource(R.string.cache_limit_gb8)
    CacheLimit.CUSTOM -> "${stringResource(R.string.cache_limit_custom)} · ${formatBytes(customBytes)}"
}

internal fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val units = listOf("B", "KB", "MB", "GB")
    var value = bytes.toDouble()
    var index = 0
    while (value >= 1024 && index < units.lastIndex) {
        value /= 1024
        index++
    }
    return if (index == 0) "${bytes} B" else "%.1f %s".format(value, units[index])
}
