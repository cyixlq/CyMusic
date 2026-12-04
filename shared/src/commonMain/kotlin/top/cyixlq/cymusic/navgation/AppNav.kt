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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteItem
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.rememberNavigationSuiteScaffoldState
import androidx.compose.material3.adaptive.navigation3.SupportingPaneSceneStrategy
import androidx.compose.material3.adaptive.navigation3.rememberSupportingPaneSceneStrategy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import top.cyixlq.cymusic.ui.res.uiIcon
import top.cyixlq.cymusic.ui.res.uiString
import top.cyixlq.cymusic.ui.batch.BatchSwitchScreen
import top.cyixlq.cymusic.ui.boards.BoardDetailScreen
import top.cyixlq.cymusic.ui.home.HomeScreen
import top.cyixlq.cymusic.ui.home.HomeTab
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

@OptIn(ExperimentalMaterial3AdaptiveApi::class, ExperimentalMaterial3Api::class)
@Composable
fun AppNav(hooks: AppNavPlatformHooks) {
    val backStack = rememberNavBackStack(routeSavedStateConfiguration, Route.Home())
    LocalNavController.set(backStack)

    // 主内容 + 辅助窗格，而不是列表-详情。
    //
    // 关键差别：`ListDetailSceneStrategy` 在宽屏下**总是**占用详情窗格，
    // 没选中歌单时右侧也要留一块 placeholder 空白；而 `SupportingPaneSceneStrategy`
    // 只在真的压入了一个辅助条目（歌单/榜单详情）时才分栏，否则主内容独占整宽。
    // 这正是桌面端期望的行为：
    // - 没选歌单 → 主内容（列表）占满；
    // - 选了歌单/榜单 → 右侧出现详情，主内容自动收窄；
    // - 切到「我的」页签 → 没有辅助条目，重新占满。
    val listDetailStrategy = rememberSupportingPaneSceneStrategy<NavKey>()

    // 导航区**必须**包住整个 NavDisplay，而不是放进 HomeScreen：
    // 宽屏下 HomeScreen 只是列表窗格的内容，把导航栏放进去会让侧栏
    // 只占列表窗格高度，详情窗格没有导航入口。
    //
    // 只有首页显示导航栏；进入详情/设置等二级页后隐藏（二级页有自己的返回路径）。
    val backStackKey = backStack.lastOrNull()
    val showNavigation = backStackKey is Route.Home
    val navState = rememberNavigationSuiteScaffoldState()
    LaunchedEffect(showNavigation) {
        if (showNavigation) navState.show() else navState.hide()
    }
    val currentTab = (backStackKey as? Route.Home)?.tab ?: HomeTab.PLAYLISTS
    // 页签切换 = 替换栈顶的 Home，而不是入栈新条目（否则会堆出一串 Home）。
    val onTabChange: (Int) -> Unit = { tab ->
        if (backStackKey is Route.Home && backStackKey.tab != tab) {
            backStack[backStack.lastIndex] = Route.Home(tab)
        }
    }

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
    NavigationSuiteScaffold(
        modifier = Modifier.fillMaxSize(),
        state = navState,
        navigationItems = {
            HomeTabItem(
                selected = currentTab == HomeTab.PLAYLISTS,
                onClick = { onTabChange(HomeTab.PLAYLISTS) },
                icon = "outline_playlist_play_24",
                labelKey = "tab_playlists",
            )
            HomeTabItem(
                selected = currentTab == HomeTab.BOARDS,
                onClick = { onTabChange(HomeTab.BOARDS) },
                icon = "outline_local_fire_department_24",
                labelKey = "tab_boards",
            )
            HomeTabItem(
                selected = currentTab == HomeTab.MINE,
                onClick = { onTabChange(HomeTab.MINE) },
                icon = "baseline_person_24",
                labelKey = "tab_mine",
            )
        },
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 顶栏放在 NavDisplay **外面**：宽屏双窗格时它要横跨「列表 + 详情」，
            // 放进 HomeScreen 会让详情窗格顶部留一条空白带。
            if (showNavigation) {
                HomeTopBar(
                    tab = currentTab,
                    onSearch = { backStack.add(Route.Search) },
                )
            }
            NavDisplay<NavKey>(
            modifier = Modifier.fillMaxSize(),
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
                        // 主内容窗格。没有辅助条目（详情）时独占整宽。
                        metadata = SupportingPaneSceneStrategy.mainPane(),
                    ) {
                        HomeScreen(tab = key.tab, onTabChange = onTabChange)
                    }
                    is Route.Search -> NavEntry(key) {
                        SearchScreen()
                    }
                    is Route.PlaylistDetail -> NavEntry(
                        key = key,
                        metadata = SupportingPaneSceneStrategy.supportingPane(),
                    ) {
                        PlaylistDetailScreen(
                            platform = key.platform,
                            playlistId = key.playlistId,
                            onBack = { backStack.removeLastOrNull() },
                        )
                    }
                    is Route.MyPlaylistDetail -> NavEntry(
                        key = key,
                        metadata = SupportingPaneSceneStrategy.supportingPane(),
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
                        metadata = SupportingPaneSceneStrategy.supportingPane(),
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
    }
}

/**
 * 首页顶栏：横跨整个内容区（含双窗格的列表 + 详情）。
 *
 * 标题随页签变化，搜索入口固定在右侧。宽度由外层决定，
 * 因此窄屏单栏与宽屏双窗格下都能铺满。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeTopBar(tab: Int, onSearch: () -> Unit) {
    androidx.compose.material3.TopAppBar(
        modifier = Modifier.fillMaxWidth(),
        title = {
            Text(
                text = uiString(HomeTab.titleKey(tab)),
                style = MaterialTheme.typography.titleLarge,
            )
        },
        actions = {
            androidx.compose.material3.IconButton(onClick = onSearch) {
                Icon(painter = uiIcon("search"), contentDescription = uiString("search"))
            }
        },
    )
}

/** 导航区的一个页签。抽出来避免三段几乎相同的 `NavigationSuiteItem` 重复。 */
@Composable
private fun HomeTabItem(
    selected: Boolean,
    onClick: () -> Unit,
    icon: String,
    labelKey: String,
) {
    NavigationSuiteItem(
        selected = selected,
        onClick = onClick,
        icon = { Icon(uiIcon(icon), contentDescription = null) },
        label = { Text(uiString(labelKey)) },
    )
}

