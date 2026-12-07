package top.cyixlq.cymusic.ui.settings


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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import top.cyixlq.cymusic.data.settings.DesktopLyricStyle
import kotlin.math.roundToInt
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import top.cyixlq.cymusic.ui.LocalCapabilities
import top.cyixlq.cymusic.data.settings.CacheLimit
import top.cyixlq.cymusic.ui.widget.AppToolBar
import top.cyixlq.cymusic.ui.widget.PlayerScaffold
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.navgation.isDetailPane
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.about_title
import top.cyixlq.cymusic.resources.batch_quality_preferred
import top.cyixlq.cymusic.resources.cache_cleared
import top.cyixlq.cymusic.resources.cache_limit_custom
import top.cyixlq.cymusic.resources.cache_limit_gb1
import top.cyixlq.cymusic.resources.cache_limit_gb2
import top.cyixlq.cymusic.resources.cache_limit_gb4
import top.cyixlq.cymusic.resources.cache_limit_gb8
import top.cyixlq.cymusic.resources.cache_limit_mb500
import top.cyixlq.cymusic.resources.cache_limit_off
import top.cyixlq.cymusic.resources.cancel
import top.cyixlq.cymusic.resources.clear_cache_confirm
import top.cyixlq.cymusic.resources.confirm
import top.cyixlq.cymusic.resources.setting_auto_cache
import top.cyixlq.cymusic.resources.setting_cache_limit
import top.cyixlq.cymusic.resources.setting_clear_cache
import top.cyixlq.cymusic.resources.setting_default_quality
import top.cyixlq.cymusic.resources.setting_desktop_lyric
import top.cyixlq.cymusic.resources.setting_desktop_lyric_off
import top.cyixlq.cymusic.resources.setting_desktop_lyric_on
import top.cyixlq.cymusic.resources.setting_group_about
import top.cyixlq.cymusic.resources.setting_group_display
import top.cyixlq.cymusic.resources.setting_group_playback
import top.cyixlq.cymusic.resources.setting_group_source
import top.cyixlq.cymusic.resources.setting_source_platform
import top.cyixlq.cymusic.resources.settings
import top.cyixlq.cymusic.ui.res.qualityLabelOf
import top.cyixlq.cymusic.ui.res.platformLabelOf
import top.cyixlq.cymusic.ui.LocalToaster
import top.cyixlq.cymusic.ui.LocalSettingsPlatform
import top.cyixlq.cymusic.ui.NoopSettingsPlatform
import top.cyixlq.cymusic.ui.appViewModel

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenDesktopLyric: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val platform = LocalSettingsPlatform.current
    val toaster = LocalToaster.current
    val viewModel: SettingsViewModel = appViewModel {
        SettingsViewModel(platform ?: NoopSettingsPlatform)
    }
    val state by viewModel.state.collectAsStateWithLifecycle()

    // 进页面读一次真实缓存占用：ViewModel 构造时先给 0（读盘要时间），
    // 此前没有任何地方调 `refreshSize()`，于是缓存无论多大都显示 0 B。
    // 用 key 包住进入/离开：每次回到设置页都刷新一次（用户可能在别处播放产生了缓存）。
    LaunchedEffect(Unit) { viewModel.refreshSize() }
    val scope = rememberCoroutineScope()
    var showLimitPicker by remember { mutableStateOf(false) }
    var showQualityPicker by remember { mutableStateOf(false) }
    var showBatchQualityPicker by remember { mutableStateOf(false) }
    var showPlatformPicker by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }

    PlayerScaffold(
        modifier = modifier,
        toolbar = {
            AppToolBar(
                title = stringResource(Res.string.settings),
                onBack = onBack,
                // 双窗格下左侧列表常驻，返回箭头多余。
                showBackButton = !isDetailPane(),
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
                SettingsGroup(title = stringResource(Res.string.setting_group_playback)) {
                    SwitchRow(
                        label = stringResource(Res.string.setting_auto_cache),
                        checked = state.cacheEnabled,
                        onCheckedChange = viewModel::setCacheEnabled,
                    )
                    HorizontalDivider()
                    ValueRow(
                        label = stringResource(Res.string.setting_cache_limit),
                        value = cacheLimitLabel(state.cacheLimit, state.customCacheBytes),
                        onClick = { showLimitPicker = true },
                    )
                    HorizontalDivider()
                    ValueRow(
                        label = stringResource(Res.string.setting_default_quality),
                        value = stringResource(qualityLabelOf(state.quality)),
                        onClick = { showQualityPicker = true },
                    )
                    // 批量下载音质只对下载有意义，Std 渠道不显示。
                    if (LocalCapabilities.current.downloadsEnabled) {
                        HorizontalDivider()
                        ValueRow(
                            label = stringResource(Res.string.batch_quality_preferred),
                            value = stringResource(qualityLabelOf(state.batchQuality)),
                            onClick = { showBatchQualityPicker = true },
                        )
                    }
                    HorizontalDivider()
                    ValueRow(
                        label = stringResource(Res.string.setting_clear_cache),
                        value = formatBytes(state.cacheSizeBytes),
                        onClick = { showClearConfirm = true },
                    )
                }
            }
            item {
                SettingsGroup(title = stringResource(Res.string.setting_group_source)) {
                    ValueRow(
                        label = stringResource(Res.string.setting_source_platform),
                        value = stringResource(platformLabelOf(state.platform)),
                        onClick = { showPlatformPicker = true },
                    )
                }
            }
            item {
                SettingsGroup(title = stringResource(Res.string.setting_group_about)) {
                    ValueRow(
                        label = stringResource(Res.string.about_title),
                        value = "",
                        onClick = onOpenAbout,
                    )
                }
            }
            item {
                SettingsGroup(title = stringResource(Res.string.setting_group_display)) {
                    ValueRow(
                        label = stringResource(Res.string.setting_desktop_lyric),
                        value = if (state.desktopLyric) {
                            stringResource(Res.string.setting_desktop_lyric_on)
                        } else {
                            stringResource(Res.string.setting_desktop_lyric_off)
                        },
                        onClick = onOpenDesktopLyric,
                    )
                }
            }
        }
    }

    if (showLimitPicker) {
        ChoiceDialog(
            title = stringResource(Res.string.setting_cache_limit),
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
            title = stringResource(Res.string.setting_default_quality),
            options = top.cyixlq.cymusic.model.bean.AVAILABLE_QUALITIES
                .sortedByDescending { it.ordinal }
                .map { it to stringResource(qualityLabelOf(it)) },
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
            title = stringResource(Res.string.batch_quality_preferred),
            options = top.cyixlq.cymusic.model.bean.AVAILABLE_QUALITIES
                .sortedByDescending { it.ordinal }
                .map { it to stringResource(qualityLabelOf(it)) },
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
            title = stringResource(Res.string.setting_source_platform),
            // 只列出可播放平台（技术方案 9.0）；当前五个平台均可解析播放地址。
            options = top.cyixlq.cymusic.platform.PlatformRegistry.playable
                .map { it to stringResource(platformLabelOf(it)) },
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
            title = { Text(stringResource(Res.string.setting_clear_cache)) },
            text = { Text(stringResource(Res.string.clear_cache_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    showClearConfirm = false
                    scope.launch {
                        viewModel.clearCache()
                        toaster.showRes(Res.string.cache_cleared)
                    }
                }) { Text(stringResource(Res.string.confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text(stringResource(Res.string.cancel))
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
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) }
        },
    )
}

@Composable
private fun cacheLimitLabel(limit: CacheLimit, customBytes: Long): String = when (limit) {
    CacheLimit.OFF -> stringResource(Res.string.cache_limit_off)
    CacheLimit.MB500 -> stringResource(Res.string.cache_limit_mb500)
    CacheLimit.GB1 -> stringResource(Res.string.cache_limit_gb1)
    CacheLimit.GB2 -> stringResource(Res.string.cache_limit_gb2)
    CacheLimit.GB4 -> stringResource(Res.string.cache_limit_gb4)
    CacheLimit.GB8 -> stringResource(Res.string.cache_limit_gb8)
    CacheLimit.CUSTOM -> "${stringResource(Res.string.cache_limit_custom)} · ${formatBytes(customBytes)}"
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
