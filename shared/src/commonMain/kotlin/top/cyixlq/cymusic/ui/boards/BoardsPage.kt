package top.cyixlq.cymusic.ui.boards

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import top.cyixlq.cymusic.model.bean.Board
import top.cyixlq.cymusic.ui.appViewModel
import top.cyixlq.cymusic.ui.widget.LocalStateMessage
import top.cyixlq.cymusic.ui.widget.PLAYER_CARD_RESERVED_HEIGHT
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.home_load_failed
import top.cyixlq.cymusic.resources.home_no_songs
import top.cyixlq.cymusic.resources.ic_thumb_placeholder

@Composable
fun BoardsPage(
    modifier: Modifier = Modifier,
    /** 底部栏（迷你播放器 + 导航栏）实测高度；列表要预留这么多，否则最后一项被盖住。 */
    bottomContentPadding: androidx.compose.ui.unit.Dp = PLAYER_CARD_RESERVED_HEIGHT,
    onOpenBoard: (Board) -> Unit = {},
    viewModel: BoardsViewModel = appViewModel { deps -> BoardsViewModel(deps.platform) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    // 从设置页切换平台后返回本页时重新加载（Q5、R3 验收 3）。
    androidx.compose.runtime.LaunchedEffect(Unit) { viewModel.syncPlatform() }

    when {
        state.loading && state.groups.isEmpty() -> Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) { CircularProgressIndicator() }

        state.error != null && state.groups.isEmpty() ->
            LocalStateMessage(text = stringResource(Res.string.home_load_failed))

        state.groups.isEmpty() ->
            LocalStateMessage(text = stringResource(Res.string.home_no_songs))

        else -> BoxWithConstraints(modifier = modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
            // 自适应列数：手机竖屏 1 列（卡片占满一行，信息最清楚），
            // 平板与桌面窗口变宽后自动增列。200dp 是卡片里「72dp 封面 + 两行文字」
            // 能不被挤压的最小宽度。
            val columns = remember(maxWidth) {
                val available = maxWidth - 32.dp // 左右 contentPadding 各 16dp
                ((available + 8.dp) / (200.dp + 8.dp)).toInt().coerceIn(1, 6)
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(200.dp),
                // 底部预留迷你播放器高度：内容延伸到其下方供玻璃折射，最后一排仍可滚到上方。
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 16.dp,
                    bottom = bottomContentPadding + 8.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                // key 必须在整个列表内唯一：分组名可能重复、不同分组下的榜单 id 也可能重复，
                // 因此统一加序号前缀，避免重复 key 导致 Compose 抛异常。
                state.groups.forEachIndexed { groupIndex, group ->
                    group.name?.let { name ->
                        // 分组标题横跨整行，否则宽窗口下会被挤进某一列。
                        item(
                            key = "group_${groupIndex}_$name",
                            span = { GridItemSpan(columns) },
                        ) {
                            Text(
                                text = name,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 8.dp, bottom = 4.dp, start = 4.dp),
                            )
                        }
                    }
                    items(
                        group.boards,
                        key = { board -> "board_${groupIndex}_${board.platform.id}_${board.id}" },
                        contentType = { "board_card" },
                    ) { board ->
                        BoardCard(board = board, onClick = { onOpenBoard(board) })
                    }
                }
            }
        }
    }
}

@Composable
private fun BoardCard(board: Board, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AsyncImage(
                model = board.cover,
                placeholder = painterResource(Res.drawable.ic_thumb_placeholder),
                error = painterResource(Res.drawable.ic_thumb_placeholder),
                contentDescription = null,
                modifier = Modifier.size(72.dp).clip(RoundedCornerShape(12.dp)),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = board.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                board.updateNote?.let { note ->
                    Text(
                        text = note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
