package top.cyixlq.cymusic.ui.settings

import android.content.Context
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlin.math.roundToInt
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.data.AppContainer
import top.cyixlq.cymusic.data.settings.DesktopLyricStyle
import top.cyixlq.cymusic.ui.widget.AppToolBar
import top.cyixlq.cymusic.ui.widget.PlayerScaffold
import top.cyixlq.cymusic.utils.getString
import top.cyixlq.cymusic.utils.toastShort
import androidx.core.net.toUri

/** 状态栏歌词二级设置：开关、宽度、字号、位置与颜色（RGB 自由配色）。 */
@Composable
fun DesktopLyricSettingsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val viewModel: SettingsViewModel = viewModel { SettingsViewModel(appContext) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val style = state.lyricStyle

    // 进入设置页只同步一次外观；背景不常驻，拖动滑块时才短暂亮起。
    val lyricCoordinator = remember { AppContainer.desktopLyric(appContext) }
    DisposableEffect(state.desktopLyric) {
        if (state.desktopLyric) lyricCoordinator.enterPreview(style)
        onDispose { lyricCoordinator.exitPreview() }
    }
    // 任意外观滑块变化都要亮背景（含颜色三通道），500ms 后自动消失。
    val flashPreview = { lyricCoordinator.flashPreviewBackground() }

    PlayerScaffold(
        modifier = modifier,
        showPlayer = false,
        toolbar = {
            AppToolBar(
                title = stringResource(R.string.setting_desktop_lyric),
                onBack = onBack,
            )
        },
    ) { _ ->
        LazyColumn(
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 8.dp,
                bottom = 16.dp,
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
                            label = stringResource(R.string.setting_desktop_lyric),
                            checked = state.desktopLyric,
                            onCheckedChange = { enabled ->
                                when {
                                    !enabled -> viewModel.setDesktopLyric(false)
                                    viewModel.canDrawOverlays() -> viewModel.setDesktopLyric(true)
                                    else -> {
                                        // 未授权：引导到系统设置；拒绝后开关保持关闭（Q12）。
                                        runCatching {
                                            context.startActivity(
                                                android.content.Intent(
                                                    android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                                    "package:${context.packageName}".toUri(),
                                                ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                                            )
                                        }
                                        R.string.desktop_lyric_need_permission.getString().toastShort()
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
                            SliderRow(
                                label = stringResource(R.string.desktop_lyric_width),
                                valueText = stringResource(R.string.value_dp, style.widthDp),
                                value = style.widthDp.toFloat(),
                                range = lyricWidthRange(context),
                                onValueChange = { value ->
                                    viewModel.setLyricStyle(style.copy(widthDp = value.roundToInt()))
                                    flashPreview()
                                },
                            )
                            HorizontalDivider()
                            SliderRow(
                                label = stringResource(R.string.desktop_lyric_font_size),
                                valueText = stringResource(R.string.value_sp, style.fontSizeSp),
                                value = style.fontSizeSp.toFloat(),
                                range = DesktopLyricStyle.MIN_FONT_SIZE_SP..DesktopLyricStyle.MAX_FONT_SIZE_SP,
                                onValueChange = { value ->
                                    viewModel.setLyricStyle(style.copy(fontSizeSp = value.roundToInt()))
                                    flashPreview()
                                },
                            )
                            HorizontalDivider()
                            SliderRow(
                                label = stringResource(R.string.desktop_lyric_position_x),
                                valueText = stringResource(R.string.value_dp, style.xDp),
                                value = style.xDp.toFloat(),
                                range = DesktopLyricStyle.MIN_X_DP..DesktopLyricStyle.MAX_X_DP,
                                onValueChange = { value ->
                                    viewModel.setLyricStyle(style.copy(xDp = value.roundToInt()))
                                    flashPreview()
                                },
                            )
                            HorizontalDivider()
                            SliderRow(
                                label = stringResource(R.string.desktop_lyric_position_y),
                                valueText = stringResource(R.string.value_dp, style.yDp),
                                value = style.yDp.toFloat(),
                                range = DesktopLyricStyle.MIN_Y_DP..lyricYMax(context),
                                onValueChange = { value ->
                                    viewModel.setLyricStyle(style.copy(yDp = value.roundToInt()))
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
                    text = stringResource(R.string.desktop_lyric_color),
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
                label = stringResource(R.string.desktop_lyric_red),
                value = red,
                trackColor = Color.Red,
                onValueChange = { onColorChange(argb(it, green, blue)) },
            )
            ChannelSlider(
                label = stringResource(R.string.desktop_lyric_green),
                value = green,
                trackColor = Color.Green,
                onValueChange = { onColorChange(argb(red, it, blue)) },
            )
            ChannelSlider(
                label = stringResource(R.string.desktop_lyric_blue),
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
        Slider(
            value = value.toFloat(),
            onValueChange = { onValueChange(it.roundToInt()) },
            valueRange = 0f..255f,
            colors = androidx.compose.material3.SliderDefaults.colors(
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
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range.first.toFloat()..range.last.toFloat(),
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
        )
    }
}

/** 宽度滑块上限取屏幕宽度对应的 dp，避免能选到超出屏幕的值。 */
internal fun lyricWidthRange(context: Context): IntRange {
    val metrics = context.resources.displayMetrics
    val maxWidthDp = minOf(
        DesktopLyricStyle.MAX_WIDTH_DP,
        (metrics.widthPixels / metrics.density).toInt(),
    )
    return DesktopLyricStyle.MIN_WIDTH_DP..maxWidthDp.coerceAtLeast(DesktopLyricStyle.MIN_WIDTH_DP)
}

/** 垂直位置上限取屏幕宽高中较大的 dp 值。 */
internal fun lyricYMax(context: Context): Int {
    val metrics = context.resources.displayMetrics
    return (maxOf(metrics.widthPixels, metrics.heightPixels) / metrics.density).toInt()
}
