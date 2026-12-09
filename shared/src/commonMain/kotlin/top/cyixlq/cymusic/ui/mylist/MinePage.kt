package top.cyixlq.cymusic.ui.mylist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import top.cyixlq.cymusic.data.repository.LocalPlaylist
import top.cyixlq.cymusic.ui.LocalToaster
import top.cyixlq.cymusic.ui.appViewModel
import top.cyixlq.cymusic.ui.widget.PLAYER_CARD_RESERVED_HEIGHT
import top.cyixlq.cymusic.ui.widget.PlatformTag
import top.cyixlq.cymusic.ui.LocalCapabilities
import top.cyixlq.cymusic.ui.widget.LocalStateMessage
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.about_version
import top.cyixlq.cymusic.resources.app_name
import top.cyixlq.cymusic.resources.baseline_more_vert_24
import top.cyixlq.cymusic.resources.cancel
import top.cyixlq.cymusic.resources.confirm
import top.cyixlq.cymusic.resources.home_load_failed
import top.cyixlq.cymusic.resources.ic_app_logo
import top.cyixlq.cymusic.resources.ic_settings_24
import top.cyixlq.cymusic.resources.ic_thumb_placeholder
import top.cyixlq.cymusic.resources.import_playlist
import top.cyixlq.cymusic.resources.local_music
import top.cyixlq.cymusic.resources.my_playlists_actions
import top.cyixlq.cymusic.resources.my_playlists_title
import top.cyixlq.cymusic.resources.new_playlist
import top.cyixlq.cymusic.resources.no_playlist
import top.cyixlq.cymusic.resources.outline_queue_music_24
import top.cyixlq.cymusic.resources.playlist_name_hint
import top.cyixlq.cymusic.resources.playlist_song_count
import top.cyixlq.cymusic.resources.settings

@Composable
fun MinePage(
    onOpenPlaylist: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenLocalMusic: () -> Unit = {},
    modifier: Modifier = Modifier,
    /** 底部栏（迷你播放器 + 导航栏）实测高度；列表要预留这么多，否则最后一项被盖住。 */
    bottomContentPadding: androidx.compose.ui.unit.Dp = PLAYER_CARD_RESERVED_HEIGHT,
    viewModel: MineViewModel = appViewModel { deps ->
        MineViewModel(library = deps.library, importer = deps.playlistImporter)
    },
) {
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val importing by viewModel.importing.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val toaster = LocalToaster.current
    var showCreateDialog by remember { mutableStateOf(false) }
    var showActions by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }

    // 提示由页面交给壳层的 Sonner，展示完把消息移出列表。
    // `showRes` 自己负责解析（`getString` 是挂起函数，在提示宿主的进程级作用域里跑），
    // 因此这里不需要 `LaunchedEffect` 去等解析结果——交给它就算展示完成。
    //
    // 按列表逐条消费：`messages` 是快照，两个 `LaunchedEffect` 并发时不会重复消费同一条
    // （`consumeMessage` 过滤的是 id，重复调用无副作用）。
    LaunchedEffect(messages) {
        messages.forEach { message ->
            toaster.showRes(message.res, *message.args.toTypedArray())
            viewModel.consumeMessage(message.id)
        }
    }

    // 页面内不再重复「我的」标题：工具栏已有（需求 3）。
    // 结构：应用信息卡 → 操作行（新建歌单在左、设置在右）→ 我的歌单列表。
    LazyColumn(
        modifier = modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 8.dp,
            bottom = bottomContentPadding + 8.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { AppInfoCard() }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(onClick = onOpenLocalMusic) {
                    Icon(
                        painter = painterResource(Res.drawable.outline_queue_music_24),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(text = stringResource(Res.string.local_music))
                }
                Spacer(Modifier.weight(1f))
                FilledTonalButton(onClick = onOpenSettings) {
                    Icon(
                        painter = painterResource(Res.drawable.ic_settings_24),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(text = stringResource(Res.string.settings))
                }
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, end = 4.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(Res.string.my_playlists_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                // 新建与导入合到一个菜单里，避免标题行放两个按钮。
                Box {
                    IconButton(onClick = { showActions = true }) {
                        Icon(
                            painter = painterResource(Res.drawable.baseline_more_vert_24),
                            contentDescription = stringResource(Res.string.my_playlists_actions),
                        )
                    }
                    DropdownMenu(
                        expanded = showActions,
                        onDismissRequest = { showActions = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text(text = stringResource(Res.string.new_playlist)) },
                            onClick = {
                                showActions = false
                                showCreateDialog = true
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(text = stringResource(Res.string.import_playlist)) },
                            onClick = {
                                showActions = false
                                showImportDialog = true
                            },
                        )
                    }
                }
            }
        }

        when {
            error != null -> item {
                LocalStateMessage(
                    text = stringResource(Res.string.home_load_failed),
                    modifier = Modifier.fillMaxWidth().height(180.dp),
                )
            }
            playlists.isNullOrEmpty() -> item {
                LocalStateMessage(
                    text = stringResource(Res.string.no_playlist),
                    modifier = Modifier.fillMaxWidth().height(180.dp),
                )
            }
            else -> items(
                playlists.orEmpty(),
                key = { it.id },
                contentType = { "mine_playlist_row" },
            ) { playlist ->
                MinePlaylistRow(playlist = playlist, onClick = { onOpenPlaylist(playlist.id) })
            }
        }
    }

    if (showImportDialog) {
        ImportPlaylistDialog(
            importing = importing,
            onDismiss = { showImportDialog = false },
            onConfirm = { link ->
                viewModel.importPlaylist(link) { playlistId ->
                    showImportDialog = false
                    // 导入成功后直接进详情页，用户可以马上播放或重命名。
                    if (playlistId != null) onOpenPlaylist(playlistId)
                }
            },
        )
    }

    if (showCreateDialog) {
        PlaylistNameDialog(
            title = stringResource(Res.string.new_playlist),
            initialName = "",
            onDismiss = { showCreateDialog = false },
            onConfirm = { name ->
                viewModel.create(name)
                showCreateDialog = false
            },
        )
    }
}

/** 顶部应用信息卡：图标、名称与版本号（需求 3）。 */
@Composable
private fun AppInfoCard() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        androidx.compose.foundation.Image(
            // 图标用 drawable 下的位图：mipmap/ic_launcher_round 是 adaptive-icon XML，
            // painterResource 只支持 VectorDrawable 与位图，直接引用会抛 IllegalArgumentException。
            painter = painterResource(Res.drawable.ic_app_logo),
            contentDescription = null,
            modifier = Modifier.size(64.dp).clip(RoundedCornerShape(16.dp)),
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(Res.string.app_name),
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                text = stringResource(Res.string.about_version, LocalCapabilities.current.versionName),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MinePlaylistRow(playlist: LocalPlaylist, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(72.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AsyncImage(
                model = playlist.cover,
                placeholder = painterResource(Res.drawable.ic_thumb_placeholder),
                error = painterResource(Res.drawable.ic_thumb_placeholder),
                contentDescription = null,
                modifier = Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = playlist.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // 导入歌单在曲目数前标注来源平台，与歌曲行样式一致。
                    playlist.sourcePlatform?.let { platform ->
                        PlatformTag(platform = platform)
                    }
                    Text(
                        text = stringResource(Res.string.playlist_song_count, playlist.songCount),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
internal fun PlaylistNameDialog(
    title: String,
    initialName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    val canConfirm = name.trim().isNotEmpty()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                label = { Text(text = stringResource(Res.string.playlist_name_hint)) },
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name.trim()) }, enabled = canConfirm) {
                Text(text = stringResource(Res.string.confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(Res.string.cancel))
            }
        },
    )
}

