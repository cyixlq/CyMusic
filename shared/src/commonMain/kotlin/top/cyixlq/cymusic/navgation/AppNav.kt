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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.compose.material3.adaptive.navigation3.rememberListDetailSceneStrategy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.savedstate.serialization.SavedStateConfiguration
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import kotlinx.serialization.modules.subclass
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import top.cyixlq.cymusic.ui.batch.BatchSongsScreen
import top.cyixlq.cymusic.ui.res.uiString
import top.cyixlq.cymusic.ui.batch.BatchSwitchScreen
import top.cyixlq.cymusic.ui.boards.BoardDetailScreen
import top.cyixlq.cymusic.ui.home.HomeScreen
import top.cyixlq.cymusic.ui.mylist.MyPlaylistDetailScreen
import top.cyixlq.cymusic.ui.player.PlayerScreen
import top.cyixlq.cymusic.ui.playlists.PlaylistDetailScreen
import top.cyixlq.cymusic.ui.search.SearchScreen
import top.cyixlq.cymusic.ui.settings.AboutScreen
import top.cyixlq.cymusic.ui.settings.SettingsScreen
import top.cyixlq.cymusic.update.UpdateCheckDialog
import top.cyixlq.cymusic.update.UpdateCheckResult

/**
 * 共享导航：路由表 + 转场动画。
 *
 * **不负责**主题注入、依赖注入与平台能力注入——那些由各端入口在调用前铺好。
 * 这样同一个 `AppNav` 在 Android 与桌面都能用，而两端的注入内容本来就不同
 * （Android 有 Toast、渠道开关、液态玻璃，桌面暂时没有）。
 */
/**
 * 路由的序列化配置。
 *
 * **必须手写**：Android 的 `rememberNavBackStack` 有反射重载，非 Android 只有
 * 这一个接收 `SavedStateConfiguration` 的重载。漏注册一个 `Route` 子类，
 * 编译与单测都不会报错，要到桌面端恢复导航栈时才炸——`RouteSerializationTest`
 * 就是为了守住这一点。
 */
private val routeSavedStateConfiguration: SavedStateConfiguration =
    SavedStateConfiguration {
        serializersModule = SerializersModule {
            polymorphic(NavKey::class) {
                subclass(Route.Home::class, Route.Home.serializer())
                subclass(Route.Player::class, Route.Player.serializer())
                subclass(Route.Search::class, Route.Search.serializer())
                subclass(Route.PlaylistDetail::class, Route.PlaylistDetail.serializer())
                subclass(Route.MyPlaylistDetail::class, Route.MyPlaylistDetail.serializer())
                subclass(Route.Settings::class, Route.Settings.serializer())
                subclass(Route.BoardDetail::class, Route.BoardDetail.serializer())
                subclass(Route.LocalMusic::class, Route.LocalMusic.serializer())
                subclass(Route.SongFilter::class, Route.SongFilter.serializer())
                subclass(Route.AddToPlaylist::class, Route.AddToPlaylist.serializer())
                subclass(Route.BatchSongs::class, Route.BatchSongs.serializer())
                subclass(Route.BatchSwitch::class, Route.BatchSwitch.serializer())
                subclass(Route.About::class, Route.About.serializer())
                subclass(Route.DesktopLyricSettings::class, Route.DesktopLyricSettings.serializer())
            }
        }
    }

@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun AppNav(hooks: AppNavPlatformHooks) {
    val backStack = rememberNavBackStack(routeSavedStateConfiguration, Route.Home)
    LocalNavController.set(backStack)

    // 列表-详情双窗格：窗口够宽（平板横屏 / 桌面）时左右并排，窄屏退回单栏。
    // 断点由 Material3 Adaptive 依据窗口宽度决定，不手写。
    val listDetailStrategy = rememberListDetailSceneStrategy<NavKey>()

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
        NavDisplay<NavKey>(
            entryDecorators = listOf(
                // Add the default decorators for managing scenes and saving state
                rememberSaveableStateHolderNavEntryDecorator(),
                // Then add the view model store decorator
                rememberViewModelStoreNavEntryDecorator()
            ),
            sceneStrategies = listOf(listDetailStrategy),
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
                    is Route.Home -> NavEntry(
                        key = key,
                        // 列表窗格。detailPlaceholder 是宽屏下右侧还没选歌单时显示的占位，
                        // 不做的话右侧会是一块空白。
                        metadata = ListDetailSceneStrategy.listPane(
                            detailPlaceholder = {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = uiString("pls_select_playlist"),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            },
                        ),
                    ) {
                        HomeScreen()
                    }
                    is Route.Search -> NavEntry(key) {
                        SearchScreen()
                    }
                    is Route.PlaylistDetail -> NavEntry(
                        key = key,
                        metadata = ListDetailSceneStrategy.detailPane(),
                    ) {
                        PlaylistDetailScreen(
                            platform = key.platform,
                            playlistId = key.playlistId,
                            onBack = { backStack.removeLastOrNull() },
                        )
                    }
                    is Route.MyPlaylistDetail -> NavEntry(
                        key = key,
                        metadata = ListDetailSceneStrategy.detailPane(),
                    ) {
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
                    is Route.BoardDetail -> NavEntry(
                        key = key,
                        metadata = ListDetailSceneStrategy.detailPane(),
                    ) {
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

