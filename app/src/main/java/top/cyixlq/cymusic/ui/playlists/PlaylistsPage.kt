package top.cyixlq.cymusic.ui.playlists

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.model.bean.PlaylistSort
import top.cyixlq.cymusic.model.bean.PlaylistSummary
import top.cyixlq.cymusic.ui.mylist.LocalStateMessage
import top.cyixlq.cymusic.ui.widget.PLAYER_CARD_RESERVED_HEIGHT

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PlaylistsPage(
    onOpenPlaylist: (PlaylistSummary) -> Unit,
    modifier: Modifier = Modifier,
    /** 底部栏（迷你播放器 + 导航栏）实测高度；列表在它下方仍绘制，但要预留可滚动空间。 */
    bottomContentPadding: androidx.compose.ui.unit.Dp = PLAYER_CARD_RESERVED_HEIGHT,
    viewModel: PlaylistsViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    // 从设置页切换平台后返回本页时重新加载（Q5、R3 验收 3）。
    LaunchedEffect(Unit) { viewModel.syncPlatform() }

    val sorts = state.sorts
    val pagerState = rememberPagerState(pageCount = { sorts.size })
    val scope = rememberCoroutineScope()

    LaunchedEffect(pagerState.currentPage, sorts) {
        sorts.getOrNull(pagerState.currentPage)?.let { viewModel.ensureLoaded(it) }
    }

    Column(modifier = modifier.fillMaxSize()) {
        if (sorts.size > 1) {
            PrimaryTabRow(selectedTabIndex = pagerState.currentPage) {
                sorts.forEachIndexed { index, sort ->
                    Tab(
                        selected = pagerState.currentPage == index,
                        onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                        text = { Text(stringResource(sortLabel(sort))) },
                    )
                }
            }
        }

        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            beyondViewportPageCount = 0,
        ) { page ->
            val sort = sorts.getOrNull(page) ?: return@HorizontalPager
            SortGrid(
                sortState = state.stateOf(sort),
                onRetry = { viewModel.refresh(sort) },
                onLoadMore = { viewModel.loadMore(sort) },
                onOpenPlaylist = onOpenPlaylist,
                bottomContentPadding = bottomContentPadding,
            )
        }
    }
}

@Composable
private fun SortGrid(
    sortState: PlaylistSortState,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onOpenPlaylist: (PlaylistSummary) -> Unit,
    bottomContentPadding: androidx.compose.ui.unit.Dp,
) {
    val gridState = rememberLazyGridState()

    val shouldLoadMore by remember {
        derivedStateOf {
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            lastVisible >= gridState.layoutInfo.totalItemsCount - 4
        }
    }
    LaunchedEffect(shouldLoadMore, sortState.nextPage, sortState.loading) {
        if (shouldLoadMore && sortState.nextPage != null && !sortState.loading) onLoadMore()
    }

    when {
        sortState.loading && sortState.items.isEmpty() -> CenterProgress()
        sortState.error != null && sortState.items.isEmpty() ->
            LocalStateMessage(text = stringResource(R.string.home_load_failed))
        sortState.items.isEmpty() && sortState.loaded ->
            LocalStateMessage(text = stringResource(R.string.home_no_songs))
        sortState.items.isEmpty() -> CenterProgress()
        else -> LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(3),
            // 底部留出迷你播放器高度：内容绘制到播放器下方供玻璃折射，
            // 同时保证最后一排能滚到播放器上方。
            contentPadding = PaddingValues(
                start = 12.dp,
                end = 12.dp,
                top = 8.dp,
                bottom = bottomContentPadding + 8.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(sortState.items, key = { it.id }) { playlist ->
                PlaylistCard(playlist = playlist, onClick = { onOpenPlaylist(playlist) })
            }
            if (sortState.loadingMore) {
                item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(3) }) {
                    Box(modifier = Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.padding(4.dp))
                    }
                }
            }
        }
    }
}

/** 排序页签的显示名（D1：各平台可用排序不同）。 */
internal fun sortLabel(sort: PlaylistSort): Int = when (sort) {
    PlaylistSort.NEW -> R.string.sort_latest
    PlaylistSort.HOT -> R.string.sort_hot
    PlaylistSort.RECOMMEND -> R.string.sort_recommend
}

/**
 * 歌单卡片（按 UI 规格：三列、方图、两行标题即可）。
 *
 * 不放卡片容器与作者/播放量，避免三列宽度下信息拥挤；标题最多两行。
 */
@Composable
private fun PlaylistCard(playlist: PlaylistSummary, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
    ) {
        AsyncImage(
            model = playlist.cover,
            placeholder = painterResource(R.drawable.ic_thumb_placeholder),
            error = painterResource(R.drawable.ic_thumb_placeholder),
            contentDescription = null,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(10.dp)),
        )
        Text(
            text = playlist.name,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp),
        )
    }
}

@Composable
private fun CenterProgress() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

/** 与对标 formatPlayCount 一致：<1万 原值；≥1万 x.x万；≥1亿 x.x亿。 */
internal fun formatPlayCount(count: Long): String = when {
    count > 100_000_000L -> "%.1f亿".format((count / 10_000_000).toDouble() / 10.0)
    count > 10_000L -> "%.1f万".format((count / 1_000).toDouble() / 10.0)
    else -> count.toString()
}
