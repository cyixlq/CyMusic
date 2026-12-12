package top.cyixlq.cymusic.ui.playlists

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import top.cyixlq.cymusic.model.bean.PlaylistSummary
import top.cyixlq.cymusic.model.bean.PlaylistTag
import top.cyixlq.cymusic.ui.LocalCapabilities
import top.cyixlq.cymusic.ui.appViewModel
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.play_count_wan
import top.cyixlq.cymusic.resources.play_count_yi
import top.cyixlq.cymusic.resources.baseline_arrow_drop_down_24
import top.cyixlq.cymusic.resources.baseline_arrow_drop_up_24
import top.cyixlq.cymusic.resources.home_load_failed
import top.cyixlq.cymusic.resources.home_no_songs
import top.cyixlq.cymusic.resources.ic_thumb_placeholder
import top.cyixlq.cymusic.resources.playlist_tag_collapse
import top.cyixlq.cymusic.resources.playlist_tag_empty
import top.cyixlq.cymusic.resources.playlist_tag_expand
import top.cyixlq.cymusic.resources.playlist_tag_load_failed
import top.cyixlq.cymusic.resources.playlist_tags_tab
import top.cyixlq.cymusic.ui.res.playlistSortLabelOf
import top.cyixlq.cymusic.ui.widget.LocalStateMessage
import top.cyixlq.cymusic.ui.widget.PLAYER_CARD_RESERVED_HEIGHT

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PlaylistsPage(
    onOpenPlaylist: (PlaylistSummary) -> Unit,
    modifier: Modifier = Modifier,
    /** 底部栏（迷你播放器 + 导航栏）实测高度；列表在它下方仍绘制，但要预留可滚动空间。 */
    bottomContentPadding: androidx.compose.ui.unit.Dp = PLAYER_CARD_RESERVED_HEIGHT,
    viewModel: PlaylistsViewModel = appViewModel { deps ->
        PlaylistsViewModel(
            playlistsProvider = { p, s, t, page -> deps.platform.playlists(p, s, t, page) },
            tagsProvider = { p, s -> deps.platform.playlistTags(p, s) },
        )
    },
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

    Column(modifier = modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
        PlaylistTabRow(
            tabs = tabs,
            selectedIndex = pagerState.currentPage,
            tagsExpanded = tagSheetOpen,
            selectedTag = state.stateOf(PlaylistTab.Tags).tag,
            onSelect = { index, tab ->
                val selected = pagerState.currentPage == index
                when (tab) {
                    is PlaylistTab.Sort -> {
                        tagSheetOpen = false
                        if (!selected) scope.launch { pagerState.animateScrollToPage(index) }
                    }

                    PlaylistTab.Tags -> {
                        if (selected) {
                            tagSheetOpen = !tagSheetOpen
                        } else {
                            // 从别的页签切过来就直接看列表；分类由标签接口确定，
                            // 不弹窗挡内容，需要换分类再点一下页签。
                            scope.launch { pagerState.animateScrollToPage(index) }
                            tagSheetOpen = false
                            if (state.stateOf(PlaylistTab.Tags).tag == null) viewModel.ensureTags()
                        }
                    }
                }
            },
        )

        // 浮窗只覆盖列表区域：页签始终可点，切换页签时浮窗自动关闭。
        Box(modifier = Modifier.fillMaxSize()) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                beyondViewportPageCount = 0,
                // 与首页同一个开关（壳层 `LocalCapabilities.pagerSwipeEnabled`）：
                // 桌面关掉手势滑动、Android 保持可滑，只影响 pager 横向拖动。
                userScrollEnabled = LocalCapabilities.current.pagerSwipeEnabled,
            ) { page ->
                val tab = tabs.getOrNull(page) ?: return@HorizontalPager
                val tabState = state.stateOf(tab)
                // 分类页签只有两种情况没有列表：标签接口失败，或该平台确实没提供分类
                // （空列表时网格会显示加载中，所以这两种要给明确文案）。
                val tagsProblem = when {
                    tab !is PlaylistTab.Tags -> null
                    state.tagsError != null -> stringResource(Res.string.playlist_tag_load_failed)
                    state.tagsLoaded && state.tags.isEmpty() -> stringResource(Res.string.playlist_tag_empty)
                    else -> null
                }
                SortGrid(
                    sortState = tabState,
                    emptyHint = tagsProblem,
                    onRetry = {
                        if (tab is PlaylistTab.Tags && !state.tagsLoaded) viewModel.ensureTags()
                        else viewModel.refresh(tab)
                    },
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
                        failed = state.tagsError != null,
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
 * 页签行：左对齐、按文字长度取宽，装不下时可横向滚动。
 *
 * 没有用 `PrimaryScrollableTabRow`：它的页签在内容不足以填满时仍按条数等分整屏宽度，
 * 页签只有三四个时会显得很空。这里用普通 Row + 下划线指示器，宽度完全跟随文字。
 */
@Composable
private fun PlaylistTabRow(
    tabs: List<PlaylistTab>,
    selectedIndex: Int,
    tagsExpanded: Boolean,
    selectedTag: PlaylistTag?,
    onSelect: (Int, PlaylistTab) -> Unit,
) {
    val listState = rememberScrollState()
    // 选中页签滚进可视区：横滑换页时页签行要跟着走。
    LaunchedEffect(selectedIndex) {
        val target = (selectedIndex * 72).coerceIn(0, listState.maxValue)
        listState.animateScrollTo(target)
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(listState)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEachIndexed { index, tab ->
                val selected = index == selectedIndex
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onSelect(index, tab) }
                        .padding(horizontal = 12.dp, vertical = 14.dp),
                ) {
                    val color =
                        if (selected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = when (tab) {
                                is PlaylistTab.Sort -> stringResource(playlistSortLabelOf(tab.sort))
                                PlaylistTab.Tags -> selectedTag?.name
                                    ?: stringResource(Res.string.playlist_tags_tab)
                            },
                            style = MaterialTheme.typography.titleSmall,
                            color = color,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (tab is PlaylistTab.Tags) {
                            Icon(
                                painter = painterResource(
                                    if (tagsExpanded) Res.drawable.baseline_arrow_drop_up_24
                                    else Res.drawable.baseline_arrow_drop_down_24,
                                ),
                                contentDescription = stringResource(
                                    if (tagsExpanded) Res.string.playlist_tag_collapse
                                    else Res.string.playlist_tag_expand,
                                ),
                                tint = color,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    // 指示条只画在当前页签下方，宽度跟随文字。
                    Box(
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .width(24.dp)
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                            ),
                    )
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlaylistTagSheet(
    tags: List<PlaylistTag>,
    loaded: Boolean,
    loading: Boolean,
    failed: Boolean,
    selected: PlaylistTag?,
    onSelect: (PlaylistTag) -> Unit,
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
            when {
                loading && tags.isEmpty() -> Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    contentAlignment = Alignment.Center,
                ) { CircularProgressIndicator(modifier = Modifier.size(24.dp)) }

                failed -> Text(
                    text = stringResource(Res.string.playlist_tag_load_failed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 16.dp),
                )

                loaded && tags.isEmpty() -> Text(
                    text = stringResource(Res.string.playlist_tag_empty),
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
        // 失败与「分类没取到」都点一下重试：分类页签的提示文案是「点击重试」，
        // 没有可点区域就变成一句空话。
        sortState.error != null && sortState.items.isEmpty() ->
            LocalStateMessage(
                text = stringResource(Res.string.home_load_failed),
                modifier = Modifier.fillMaxSize().clickable(onClick = onRetry),
            )
        sortState.items.isEmpty() && emptyHint != null ->
            LocalStateMessage(
                text = emptyHint,
                modifier = Modifier.fillMaxSize().clickable(onClick = onRetry),
            )
        sortState.items.isEmpty() && sortState.loaded ->
            LocalStateMessage(text = stringResource(Res.string.home_no_songs))
        sortState.items.isEmpty() -> CenterProgress()
        else -> {
            // 自适应列数：手机竖屏 3 列（既有设计基线），平板与桌面窗口变宽后自动增列。
            // 用 BoxWithConstraints 拿实际可用宽度，而不是读屏幕尺寸——
            // 桌面端没有「屏幕宽度」概念，只有窗口宽度，且侧栏会吃掉一部分。
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val columns = remember(maxWidth) {
                    // 104dp 是「3 列 @ 360dp 手机」的卡片宽度，也就是这个页面一直以来的
                    // 视觉基线。**不要照抄 spec 里的 160dp**：360dp 手机上 160dp 只能算出
                    // 1 列，方图卡片会被撑成占满整屏的巨图（Roborazzi 基线抓到过）。
                    // 下限 3 保证窄窗口不会退化成 1–2 列。
                    //
                    // 上限**不能压太死**：当初写 8 时，1280dp 平板被卡在 8 列，
                    // 每列 155dp，比手机端 104dp 大 50%，同一份 UI 在两端观感不一致。
                    // 让列数跟着宽度走，卡片才能保持接近的视觉尺寸。
                    val available = maxWidth - 24.dp // 左右 contentPadding 各 12dp
                    ((available + 10.dp) / (104.dp + 10.dp)).toInt().coerceAtLeast(3)
                }
                LazyVerticalGrid(
                    state = gridState,
                    // 用 Fixed 而不是 Adaptive：列数已经手算好，两者叠加会让卡片尺寸失控。
                    columns = GridCells.Fixed(columns),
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
                    items(
                        sortState.items,
                        key = { it.id },
                        contentType = { "playlist_card" },
                    ) { playlist ->
                        PlaylistCard(playlist = playlist, onClick = { onOpenPlaylist(playlist) })
                    }
                    if (sortState.loadingMore) {
                        // span 必须用实际列数：写死 3 在宽窗口下会让加载指示器只占三分之一宽。
                        item(span = { GridItemSpan(columns) }) {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(modifier = Modifier.padding(4.dp))
                            }
                        }
                    }
                }
            }
        }
    }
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
            placeholder = painterResource(Res.drawable.ic_thumb_placeholder),
            error = painterResource(Res.drawable.ic_thumb_placeholder),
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

/**
 * 播放次数缩写：<1万 原值；≥1万 x.x万；≥1亿 x.x亿。
 *
 * 「万 / 亿」是中文单位，必须走资源（英文环境不这么数）；
 * 数字本身与分隔符不进资源。
 */
@Composable
fun formatPlayCount(count: Long): String = when {
    count > 100_000_000L ->
        stringResource(Res.string.play_count_yi, "%.1f".format((count / 10_000_000).toDouble() / 10.0))
    count > 10_000L ->
        stringResource(Res.string.play_count_wan, "%.1f".format((count / 1_000).toDouble() / 10.0))
    else -> count.toString()
}
