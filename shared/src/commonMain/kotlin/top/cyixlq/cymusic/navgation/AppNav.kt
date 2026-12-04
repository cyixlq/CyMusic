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
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.baseline_person_24
import top.cyixlq.cymusic.resources.outline_local_fire_department_24
import top.cyixlq.cymusic.resources.outline_playlist_play_24
import top.cyixlq.cymusic.resources.search
import top.cyixlq.cymusic.resources.tab_boards
import top.cyixlq.cymusic.resources.tab_mine
import top.cyixlq.cymusic.resources.tab_playlists
import top.cyixlq.cymusic.ui.batch.BatchSongsScreen
import top.cyixlq.cymusic.ui.batch.BatchSwitchScreen
import top.cyixlq.cymusic.ui.boards.BoardDetailScreen
import top.cyixlq.cymusic.ui.home.HomeScreen
import top.cyixlq.cymusic.ui.home.HomeTab
import top.cyixlq.cymusic.ui.mylist.MyPlaylistDetailScreen
import top.cyixlq.cymusic.ui.player.PlayerScreen
import top.cyixlq.cymusic.ui.playlists.PlaylistDetailScreen
import top.cyixlq.cymusic.ui.res.homeTabTitleOf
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
    // 宽屏下 HomeScreen 只是主窗格的内容，把导航栏放进去会让侧栏
    // 只占窗格高度，辅助窗格没有导航入口。
    //
    // 可见性判断不能只看栈顶。`SupportingPaneSceneStrategy` 下，点歌单会在
    // 栈顶压入 `PlaylistDetail`，但**首页仍作为主窗格显示着**——此时导航区
    // 若隐藏，用户就被困在详情页里出不去了。所以判据是「栈里还有没有首页」，
    // 而不是「栈顶是不是首页」。
    //
    // 二级页是否全屏由各自的路由语义决定：设置、关于这类独占页面会把首页留在
    // 栈底但整页覆盖，需要隐藏导航区。用一个白名单表达这个区别。
    val backStackKey = backStack.lastOrNull()
    val hasHomeInStack = backStack.any { it is Route.Home }
    // 显示条件：栈里有首页，且栈顶不是「独占整页」的二级页。
    // 歌单/榜单详情属于窗格内容（栈顶是它，但首页仍在旁边），导航区要留着。
    val showNavigation =
        hasHomeInStack && (backStackKey as? Route)?.isFullScreen() == false
    val navState = rememberNavigationSuiteScaffoldState()
    LaunchedEffect(showNavigation) {
        if (showNavigation) navState.show() else navState.hide()
    }
    // 页签高亮沿用栈里那份首页的页签（栈顶可能是详情页）。
    val homeEntry = backStack.lastOrNull { it is Route.Home } as? Route.Home
    val currentTab = homeEntry?.tab ?: HomeTab.PLAYLISTS
    // 页签切换 = 替换栈里的 Home，而不是入栈新条目（否则会堆出一串 Home）。
    // 详情页在栈顶时也要能切页签（桌面宽屏下导航区一直可见）。
    val onTabChange: (Int) -> Unit = { tab ->
        val idx = backStack.indexOfLast { it is Route.Home }
        if (idx >= 0) {
            val home = backStack[idx] as Route.Home
            if (home.tab != tab) {
                backStack[idx] = Route.Home(tab)
                // 切页签时把详情从栈里摘掉：换页签意味着换列表，
                // 上一个页签的详情没有意义，留着会让宽屏下显示错位的内容。
                while (backStack.size > idx + 1) backStack.removeAt(backStack.lastIndex)
            }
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
                icon = Res.drawable.outline_playlist_play_24,
                label = Res.string.tab_playlists,
            )
            HomeTabItem(
                selected = currentTab == HomeTab.BOARDS,
                onClick = { onTabChange(HomeTab.BOARDS) },
                icon = Res.drawable.outline_local_fire_department_24,
                label = Res.string.tab_boards,
            )
            HomeTabItem(
                selected = currentTab == HomeTab.MINE,
                onClick = { onTabChange(HomeTab.MINE) },
                icon = Res.drawable.baseline_person_24,
                label = Res.string.tab_mine,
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
                text = stringResource(homeTabTitleOf(tab)),
                style = MaterialTheme.typography.titleLarge,
            )
        },
        actions = {
            androidx.compose.material3.IconButton(onClick = onSearch) {
                Icon(
                    painter = painterResource(Res.drawable.search),
                    contentDescription = stringResource(Res.string.search),
                )
            }
        },
    )
}

/**
 * 该路由是否是「独占整页」——会把首页盖住，因此要隐藏导航区。
 *
 * 判断依据是**页面是否是窗格内容**，而不是它是否在栈顶：
 * - 歌单/榜单详情 → 窗格内容，首页仍在旁边显示 → 保留导航区
 * - 设置/关于/播放页/搜索等 → 整页覆盖 → 隐藏导航区
 *
 * 穷尽 `when`：新增 `Route` 子类若不在这里归类，编译会失败，逼你显式表态，
 * 避免又出现「加了新页面却忘了决定导航区该不该显示」这类问题。
 */
private fun Route.isFullScreen(): Boolean = when (this) {
    // 窗格内容：与首页并排或作为其详情，首页仍在显示。
    is Route.Home,
    is Route.PlaylistDetail,
    is Route.MyPlaylistDetail,
    is Route.BoardDetail,
    -> false

    // 整页覆盖：首页被完全盖住，隐藏导航区（页面自带返回）。
    is Route.Player,
    is Route.Search,
    is Route.Settings,
    is Route.LocalMusic,
    is Route.SongFilter,
    is Route.AddToPlaylist,
    is Route.BatchSongs,
    is Route.BatchSwitch,
    is Route.About,
    is Route.DesktopLyricSettings,
    -> true
}

/** 导航区的一个页签。抽出来避免三段几乎相同的 `NavigationSuiteItem` 重复。 */
@Composable
private fun HomeTabItem(
    selected: Boolean,
    onClick: () -> Unit,
    icon: DrawableResource,
    label: StringResource,
) {
    NavigationSuiteItem(
        selected = selected,
        onClick = onClick,
        icon = { Icon(painterResource(icon), contentDescription = null) },
        label = { Text(stringResource(label)) },
    )
}

