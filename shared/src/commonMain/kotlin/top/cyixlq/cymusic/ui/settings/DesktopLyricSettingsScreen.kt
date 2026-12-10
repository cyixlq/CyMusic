package top.cyixlq.cymusic.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt
import top.cyixlq.cymusic.data.settings.DesktopLyricStyle
import top.cyixlq.cymusic.ui.widget.AppToolBar
import top.cyixlq.cymusic.ui.widget.PlayerScaffold
import top.cyixlq.cymusic.ui.LocalToaster
import top.cyixlq.cymusic.ui.LocalSettingsPlatform
import top.cyixlq.cymusic.ui.NoopSettingsPlatform
import top.cyixlq.cymusic.ui.appViewModel
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.desktop_lyric_blue
import top.cyixlq.cymusic.resources.desktop_lyric_color
import top.cyixlq.cymusic.resources.desktop_lyric_font_size
import top.cyixlq.cymusic.resources.desktop_lyric_green
import top.cyixlq.cymusic.resources.desktop_lyric_need_permission
import top.cyixlq.cymusic.resources.desktop_lyric_position_x
import top.cyixlq.cymusic.resources.desktop_lyric_position_y
import top.cyixlq.cymusic.resources.desktop_lyric_red
import top.cyixlq.cymusic.resources.desktop_lyric_width
import top.cyixlq.cymusic.resources.setting_desktop_lyric
import top.cyixlq.cymusic.resources.value_percent
import top.cyixlq.cymusic.resources.value_sp

/** 状态栏歌词二级设置：开关、宽度、字号、位置与颜色（RGB 自由配色）。 */
@Composable
fun DesktopLyricSettingsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val platform = LocalSettingsPlatform.current
    val toaster = LocalToaster.current
    val viewModel: SettingsViewModel = appViewModel {
        SettingsViewModel(platform ?: NoopSettingsPlatform)
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val style = state.lyricStyle

    // 进入设置页只同步一次外观；背景不常驻，拖动滑块时才短暂亮起。
    DisposableEffect(state.desktopLyric) {
        if (state.desktopLyric) platform?.enterLyricPreview(style)
        onDispose { platform?.exitLyricPreview() }
    }
    // 任意外观滑块变化都要亮背景（含颜色三通道），500ms 后自动消失。
    // 显式标注 `() -> Unit`：不标的话 lambda 推断成 `() -> Unit?`
    // （`platform?.xxx()` 的返回值），调用处的返回值会被静默丢弃并触发
    // 「Unused return value of 'invoke'」警告。
    val flashPreview: () -> Unit = { platform?.flashLyricPreviewBackground() }

    PlayerScaffold(
        modifier = modifier,
        toolbar = {
            AppToolBar(
                title = stringResource(Res.string.setting_desktop_lyric),
                onBack = onBack,
                // 双窗格下左侧列表常驻，返回箭头多余。
                // 同上：状态栏歌词页只会从设置页进，是第三栏的子页，必须能返回。
                showBackButton = true,
            )
        },
    ) { contentPadding ->
        LazyColumn(
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 8.dp,
                // 全局卡片现在对所有非播放页都可见，列表底部要让它。
                bottom = 16.dp + contentPadding.calculateBottomPadding(),
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column {
                        SwitchRow(
                            label = stringResource(Res.string.setting_desktop_lyric),
                            checked = state.desktopLyric,
                            onCheckedChange = { enabled ->
                                when {
                                    !enabled -> viewModel.setDesktopLyric(false)
                                    viewModel.canDrawOverlays() -> viewModel.setDesktopLyric(true)
                                    else -> {
                                        // 未授权：引导到系统设置；拒绝后开关保持关闭（Q12）。
                                        platform?.openOverlayPermissionSettings()
                                        toaster.showRes(Res.string.desktop_lyric_need_permission)
                                    }
                                }
                            },
                        )
                    }
                }
            }

            if (state.desktopLyric) {
                item {
                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column {
                            // 宽度、水平、垂直全部用百分比：横竖屏都以当前屏幕宽度为 100%，
                            // 转屏后按新尺寸自动换算，用户设置的数字不会再被后台改动。
                            SliderRow(
                                label = stringResource(Res.string.desktop_lyric_width),
                                valueText = stringResource(Res.string.value_percent, style.widthPercent),
                                value = style.widthPercent.toFloat(),
                                range = DesktopLyricStyle.MIN_WIDTH_PERCENT..DesktopLyricStyle.MAX_WIDTH_PERCENT,
                                onValueChange = { value ->
                                    viewModel.setLyricStyle(style.copy(widthPercent = value.roundToInt()))
                                    flashPreview()
                                },
                            )
                            HorizontalDivider()
                            SliderRow(
                                label = stringResource(Res.string.desktop_lyric_font_size),
                                valueText = stringResource(Res.string.value_sp, style.fontSizeSp),
                                value = style.fontSizeSp.toFloat(),
                                range = DesktopLyricStyle.MIN_FONT_SIZE_SP..DesktopLyricStyle.MAX_FONT_SIZE_SP,
                                onValueChange = { value ->
                                    viewModel.setLyricStyle(style.copy(fontSizeSp = value.roundToInt()))
                                    flashPreview()
                                },
                            )
                            HorizontalDivider()
                            SliderRow(
                                label = stringResource(Res.string.desktop_lyric_position_x),
                                valueText = stringResource(Res.string.value_percent, style.xPercent),
                                value = style.xPercent.toFloat(),
                                range = DesktopLyricStyle.MIN_PERCENT..DesktopLyricStyle.MAX_PERCENT,
                                onValueChange = { value ->
                                    viewModel.setLyricStyle(style.copy(xPercent = value.roundToInt()))
                                    flashPreview()
                                },
                            )
                            HorizontalDivider()
                            SliderRow(
                                label = stringResource(Res.string.desktop_lyric_position_y),
                                valueText = stringResource(Res.string.value_percent, style.yPercent),
                                value = style.yPercent.toFloat(),
                                range = DesktopLyricStyle.MIN_PERCENT..DesktopLyricStyle.MAX_PERCENT,
                                onValueChange = { value ->
                                    viewModel.setLyricStyle(style.copy(yPercent = value.roundToInt()))
                                    flashPreview()
                                },
                            )
                        }
                    }
                }

                item {
                    ColorCard(
                        color = style.color,
                        onColorChange = {
                            viewModel.setLyricStyle(style.copy(color = it))
                            flashPreview()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ColorCard(color: Int, onColorChange: (Int) -> Unit) {
    val red = (color shr 16) and 0xFF
    val green = (color shr 8) and 0xFF
    val blue = color and 0xFF
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(Res.string.desktop_lyric_color),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Spacer(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(color or 0xFF000000.toInt())),
                )
            }
            Spacer(Modifier.height(8.dp))
            ChannelSlider(
                label = stringResource(Res.string.desktop_lyric_red),
                value = red,
                trackColor = Color.Red,
                onValueChange = { onColorChange(argb(it, green, blue)) },
            )
            ChannelSlider(
                label = stringResource(Res.string.desktop_lyric_green),
                value = green,
                trackColor = Color.Green,
                onValueChange = { onColorChange(argb(red, it, blue)) },
            )
            ChannelSlider(
                label = stringResource(Res.string.desktop_lyric_blue),
                value = blue,
                trackColor = Color.Blue,
                onValueChange = { onColorChange(argb(red, green, it)) },
            )
        }
    }
}

@Composable
private fun ChannelSlider(
    label: String,
    value: Int,
    trackColor: Color,
    onValueChange: (Int) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(end = 8.dp))
        val state = remember { SliderState(value = value.toFloat(), trackRange = 0f..255f) }
        state.value = value.toFloat()
        Slider(
            state = state,
            onValueChange = { onValueChange(it.roundToInt()) },
            colors = SliderDefaults.colors(
                thumbColor = trackColor,
                activeTrackColor = trackColor,
            ),
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value.toString(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

private fun argb(red: Int, green: Int, blue: Int): Int =
    (0xFF shl 24) or (red shl 16) or (green shl 8) or blue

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
private fun SliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: IntRange,
    onValueChange: (Float) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text(
                text = valueText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val trackRange = range.first.toFloat()..range.last.toFloat()
        val state = remember(trackRange) { SliderState(value = value, trackRange = trackRange) }
        state.value = value
        Slider(
            state = state,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
        )
    }
}

