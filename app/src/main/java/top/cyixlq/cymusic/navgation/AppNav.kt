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
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import top.cyixlq.cymusic.ui.batch.BatchSongsScreen
import top.cyixlq.cymusic.ui.batch.BatchSwitchScreen
import top.cyixlq.cymusic.ui.boards.BoardDetailScreen
import top.cyixlq.cymusic.ui.player.PlayerScreen
import top.cyixlq.cymusic.ui.home.HomeScreen
import top.cyixlq.cymusic.ui.mylist.MyPlaylistDetailScreen
import top.cyixlq.cymusic.ui.playlists.PlaylistDetailScreen
import top.cyixlq.cymusic.ui.search.SearchScreen
import top.cyixlq.cymusic.ui.settings.AboutScreen
import top.cyixlq.cymusic.ui.settings.SettingsScreen
import top.cyixlq.cymusic.ui.theme.CyMusicTheme

@Composable
fun AppNav() {
    val backStack = rememberNavBackStack(Route.Home)
    LocalNavController.set(backStack)
    CyMusicTheme {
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
                    is Route.CreatePlaylist -> NavEntry(key) {
                        top.cyixlq.cymusic.ui.mylist.CreatePlaylistScreen(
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

