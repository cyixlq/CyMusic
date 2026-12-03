package top.cyixlq.cymusic.navgation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import top.cyixlq.cymusic.ui.batch.BatchSongsScreen
import top.cyixlq.cymusic.ui.batch.BatchSwitchScreen
import top.cyixlq.cymusic.ui.boards.BoardDetailScreen
import top.cyixlq.cymusic.ui.home.HomeScreen
import top.cyixlq.cymusic.ui.mylist.MyPlaylistDetailScreen
import top.cyixlq.cymusic.ui.player.PlayerScreen
import top.cyixlq.cymusic.ui.playlists.PlaylistDetailScreen
import top.cyixlq.cymusic.ui.search.SearchScreen
import top.cyixlq.cymusic.ui.settings.AboutScreen
import top.cyixlq.cymusic.ui.settings.SettingsScreen
import top.cyixlq.cymusic.ui.theme.CyMusicTheme
import top.cyixlq.cymusic.update.UpdateCheckDialog
import top.cyixlq.cymusic.update.UpdateCheckResult
import androidx.compose.runtime.CompositionLocalProvider
import top.cyixlq.cymusic.AndroidIconTable
import top.cyixlq.cymusic.AndroidStringTable
import top.cyixlq.cymusic.data.AppContainer
import top.cyixlq.cymusic.data.LocalAppDependencies
import top.cyixlq.cymusic.ui.res.LocalIconTable
import top.cyixlq.cymusic.ui.res.LocalStringTable
import androidx.compose.ui.platform.LocalContext
import top.cyixlq.cymusic.ChannelConfig
import top.cyixlq.cymusic.playback.AndroidPlaybackUi
import top.cyixlq.cymusic.ui.AppCapabilities
import top.cyixlq.cymusic.ui.DownloadEnqueuer
import top.cyixlq.cymusic.ui.LocalCapabilities
import top.cyixlq.cymusic.ui.LocalDownloadEnqueuer
import top.cyixlq.cymusic.ui.AndroidSongActionHost
import top.cyixlq.cymusic.ui.LocalPlaybackUi
import top.cyixlq.cymusic.ui.LocalPlayerPlatform
import top.cyixlq.cymusic.ui.LocalDownloadPlatform
import top.cyixlq.cymusic.ui.LocalLocalMusicPlatform
import top.cyixlq.cymusic.ui.LocalSettingsPlatform
import top.cyixlq.cymusic.ui.LocalSongActionHost
import top.cyixlq.cymusic.ui.LocalToaster
import top.cyixlq.cymusic.ui.Toaster
import top.cyixlq.cymusic.ui.platform.AndroidDownloadPlatform
import top.cyixlq.cymusic.ui.platform.AndroidLocalMusicPlatform
import top.cyixlq.cymusic.ui.platform.AndroidPlayerPlatform
import top.cyixlq.cymusic.ui.platform.AndroidSettingsPlatform
import top.cyixlq.cymusic.ui.widget.enqueueBatchDownload

@Composable
fun AppNav(hooks: AppNavPlatformHooks) {
    val backStack = rememberNavBackStack(Route.Home)
    LocalNavController.set(backStack)
    val context = LocalContext.current
    val appContext = context.applicationContext
    val settingsPlatform = remember(appContext) { AndroidSettingsPlatform(appContext) }
    val downloadPlatform = remember(appContext) { AndroidDownloadPlatform(appContext) }
    val localMusicPlatform = remember(appContext) { AndroidLocalMusicPlatform(appContext) }
    CyMusicTheme {
        CompositionLocalProvider(
            LocalStringTable provides AndroidStringTable,
            LocalIconTable provides AndroidIconTable,
            // 阶段 6 Task 2：界面层从这里取应用级依赖。桌面端在 Task 7 接自己的容器。
            LocalAppDependencies provides AppContainer.dependencies(),
            // 共享 UI 的播放 / 提示 / 能力开关注入
            LocalPlaybackUi provides AndroidPlaybackUi,
            LocalToaster provides object : Toaster {
                override fun show(message: String) {
                    android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show()
                }

                override fun showResource(name: String) {
                    show(context.getString(AndroidStringTable.androidStringId(name)))
                }

                override fun showResource(name: String, vararg args: Any) {
                    show(context.getString(AndroidStringTable.androidStringId(name), *args))
                }
            },
            LocalCapabilities provides AppCapabilities(
                downloadsEnabled = ChannelConfig.downloadsEnabled,
                versionName = top.cyixlq.cymusic.BuildConfig.VERSION_NAME,
            ),
            LocalSongActionHost provides AndroidSongActionHost,
            LocalPlayerPlatform provides AndroidPlayerPlatform,
            LocalSettingsPlatform provides settingsPlatform,
            LocalDownloadPlatform provides downloadPlatform,
            LocalLocalMusicPlatform provides localMusicPlatform,
            LocalDownloadEnqueuer provides DownloadEnqueuer { songs ->
                enqueueBatchDownload(context, songs)
            },
        ) {
        // 启动时检查更新：有更新或请求失败时弹框（见 UpdateCheckDialog）。
        // 平台细节（读 versionCode / 发请求 / 跳链接）都在 AppNavPlatformHooks 后面。
        var updateResult by remember { mutableStateOf<UpdateCheckResult?>(null) }
        LaunchedEffect(Unit) {
            updateResult = hooks.checkUpdate()
        }
        updateResult?.let { result ->
            UpdateCheckDialog(
                result = result,
                onDismiss = { updateResult = null },
                onUpdate = { url -> hooks.openUpdateUrl(url) },
            )
        }
        NavDisplay(
            entryDecorators = listOf(
                // Add the default decorators for managing scenes and saving state
                rememberSaveableStateHolderNavEntryDecorator(),
                // Then add the view model store decorator
                rememberViewModelStoreNavEntryDecorator()
            ),
            backStack = backStack,
            onBack = { backStack.removeLastOrNull() },
            transitionSpec = {
                slideInHorizontally{ it } togetherWith scaleOut(targetScale = 0.92f)
            },
            popTransitionSpec = {
                scaleIn(initialScale = 0.92f) togetherWith slideOutHorizontally { it }
            },
            predictivePopTransitionSpec = {
                // 可预测性返回动画和退出动画保持一致
                scaleIn(initialScale = 0.92f) togetherWith slideOutHorizontally { it }
            },
            entryProvider = { key ->
                when(key) {
                    is Route.Home -> NavEntry(key) {
                        HomeScreen()
                    }
                    is Route.Search -> NavEntry(key) {
                        SearchScreen()
                    }
                    is Route.PlaylistDetail -> NavEntry(key) {
                        PlaylistDetailScreen(
                            platform = key.platform,
                            playlistId = key.playlistId,
                            onBack = { backStack.removeLastOrNull() },
                        )
                    }
                    is Route.MyPlaylistDetail -> NavEntry(key) {
                        MyPlaylistDetailScreen(
                            playlistId = key.playlistId,
                            onBack = { backStack.removeLastOrNull() },
                        )
                    }
                    is Route.Settings -> NavEntry(key) {
                        SettingsScreen(
                            onBack = { backStack.removeLastOrNull() },
                            onOpenAbout = { backStack.add(Route.About) },
                            onOpenDesktopLyric = { backStack.add(Route.DesktopLyricSettings) },
                        )
                    }
                    is Route.DesktopLyricSettings -> NavEntry(key) {
                        top.cyixlq.cymusic.ui.settings.DesktopLyricSettingsScreen(
                            onBack = { backStack.removeLastOrNull() },
                        )
                    }
                    is Route.BoardDetail -> NavEntry(key) {
                        BoardDetailScreen(
                            platform = key.platform,
                            boardId = key.boardId,
                            boardName = key.boardName,
                            boardCover = key.boardCover,
                            boardUpdateNote = key.boardUpdateNote,
                            onBack = { backStack.removeLastOrNull() },
                        )
                    }
                    is Route.LocalMusic -> NavEntry(key) {
                        top.cyixlq.cymusic.ui.localmusic.LocalMusicScreen(
                            onBack = { backStack.removeLastOrNull() },
                        )
                    }
                    is Route.About -> NavEntry(key) {
                        AboutScreen(onBack = { backStack.removeLastOrNull() })
                    }
                    is Route.SongFilter -> NavEntry(key) {
                        top.cyixlq.cymusic.ui.songfilter.SongFilterScreen(
                            onBack = { backStack.removeLastOrNull() },
                        )
                    }
                    is Route.AddToPlaylist -> NavEntry(key) {
                        top.cyixlq.cymusic.ui.mylist.AddToPlaylistScreen(
                            onBack = { backStack.removeLastOrNull() },
                        )
                    }
                    is Route.BatchSongs -> NavEntry(key) {
                        BatchSongsScreen(
                            removeFromPlaylistId = key.removeFromPlaylistId,
                            onBack = { backStack.removeLastOrNull() },
                        )
                    }
                    is Route.BatchSwitch -> NavEntry(key) {
                        BatchSwitchScreen(
                            playlistId = key.playlistId,
                            songs = top.cyixlq.cymusic.ui.batch.BatchSwitchSnapshot.songs,
                            onBack = { backStack.removeLastOrNull() },
                        )
                    }
                    is Route.Player -> NavEntry(
                        key = key,
                        metadata = NavDisplay.transitionSpec {
                            slideInVertically { it } togetherWith scaleOut(targetScale = 0.92f)
                        } + NavDisplay.popTransitionSpec {
                            scaleIn(initialScale = 0.92f) togetherWith slideOutVertically { it }
                        } + NavDisplay.predictivePopTransitionSpec {
                            scaleIn(initialScale = 0.92f) togetherWith slideOutVertically { it }
                        }
                    ) {
                        PlayerScreen()
                    }
                    else -> NavEntry(key) { Text("Unknown route") }
                }
            }
        )
    }
    }
}

