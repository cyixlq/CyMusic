package top.cyixlq.cymusic.ui.playlists

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import kotlinx.coroutines.launch
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.model.bean.PlaylistSort
import top.cyixlq.cymusic.model.bean.PlaylistSummary
import top.cyixlq.cymusic.model.bean.PlaylistTag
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

    val tabs = state.tabs
    val pagerState = rememberPagerState(pageCount = { tabs.size })
    val scope = rememberCoroutineScope()

    // 分类标签浮窗是否展开。它只属于分类页签，切到别的页签自动收起。
    var tagSheetOpen by rememberSaveable { mutableStateOf(false) }

    val tagsTabIndex = tabs.indexOf(PlaylistTab.Tags)
    LaunchedEffect(pagerState.currentPage, tabs) {
        tabs.getOrNull(pagerState.currentPage)?.let { viewModel.ensureLoaded(it) }
    }
    // 离开分类页签时收起浮窗，避免浮窗停在别的页签上。
    // 用 settledPage 而不是 currentPage：点分类页签是「先设展开、再滚过去」，
    // 滚动途中 currentPage 还是旧页签，会把刚展开的浮窗立刻关掉。
    LaunchedEffect(pagerState.settledPage) {
        if (tagsTabIndex >= 0 && pagerState.settledPage != tagsTabIndex) tagSheetOpen = false
    }

    Column(modifier = modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = pagerState.currentPage) {
            tabs.forEachIndexed { index, tab ->
                val selected = pagerState.currentPage == index
                Tab(
                    selected = selected,
                    onClick = {
                        when (tab) {
                            is PlaylistTab.Sort -> {
                                tagSheetOpen = false
                                if (selected) return@Tab
                                scope.launch { pagerState.animateScrollToPage(index) }
                            }

                            PlaylistTab.Tags -> {
                                val hasTag = state.stateOf(PlaylistTab.Tags).tag != null
                                when {
                                    // 已在本页签：再次点击开合浮窗。
                                    selected -> tagSheetOpen = !tagSheetOpen
                                    // 从别的页签切过来：已有分类就直接看列表，还没选过才展开浮窗。
                                    // 每次都弹窗会挡住在看的内容，用户要的只是「切到分类」。
                                    else -> {
                                        scope.launch { pagerState.animateScrollToPage(index) }
                                        tagSheetOpen = !hasTag
                                    }
                                }
                                if (tagSheetOpen) viewModel.ensureTags()
                            }
                        }
                    },
                    text = {
                        when (tab) {
                            is PlaylistTab.Sort -> Text(
                                text = stringResource(sortLabel(tab.sort)),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )

                            PlaylistTab.Tags -> TagsTabLabel(
                                tag = state.stateOf(PlaylistTab.Tags).tag,
                                expanded = tagSheetOpen,
                            )
                        }
                    },
                )
            }
        }

        // 浮窗只覆盖列表区域：页签始终可点，切换页签时浮窗自动关闭。
        Box(modifier = Modifier.fillMaxSize()) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                beyondViewportPageCount = 0,
            ) { page ->
                val tab = tabs.getOrNull(page) ?: return@HorizontalPager
                val tabState = state.stateOf(tab)
                SortGrid(
                    sortState = tabState,
                    // 分类页签还没选标签时不请求列表，给一个明确的选择提示。
                    emptyHint = if (tab is PlaylistTab.Tags && tabState.tag == null) {
                        stringResource(R.string.playlist_tag_pick)
                    } else {
                        null
                    },
                    onRetry = { viewModel.refresh(tab) },
                    onLoadMore = { viewModel.loadMore(tab) },
                    onOpenPlaylist = onOpenPlaylist,
                    bottomContentPadding = bottomContentPadding,
                )
            }

            if (tagSheetOpen) {
                // 半透明遮罩：点空白处关闭浮窗。
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                            tagSheetOpen = false
                        },
                    contentAlignment = Alignment.TopCenter,
                ) {
                    PlaylistTagSheet(
                        tags = state.tags,
                        loaded = state.tagsLoaded,
                        loading = state.tagsLoading,
                        selected = state.stateOf(PlaylistTab.Tags).tag,
                        onSelect = { tag ->
                            viewModel.selectTag(tag)
                            tagSheetOpen = false
                        },
                    )
                }
            }
        }
    }
}

/**
 * 分类页签的文字：当前分类名（默认「全部」）+ 展开三角。
 *
 * 三角随浮窗状态翻转：收起时朝下、展开时朝上，用户能一眼看出这块可点。
 */
@Composable
private fun TagsTabLabel(tag: PlaylistTag?, expanded: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = tag?.name ?: stringResource(R.string.playlist_tag_all),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Icon(
            painter = painterResource(
                if (expanded) R.drawable.baseline_arrow_drop_up_24 else R.drawable.baseline_arrow_drop_down_24,
            ),
            contentDescription = stringResource(
                if (expanded) R.string.playlist_tag_collapse else R.string.playlist_tag_expand,
            ),
            modifier = Modifier.size(18.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlaylistTagSheet(
    tags: List<PlaylistTag>,
    loaded: Boolean,
    loading: Boolean,
    selected: PlaylistTag?,
    onSelect: (PlaylistTag?) -> Unit,
) {
    val groups = remember(tags) { tags.groupBy { it.group.orEmpty() } }

    Surface(
        shape = RoundedCornerShape(12.dp),
        tonalElevation = 3.dp,
        shadowElevation = 6.dp,
        // 吞掉浮窗内部的点击，避免落到外层遮罩上被当成「点空白关闭」。
        modifier = Modifier
            .padding(top = 8.dp, start = 8.dp, end = 8.dp)
            .tagSheetWidth()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
    ) {
        Column(
            modifier = Modifier
                .heightIn(max = 420.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            TagChip(
                text = stringResource(R.string.playlist_tag_all),
                selected = selected == null,
                onClick = { onSelect(null) },
            )
            when {
                loading && tags.isEmpty() -> Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    contentAlignment = Alignment.Center,
                ) { CircularProgressIndicator(modifier = Modifier.size(24.dp)) }

                loaded && tags.isEmpty() -> Text(
                    text = stringResource(R.string.playlist_tag_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 16.dp),
                )
            }
            groups.forEach { (groupName, groupTags) ->
                if (groupName.isNotBlank()) {
                    Text(
                        text = groupName,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 12.dp, bottom = 6.dp),
                    )
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    groupTags.forEach { tag ->
                        TagChip(
                            text = tag.name,
                            selected = selected?.id == tag.id,
                            onClick = { onSelect(tag) },
                        )
                    }
                }
            }
        }
    }
}

/** 标签浮窗里的圆角小标签；选中态用主色填充。 */
@Composable
private fun TagChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val background =
        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
    val content =
        if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = content,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .background(background)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

/** 标签浮窗的最大宽度：屏幕较宽时不铺满整屏。 */
private fun Modifier.tagSheetWidth(): Modifier = this.fillMaxWidth(0.92f)

@Composable
private fun SortGrid(
    sortState: PlaylistTabState,
    emptyHint: String?,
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
        sortState.items.isEmpty() && emptyHint != null -> LocalStateMessage(text = emptyHint)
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
