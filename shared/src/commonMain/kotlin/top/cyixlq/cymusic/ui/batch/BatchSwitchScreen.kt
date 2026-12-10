package top.cyixlq.cymusic.ui.batch

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.SheetValue.Expanded
import androidx.compose.material3.SheetValue.Hidden
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import top.cyixlq.cymusic.data.repository.BatchSourceSwitcher
import top.cyixlq.cymusic.data.repository.SwitchProposalState
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.ui.appViewModel
import top.cyixlq.cymusic.ui.switchsource.SourceCandidatePicker
import top.cyixlq.cymusic.ui.widget.PlatformTag
import top.cyixlq.cymusic.ui.util.formatMusicTime
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.baseline_check_circle_24
import top.cyixlq.cymusic.resources.batch_close
import top.cyixlq.cymusic.resources.batch_switch_applied
import top.cyixlq.cymusic.resources.batch_switch_applying
import top.cyixlq.cymusic.resources.batch_switch_apply
import top.cyixlq.cymusic.resources.batch_switch_apply_failed
import top.cyixlq.cymusic.resources.batch_switch_clear_all
import top.cyixlq.cymusic.resources.batch_switch_filter_all
import top.cyixlq.cymusic.resources.batch_switch_filter_confident
import top.cyixlq.cymusic.resources.batch_switch_filter_empty
import top.cyixlq.cymusic.resources.batch_switch_filter_not_found
import top.cyixlq.cymusic.resources.batch_switch_filter_weak
import top.cyixlq.cymusic.resources.batch_switch_merge_hint
import top.cyixlq.cymusic.resources.batch_switch_pick
import top.cyixlq.cymusic.resources.batch_switch_pick_title
import top.cyixlq.cymusic.resources.batch_switch_pick_warn
import top.cyixlq.cymusic.resources.batch_switch_preferred
import top.cyixlq.cymusic.resources.batch_switch_preferred_any
import top.cyixlq.cymusic.resources.batch_switch_progress
import top.cyixlq.cymusic.resources.batch_switch_resume
import top.cyixlq.cymusic.resources.batch_switch_select_all
import top.cyixlq.cymusic.resources.batch_switch_state_confident
import top.cyixlq.cymusic.resources.batch_switch_state_not_found
import top.cyixlq.cymusic.resources.batch_switch_state_searching
import top.cyixlq.cymusic.resources.batch_switch_state_skipped
import top.cyixlq.cymusic.resources.batch_switch_state_weak
import top.cyixlq.cymusic.resources.batch_switch_stop
import top.cyixlq.cymusic.resources.batch_switch_summary
import top.cyixlq.cymusic.resources.batch_switch_title
import top.cyixlq.cymusic.resources.outline_circle_24
import top.cyixlq.cymusic.ui.res.platformLabelOf
import top.cyixlq.cymusic.ui.LocalToaster
import top.cyixlq.cymusic.ui.widget.LocalGlobalPlayerBar

/**
 * 待换源的歌曲快照。
 *
 * 与多选页的 `BatchSongSnapshot` 同样的做法：路由只带歌单 ID，
 * 歌曲列表放在进程内快照里，避免把几百首歌塞进 NavKey 的序列化参数。
 */
object BatchSwitchSnapshot {
    var songs: List<top.cyixlq.cymusic.model.bean.Song> = emptyList()
}

/**
 * 批量换源页。
 *
 * 与旧对话框的分工完全不同：这里**不自动写库**。搜索只产出建议，
 * 每一行给出「换到哪首 / 为什么」并可逐条改选，最后用户点「应用」才落库。
 *
 * 三段式：顶部进度与优先平台 → 中间可筛选的候选列表 → 底部应用按钮。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BatchSwitchScreen(
    playlistId: Long,
    songs: List<top.cyixlq.cymusic.model.bean.Song>,
    onBack: () -> Unit,
) {
    val toaster = LocalToaster.current
    val viewModel: BatchSwitchViewModel = appViewModel { deps ->
        BatchSwitchViewModel(
            playlistId = playlistId,
            songs = songs,
            switcher = BatchSourceSwitcher(deps.sourceSwitcher),
            replaceSongs = { id, pairs -> deps.library.replaceSongs(id, pairs) },
        )
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    var picking by remember { mutableStateOf<BatchSwitchRow?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            // 全局播放卡片叠在内容区底部，正好落在本页的「全选 / 应用」操作条上。
            // 整列让出卡片高度，操作条才能留在可见区。
            .padding(bottom = LocalGlobalPlayerBar.current),
    ) {
        BatchSwitchTopBar(
            state = state,
            onBack = onBack,
            onPreferred = viewModel::setPreferred,
        )
        if (state.searching) {
            val progress = if (state.total > 0) state.processed.toFloat() / state.total else 0f
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        BatchSwitchFilters(state = state, onFilter = viewModel::setFilter)

        val rows = state.visibleRows
        if (rows.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(Res.string.batch_switch_filter_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(
                    rows,
                    key = { it.key },
                    contentType = { "batch_switch" },
                ) { row ->
                    BatchSwitchRowItem(
                        row = row,
                        onToggle = { viewModel.toggle(row) },
                        onPick = { picking = row },
                    )
                }
            }
        }

        BatchSwitchBottomBar(
            state = state,
            onApply = {
                viewModel.apply { applied ->
                    if (applied > 0) {
                        toaster.showRes(Res.string.batch_switch_applied, applied)
                        onBack()
                    } else {
                        toaster.showRes(Res.string.batch_switch_apply_failed)
                    }
                }
            },
            onStop = viewModel::stop,
            onResume = viewModel::search,
            onSelectAll = viewModel::selectAll,
            onClear = viewModel::clearAll,
        )
    }

    picking?.let { row ->
        // 用最新的行状态：用户可能在挑选期间切了页签。
        val current = state.rows.firstOrNull { it.key == row.key } ?: row
        BatchSwitchPickSheet(
            row = current,
            onSelectPlatform = { platform -> viewModel.selectPlatform(current, platform) },
            onPick = { candidate ->
                viewModel.pickTarget(current, candidate)
                picking = null
            },
            onDismiss = { picking = null },
        )
    }
}

@Composable
private fun BatchSwitchTopBar(
    state: BatchSwitchUiState,
    onBack: () -> Unit,
    onPreferred: (Platform?) -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onBack) {
                Text(text = stringResource(Res.string.batch_close))
            }
            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = stringResource(Res.string.batch_switch_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = if (state.searching) {
                        stringResource(
                            Res.string.batch_switch_progress,
                            state.processed,
                            state.total,
                        )
                    } else {
                        stringResource(
                            Res.string.batch_switch_summary,
                            state.confidentCount,
                            state.weakCount,
                        )
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box {
                TextButton(onClick = { menuExpanded = true }) {
                    Text(text = preferredLabel(state.preferred))
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text(text = stringResource(Res.string.batch_switch_preferred_any)) },
                        onClick = {
                            menuExpanded = false
                            onPreferred(null)
                        },
                    )
                    state.platformChoices.forEach { platform ->
                        DropdownMenuItem(
                            text = { Text(text = stringResource(platformLabelOf(platform))) },
                            onClick = {
                                menuExpanded = false
                                onPreferred(platform)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun preferredLabel(platform: Platform?): String =
    if (platform == null) {
        stringResource(Res.string.batch_switch_preferred_any)
    } else {
        stringResource(Res.string.batch_switch_preferred, stringResource(platformLabelOf(platform)))
    }

/** 筛选页签：几百首时必须能直接跳到「需要人处理」的那几首。 */
@Composable
private fun BatchSwitchFilters(state: BatchSwitchUiState, onFilter: (BatchSwitchFilter) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FilterChipItem(
            label = stringResource(Res.string.batch_switch_filter_all, state.rows.size),
            selected = state.filter == BatchSwitchFilter.All,
            onClick = { onFilter(BatchSwitchFilter.All) },
        )
        FilterChipItem(
            label = stringResource(Res.string.batch_switch_filter_confident, state.confidentCount),
            selected = state.filter == BatchSwitchFilter.Confident,
            onClick = { onFilter(BatchSwitchFilter.Confident) },
        )
        FilterChipItem(
            label = stringResource(Res.string.batch_switch_filter_weak, state.weakCount),
            selected = state.filter == BatchSwitchFilter.Weak,
            onClick = { onFilter(BatchSwitchFilter.Weak) },
        )
        FilterChipItem(
            label = stringResource(Res.string.batch_switch_filter_not_found, state.notFoundCount),
            selected = state.filter == BatchSwitchFilter.NotFound,
            onClick = { onFilter(BatchSwitchFilter.NotFound) },
        )
    }
}

@Composable
private fun FilterChipItem(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.small,
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) {
                MaterialTheme.colorScheme.onSecondaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

/**
 * 一行建议：勾选圈 + 原曲 → 目标 + 状态标签 + 「换一个」。
 *
 * 原曲与目标都带歌手名：同名不同版本（翻唱、伴奏、live）单看歌名分不出来，
 * 批量场景下用户就是要靠「原唱者 vs 目标演唱者」判断这一行该不该要。
 */
@Composable
fun BatchSwitchRowItem(
    row: BatchSwitchRow,
    onToggle: () -> Unit,
    onPick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = row.selectable, onClick = onToggle)
            .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(
                when {
                    !row.selectable -> Res.drawable.outline_circle_24
                    row.enabled -> Res.drawable.baseline_check_circle_24
                    else -> Res.drawable.outline_circle_24
                },
            ),
            contentDescription = null,
            tint = when {
                !row.selectable -> MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                row.enabled -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.outline
            },
            modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = row.origin.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PlatformTag(row.origin.platform)
                Text(
                    text = row.origin.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Text(
                    text = formatMusicTime(row.origin.duration),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                StatusLabel(row)
            }
            row.target?.let { target ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "→",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    PlatformTag(target.platform)
                    // 歌名与歌手合成一段：同名的翻唱/伴奏/live 只能靠歌手区分，
                    // 两段拆开会各占一份宽度，窄屏上反而都被截断。
                    Text(
                        text = buildAnnotatedString {
                            append(target.name)
                            target.artist.takeIf { it.isNotBlank() }?.let {
                                pushStyle(
                                    SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant),
                                )
                                append(" · ")
                                append(it)
                                pop()
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = formatMusicTime(target.duration),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (row.groups.isNotEmpty()) {
            TextButton(onClick = onPick) {
                Text(
                    text = stringResource(
                        if (row.state == SwitchProposalState.Weak) {
                            Res.string.batch_switch_pick_warn
                        } else {
                            Res.string.batch_switch_pick
                        },
                    ),
                )
            }
        }
    }
}

@Composable
private fun StatusLabel(row: BatchSwitchRow) {
    val (text, color) = when (row.state) {
        SwitchProposalState.Searching ->
            stringResource(Res.string.batch_switch_state_searching) to MaterialTheme.colorScheme.onSurfaceVariant
        SwitchProposalState.Confident ->
            stringResource(Res.string.batch_switch_state_confident) to MaterialTheme.colorScheme.primary
        SwitchProposalState.Weak ->
            stringResource(Res.string.batch_switch_state_weak) to MaterialTheme.colorScheme.error
        SwitchProposalState.NotFound ->
            stringResource(Res.string.batch_switch_state_not_found) to MaterialTheme.colorScheme.onSurfaceVariant
        SwitchProposalState.Skipped ->
            stringResource(Res.string.batch_switch_state_skipped) to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Text(text = text, style = MaterialTheme.typography.labelSmall, color = color)
}

@Composable
private fun BatchSwitchBottomBar(
    state: BatchSwitchUiState,
    onApply: () -> Unit,
    onStop: () -> Unit,
    onResume: () -> Unit,
    onSelectAll: () -> Unit,
    onClear: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            // 两首原曲换到同一个目标时会被合并成一条。这是既有语义，
            // 但用户需要知情——否则「换了 10 首，歌单只少了 8 首」会像丢了数据。
            val merged = state.mergedCount
            if (merged > 0) {
                Text(
                    text = stringResource(Res.string.batch_switch_merge_hint, merged),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onSelectAll) {
                    Text(text = stringResource(Res.string.batch_switch_select_all))
                }
                TextButton(onClick = onClear) {
                    Text(text = stringResource(Res.string.batch_switch_clear_all))
                }
                Spacer(modifier = Modifier.weight(1f))
                // 「停止」与「应用」同时存在：几百首歌要搜好几分钟，
                // 已经出结果的行应当立刻可用——先落库这些，剩下的下次再说。
                when {
                    state.searching -> TextButton(onClick = onStop) {
                        Text(text = stringResource(Res.string.batch_switch_stop))
                    }
                    // 停止后仍有未搜完的行：给一个继续入口，否则那批歌只能退出重进。
                    state.hasPending -> TextButton(onClick = onResume) {
                        Text(text = stringResource(Res.string.batch_switch_resume))
                    }
                }
                Button(
                    onClick = onApply,
                    enabled = !state.applying && state.enabledRows.isNotEmpty(),
                ) {
                    Text(
                        text = if (state.applying) {
                            stringResource(Res.string.batch_switch_applying)
                        } else {
                            stringResource(Res.string.batch_switch_apply, state.enabledRows.size)
                        },
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** 逐首挑选：复用单曲换源的那份候选列表，只回填到本页、不写库。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BatchSwitchPickSheet(
    row: BatchSwitchRow,
    onSelectPlatform: (Platform) -> Unit,
    onPick: (top.cyixlq.cymusic.model.bean.Song) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(initialValue = Hidden, enabledValues = setOf(Hidden, Expanded)),
    ) {
        Text(
            text = stringResource(Res.string.batch_switch_pick_title, row.origin.name),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
        )
        SourceCandidatePicker(
            origin = row.origin,
            groups = row.groups,
            picked = row.target,
            selectedPlatform = row.selectedPlatform ?: row.groups.firstOrNull()?.platform,
            onSelectPlatform = onSelectPlatform,
            onPick = onPick,
            listMaxHeight = 300.dp,
        )
        Spacer(modifier = Modifier.height(16.dp))
    }
}
