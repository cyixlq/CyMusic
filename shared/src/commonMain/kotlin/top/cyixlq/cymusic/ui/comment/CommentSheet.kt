package top.cyixlq.cymusic.ui.comment

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.SheetValue.Expanded
import androidx.compose.material3.SheetValue.Hidden
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.model.bean.Comment
import top.cyixlq.cymusic.model.bean.CommentKind
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.comment_load_error
import top.cyixlq.cymusic.resources.comments
import top.cyixlq.cymusic.resources.comments_hot
import top.cyixlq.cymusic.resources.comments_latest
import top.cyixlq.cymusic.resources.ic_thumb_placeholder
import top.cyixlq.cymusic.resources.no_comment
import top.cyixlq.cymusic.resources.retry
import top.cyixlq.cymusic.ui.appViewModel

/** 页签顺序与 Pager 页序一致：热门在前、最新在后。 */
private val COMMENT_KINDS = listOf(CommentKind.HOT, CommentKind.LATEST)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommentSheet(
    song: Song,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CommentViewModel = appViewModel(key = "comment:${song.platform.id}:${song.id}") { deps ->
        CommentViewModel(song, apiProvider = { target -> deps.platform.api(target.platform) })
    },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val sheetState = rememberBottomSheetState(initialValue = Hidden, enabledValues = setOf(Hidden, Expanded))
    val pagerState = rememberPagerState(initialPage = COMMENT_KINDS.indexOf(state.kind)) { COMMENT_KINDS.size }

    // 滑动切换时同步 ViewModel 的页签，滚动到未加载的页则按需拉取。
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }.collect { index ->
            val kind = COMMENT_KINDS[index]
            viewModel.selectKind(kind)
            viewModel.ensureLoaded(kind)
        }
    }

    // 页签与 Pager 必须**双向**同步。
    // 原先 Tab 的 onClick 只调了 `selectKind`，pager 没动，所以点「最新」内容不变，
    // 只有左右滑才生效。这里让 Tab 点击驱动 pager 滚到对应页；pager 稳定后再把
    // 页签写回 ViewModel（上一个 effect 已经负责这件事，不重复）。
    val scope = rememberCoroutineScope()
    val onTabSelected: (Int) -> Unit = { index ->
        viewModel.selectKind(COMMENT_KINDS[index])
        viewModel.ensureLoaded(COMMENT_KINDS[index])
        scope.launch { pagerState.animateScrollToPage(index) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = modifier,
    ) {
        Text(
            text = stringResource(Res.string.comments),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 4.dp),
        )
        Text(
            text = "${song.name} - ${song.artist}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
        )

        PrimaryTabRow(selectedTabIndex = pagerState.currentPage) {
            COMMENT_KINDS.forEachIndexed { index, kind ->
                Tab(
                    selected = pagerState.currentPage == index,
                    onClick = { onTabSelected(index) },
                    text = {
                        Text(
                            stringResource(
                                if (kind == CommentKind.HOT) Res.string.comments_hot
                                else Res.string.comments_latest,
                            ),
                        )
                    },
                )
            }
        }

        // 固定高度而不是 `heightIn(max=...)`：pager 必须有一个确定的内容高度，
        // 里面的 LazyColumn 才能拿到固定的滚动区域。给 max 不给 min 时，
        // 内容少就塌缩、内容多则每页高度不同，滚轮分到哪一页也不确定。
        val sheetContentHeight = with(LocalDensity.current) {
            (LocalWindowInfo.current.containerSize.height * 0.55f).toDp()
                .coerceIn(240.dp, 520.dp)
        }
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxWidth().height(sheetContentHeight),
            verticalAlignment = Alignment.Top,
        ) { page ->
            val kind = COMMENT_KINDS[page]
            CommentList(
                kindState = state.of(kind),
                onRetry = { viewModel.retry(kind) },
                onLoadMore = { viewModel.loadMore(kind) },
            )
        }
    }
}

/** 单个页签的评论列表：空态 / 错误态 / 列表 + 触底加载。 */
@Composable
private fun CommentList(
    kindState: CommentKindState,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
) {
    val listState = rememberLazyListState()

    val shouldLoadMore by remember {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= listState.layoutInfo.totalItemsCount - 3
        }
    }
    LaunchedEffect(shouldLoadMore, kindState.nextPage, kindState.loading, kindState.loadingMore) {
        if (shouldLoadMore && kindState.nextPage != null && !kindState.loading) onLoadMore()
    }

    when {
        kindState.loading && kindState.comments.isEmpty() -> Box(
            modifier = Modifier.fillMaxWidth().height(180.dp),
            contentAlignment = Alignment.Center,
        ) { CircularProgressIndicator() }

        kindState.error != null && kindState.comments.isEmpty() -> Box(
            modifier = Modifier.fillMaxWidth().height(180.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = stringResource(Res.string.comment_load_error),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = onRetry) {
                    Text(stringResource(Res.string.retry))
                }
            }
        }

        kindState.comments.isEmpty() -> Box(
            modifier = Modifier.fillMaxWidth().height(180.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(Res.string.no_comment),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        else -> LazyColumn(
            state = listState,
            contentPadding = PaddingValues(vertical = 8.dp),
            modifier = Modifier.fillMaxWidth().fillMaxHeight(),
        ) {
            items(
                kindState.comments,
                key = { it.id },
                contentType = { "comment" },
            ) { comment ->
                CommentRow(comment)
            }
            if (kindState.loadingMore) {
                item {
                    Box(modifier = Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun CommentRow(comment: Comment) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AsyncImage(
            model = comment.avatarUrl,
            placeholder = painterResource(Res.drawable.ic_thumb_placeholder),
            error = painterResource(Res.drawable.ic_thumb_placeholder),
            contentDescription = null,
            modifier = Modifier.size(40.dp).clip(CircleShape),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = comment.userName,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = comment.content,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (comment.time.isNotBlank()) {
                    Text(
                        text = comment.time,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (comment.likeCount > 0) {
                    Text(
                        text = "  ·  ${comment.likeCount}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
