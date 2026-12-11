package top.cyixlq.cymusic.navgation

import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective
import androidx.compose.material3.adaptive.navigation.BackNavigationBehavior
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.compose.material3.adaptive.navigation3.rememberListDetailSceneStrategy
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteItem
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.rememberNavigationSuiteScaffoldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import androidx.savedstate.serialization.SavedStateConfiguration
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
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
import top.cyixlq.cymusic.ui.LocalPlaybackUi
import top.cyixlq.cymusic.ui.PlaybackErrorToasts
import top.cyixlq.cymusic.ui.SonnerToasterProvider
import top.cyixlq.cymusic.ui.SonnerToasterSurface
import top.cyixlq.cymusic.ui.batch.BatchSongsScreen
import top.cyixlq.cymusic.ui.batch.BatchSwitchScreen
import top.cyixlq.cymusic.ui.boards.BoardDetailScreen
import top.cyixlq.cymusic.ui.home.HomeScreen
import top.cyixlq.cymusic.ui.home.HomeTab
import top.cyixlq.cymusic.ui.mylist.MyPlaylistDetailScreen
import top.cyixlq.cymusic.ui.player.PlayerScreen
import top.cyixlq.cymusic.ui.playlists.PlaylistDetailScreen
import top.cyixlq.cymusic.ui.settings.AboutScreen
import top.cyixlq.cymusic.ui.settings.SettingsScreen
import top.cyixlq.cymusic.ui.widget.DetailPlaceholder
import top.cyixlq.cymusic.ui.widget.LocalGlobalPlayerBar
import top.cyixlq.cymusic.ui.widget.PLAYER_CARD_RESERVED_HEIGHT
import top.cyixlq.cymusic.ui.widget.PlayerCard
import top.cyixlq.cymusic.update.ProcessUpdateCheckSession
import top.cyixlq.cymusic.update.UpdateCheckDialog

/**
 * 共享导航：路由表 + 转场动画。
 *
 * **不负责**主题注入、依赖注入与平台能力注入——那些由各端入口在调用前铺好。
 * 这样同一个 `AppNav` 在 Android 与桌面都能用，而两端的注入内容本来就不同
 * （Android 有渠道开关、液态玻璃，桌面暂时没有）。
 *
 * **提示也不在这里**：`SonnerToasterProvider` / `SonnerToasterSurface` 由本文件
 * 自己铺（见 [AppNav] 函数体），两端共用同一套，各端入口不再注入 `Toaster`。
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
                subclass(Route.DetailPlaceholder::class, Route.DetailPlaceholder.serializer())
            }
        }
    }

@OptIn(ExperimentalMaterial3AdaptiveApi::class, ExperimentalMaterial3Api::class)
@Composable
fun AppNav(hooks: AppNavPlatformHooks) {
    // 提示宿主必须包住整个 `AppNav`：`LocalToaster` 要是 `NavDisplay` 的**祖先**，
    // 页面里的 `LocalToaster.current` 才读得到 Sonner 实现。放在本函数外面
    // （例如各端入口里）会让页面拿不到、提示全部静默。
    SonnerToasterProvider {
        // 播放失败的观察点必须在这里，**不能**留在各端入口：`LocalToaster` 由上面的
        // provider 提供，观察方一旦跑到 provider 外面（桌面入口曾经就是这么写的），
        // 读到的就是 `NoopToaster`，提示静默丢弃——而这是删掉桌面播放条之后
        // 唯一剩下的失败反馈通道。
        PlaybackErrorToasts()
        AppNavContent(hooks)
    }
}

@OptIn(ExperimentalMaterial3AdaptiveApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun AppNavContent(hooks: AppNavPlatformHooks) {
    val backStack = rememberNavBackStack(routeSavedStateConfiguration, Route.Home())
    LocalNavController.set(backStack)

    // 列表-详情三栏。首页是 List 窗格，其它页面是 Detail 窗格。
    //
    // `PopUntilContentChange` 不能换成默认值 `PopUntilScaffoldValueChange`：
    // 后者按「窗格值是否变化」判断返回落点，而 [Home, Search] 与 [Home, Search, X]
    // 的窗格值相同（都是 Primary+Secondary 展开），于是一次返回会连弹两个条目，
    // 把搜索页连同查询词一起丢掉。
    //
    // 也不能开 `shouldHandleSinglePaneLayout`：那会让 Material3 scaffold 接管窄屏单栏，
    // 返回栈语义与当前实现完全不同。窄屏必须继续走 NavDisplay 的单页回退。
    val listDetailStrategy = rememberListDetailSceneStrategy<NavKey>(
        backNavigationBehavior = BackNavigationBehavior.PopUntilContentChange,
    )

    // 导航区**必须**包住整个 NavDisplay，而不是放进 HomeScreen：
    // 宽屏下 HomeScreen 只是列表窗格的内容，把导航栏放进去会让侧栏
    // 只占窗格高度，详情窗格没有导航入口。
    //
    // 可见性判断不能只看栈顶。点歌单会在栈顶压入 `PlaylistDetail`，
    // 但**首页仍作为列表窗格显示着**——此时导航区若隐藏，用户就被困在
    // 详情页里出不去了。所以判据是「栈里还有没有首页」，而不是「栈顶是不是首页」。
    //
    // 唯一的例外是播放页：它是**唯一**没有窗格元数据的整页路由
    // （`NavDisplay.transitionSpec` 竖滑，不是 `detailPane()`），盖住整个窗口，
    // 因此导航区与顶栏一起隐藏。其余页面（含设置/关于/本地音乐/搜索）都是
    // `detailPane()`：窄屏下它们占满一栏看起来像整页，宽屏下则与首页并排——
    // 两种形态都该留着导航区。
    //
    // **不要**再按路由白名单判断「是否整页」：Task 2 把所有二级页改成 detailPane 后，
    // 白名单会让宽屏下的搜索/设置页旁边留一个没有顶栏、没有导航区的裸列表。
    // 全屏页：占满整个窗口、不要导航区、不要卡片。
    //
    // - 播放页：唯一整页路由（竖滑转场），自带完整控件。
    // - 多选页（需求 4）：批量操作需要整屏，且此时用户在「挑歌」而不是听歌，
    //   卡片会挡住底部操作条。**只隐藏、不预留**（不留底部空白）。
    // - 添加歌单页（需求 6）：也整屏，但**保留**卡片——用户可能边选歌单边切歌。
    val lastRoute = backStack.lastOrNull()
    val isPlayerRoute = lastRoute is Route.Player
    val isBatchRoute = lastRoute is Route.BatchSongs
    val isAddToPlaylistRoute = lastRoute is Route.AddToPlaylist
    // 窄屏下「二级页 = 全屏页」的判定放在下面拿到 isWide 之后再算，
    // 因为同一个路由在宽屏下是第三栏、窄屏下才是整页。
    val isFixedFullScreenRoute = isPlayerRoute || isBatchRoute || isAddToPlaylistRoute
    val navState = rememberNavigationSuiteScaffoldState()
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
    //
    // **会话必须放在进程级对象里，不能是 `remember`**：`MainActivity` 没有声明
    // `configChanges`，转屏会重建 Activity、整套组合重跑。用 `remember` 的话每转一次屏
    // 就多请求一次更新接口，有更新就再弹一次框（实测问题）。会话挂在
    // [ProcessUpdateCheckSession] 上，`started` 一旦置位，本进程内不再请求。
    val updateSession = ProcessUpdateCheckSession
    LaunchedEffect(updateSession) {
        updateSession.ensureChecked { hooks.checkUpdate() }
    }
    updateSession.result?.let { result ->
        UpdateCheckDialog(
            result = result,
            onDismiss = { updateSession.dismiss() },
            onUpdate = { url -> hooks.openUpdateUrl(url) },
        )
    }
    // 宽度判定用最外层的 `BoxWithConstraints`：它测的是**窗口**宽度。
    // 里面 `NavigationSuiteScaffold` 的内容区已经扣掉了 rail / 底部栏，
    // 在那里测会把「窗口 673dp（Medium，导航变侧栏）」误判成 compact。
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val compact = maxWidth < 600.dp
        // 「宽屏」的判据**直接复用策略自己的 directive**，而不是另写一个断点：
        // `rememberListDetailSceneStrategy` 默认就取
        // `calculatePaneScaffoldDirective(currentWindowAdaptiveInfoV2())`，
        // 而它是否分两栏完全由 `maxHorizontalPartitions` 决定。
        // 两者用同一个函数，就不可能对不上（未来断点调整也自动跟随）。
        //
        // 不能用 `BoxWithConstraints` 的 `maxWidth` 代替——那测的是
        // `NavigationSuiteScaffold` 的**内容区**宽度，Expanded 下已扣掉 96dp 导航栏
        // （实测窗口 1280dp → 内容 1184dp，窗口 900dp → 内容 804dp）。
        // 用内容宽度会把 840–935dp 这段窗口误判成「窄屏」，哨兵该在的时候不在。
        val isWide =
            calculatePaneScaffoldDirective(currentWindowAdaptiveInfoV2())
                .maxHorizontalPartitions >= 2

        // 窄屏下二级页要按**整页**处理（占满整个窗口、不要导航区）。
        //
        // 宽屏下这些页面是第三栏（左侧列表仍可见，导航区仍有意义）；
        // 窄屏下它们铺满整屏、NavigationSuiteScaffold 的列表根本不在屏幕上，
        // 留着底部导航栏只会既浪费高度又容易误触——用户点别的页签既回不到
        // 列表也看不出发生了什么，观感上像「点不动」。
        //
        // 判断依据是 `isWide` 而不是路由白名单：同一个 `Route.Settings`
        // 在宽屏是第三栏、窄屏是整页，两种形态差一个导航区。
        val showNavigation = shouldShowNavigation(
            backStack = backStack,
            isWide = isWide,
            fixedFullScreen = isFixedFullScreenRoute,
        )
        LaunchedEffect(showNavigation) {
            if (showNavigation) navState.show() else navState.hide()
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
                    selected = currentTab == HomeTab.SEARCH,
                    onClick = { onTabChange(HomeTab.SEARCH) },
                    icon = Res.drawable.search,
                    label = Res.string.search,
                )
                HomeTabItem(
                    selected = currentTab == HomeTab.MINE,
                    onClick = { onTabChange(HomeTab.MINE) },
                    icon = Res.drawable.baseline_person_24,
                    label = Res.string.tab_mine,
                )
            },
        ) {
            // 宽屏要保证首页之上至少有一个 detail 条目，窄屏则不能留哨兵。
            // 转屏 / 改窗口宽度时 `isWide` 变化触发本 effect。
            // （`isWide` 已在外层 `BoxWithConstraints` 里算好，见那里的注释。）
            LaunchedEffect(isWide) {
                maintainDetailSentinel(backStack, isWide)
            }

            // 卡片是否可见，与页面是否需要为它让出底部空间是**同一个条件**——
            // 抽成一处，避免「卡片显示了但列表没预留」或反之。
            val playbackState by LocalPlaybackUi.current.state.collectAsStateWithLifecycle()
            // 多选页隐藏卡片；添加歌单页保留（需求 4 / 6 的差别就在这里）。
            val showPlayerCard = playbackState.currentPlayInfo != null &&
                !isPlayerRoute && !isBatchRoute
            val playerBarHeight = if (showPlayerCard) PLAYER_CARD_RESERVED_HEIGHT else 0.dp

            // 内容层要能被全局播放卡片的玻璃折射，所以 backdrop 必须包住 NavDisplay。
            // 这是把卡片从各页面提上来的核心收益：页面里的 backdrop 只能折射自己那一屏。
            val backgroundColor = MaterialTheme.colorScheme.background
            val backdrop = rememberLayerBackdrop {
                drawRect(backgroundColor)
                drawContent()
            }

            CompositionLocalProvider(LocalGlobalPlayerBar provides playerBarHeight) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .layerBackdrop(backdrop),
                    ) {
                        // 顶栏已删除（需求 3）：搜索变成首页的一页，导航区里有入口，
                        // 内容页不再需要一条仅有标题与搜索按钮的条。
                        NavDisplay<NavKey>(
                            // 全屏页（多选 / 添加歌单）的内容在宽窗下由各页自己限宽；
                            // 这里不额外约束，避免把双窗格布局也一起收窄。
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
                                        // **contentKey 必须与页签无关**。
                                        //
                                        // 切页签是把 `Route.Home(tab)` 换成一个新实例；默认的
                                        // contentKey 由 key 推导，`Home(0)` 与 `Home(2)` 不相等，
                                        // 于是 NavDisplay 当成「新页面」播放下面的全局转场
                                        // （滑入 + 缩小），两层同时绘制就出现画面重叠。
                                        //
                                        // 手机窄屏走 `SinglePaneScene`，它的 scene.key 正是
                                        // `entries.last().contentKey`，所以这个问题只在窄屏可见。
                                        // 固定成常量后，换页签被识别为「同一个页面换了内容」，
                                        // 转场交给 HomeScreen 内部的 HorizontalPager。
                                        contentKey = HOME_CONTENT_KEY,
                                        // 列表窗格。`detailPlaceholder` 是**兜底**：宽屏下若栈里
                                        // 一时没有 detail 条目（例如返回把哨兵弹掉了），
                                        // 第三栏仍然渲染占位而不是塌陷。
                                        metadata = ListDetailSceneStrategy.listPane(
                                            detailPlaceholder = { DetailPlaceholder() },
                                        ),
                                    ) {
                                        HomeScreen(tab = key.tab, onTabChange = onTabChange)
                                    }
                                    // 哨兵本身也是 detail 窗格：它就是要“占住”第三栏。
                                    is Route.DetailPlaceholder -> NavEntry(
                                        key = key,
                                        metadata = ListDetailSceneStrategy.detailPane(),
                                    ) {
                                        DetailPlaceholder()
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
                                    is Route.Settings -> NavEntry(
                                        key = key,
                                        metadata = ListDetailSceneStrategy.detailPane(),
                                    ) {
                                        SettingsScreen(
                                            onBack = { backStack.removeLastOrNull() },
                                            // 设置页在第三栏：它点出的两个子页都要入栈，
                                            // 返回才能落回设置页而不是直接回到首页。
                                            onOpenAbout = { backStack.openAsChild(Route.About) },
                                            onOpenDesktopLyric = { backStack.openAsChild(Route.DesktopLyricSettings) },
                                        )
                                    }
                                    is Route.DesktopLyricSettings -> NavEntry(
                                        key = key,
                                        metadata = ListDetailSceneStrategy.detailPane(),
                                    ) {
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
                                    is Route.LocalMusic -> NavEntry(
                                        key = key,
                                        metadata = ListDetailSceneStrategy.detailPane(),
                                    ) {
                                        top.cyixlq.cymusic.ui.localmusic.LocalMusicScreen(
                                            onBack = { backStack.removeLastOrNull() },
                                        )
                                    }
                                    is Route.About -> NavEntry(
                                        key = key,
                                        metadata = ListDetailSceneStrategy.detailPane(),
                                    ) {
                                        AboutScreen(onBack = { backStack.removeLastOrNull() })
                                    }
                                    is Route.SongFilter -> NavEntry(
                                        key = key,
                                        metadata = ListDetailSceneStrategy.detailPane(),
                                    ) {
                                        top.cyixlq.cymusic.ui.songfilter.SongFilterScreen(
                                            onBack = { backStack.removeLastOrNull() },
                                        )
                                    }
                                    // 添加歌单页同样整页（需求 6），但与多选页不同：
                                    // **保留**全局卡片（用户可能边选边切歌），
                                    // 页面自己按 `LocalGlobalPlayerBar` 留出底部空间。
                                    is Route.AddToPlaylist -> NavEntry(key = key) {
                                        top.cyixlq.cymusic.ui.mylist.AddToPlaylistScreen(
                                            onBack = { backStack.removeLastOrNull() },
                                        )
                                    }
                                    // 多选页是全屏页（需求 4）：不挂 detailPane 元数据，
                                    // 与播放页同属「整页」路由，占满整个窗口而不是挤在第三栏。
                                    is Route.BatchSongs -> NavEntry(key = key) {
                                        BatchSongsScreen(
                                            removeFromPlaylistId = key.removeFromPlaylistId,
                                            onBack = { backStack.removeLastOrNull() },
                                        )
                                    }
                                    is Route.BatchSwitch -> NavEntry(
                                        key = key,
                                        metadata = ListDetailSceneStrategy.detailPane(),
                                    ) {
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

                    // 全局唯一的迷你播放卡片：叠在内容之上，能折射列表内容。
                    // 放在 `NavigationSuiteScaffold` 的**内容区**里，所以不会盖住
                    // 左侧导航 rail / 底部导航栏——壳层已经把内容区收缩到了它们之外。
                    // 播放页整页覆盖时不显示（它自己有完整控件）。
                    if (showPlayerCard) {
                        PlayerCard(
                            backdrop = backdrop,
                            compact = compact,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth(),
                        )
                    }

                    // 提示面排在卡片**之后**，提示浮在卡片上方：卡片常驻而提示瞬时，
                    // 瞬时元素压住常驻元素更合适。底部让出卡片高度，提示才不会被卡片压住。
                    //
                    // **不要加 `fillMaxWidth()`**：Sonner 在两端的 `Toaster` 都渲染在
                    // `Popup` 里（desktop 是 `Platform.jvm.kt` 的 `ToasterPopup`，
                    // Android 同理），`modifier` 作用于**弹层内容**。撑满宽度后弹层自己
                    // 占满整窗，`alignment = BottomCenter` 就无从居中——toast 会贴在窗口
                    // 最左端（截图基线 `shell_toast_over_card.png` 曾因此拍在左下角）。
                    // 只留底部内边距，弹层按内容宽度收缩，才能被居中。
                    SonnerToasterSurface(
                        modifier = Modifier.padding(bottom = playerBarHeight),
                    )
                }
            }
        }
    }
}

/**
 * 维护第三栏的「哨兵不变量」。
 *
 * 不变量只有一条：**宽屏时首页之上至少有一个 detail 条目，窄屏时一个都没有。**
 * 这个函数只增删 [Route.DetailPlaceholder] 本身，绝不触碰其它条目。
 *
 * 宽屏 → 没选中任何详情时补一个哨兵，让第三栏有真实条目可渲染。
 * 窄屏 → 移除**全部**哨兵。不能只弹栈顶那一个：宽屏下先补了哨兵、再从首页压入
 * 设置页，栈会变成 `[Home, 哨兵, Settings]`；此时缩窄窗口，哨兵被埋在中间，
 * 用户从设置页返回就会落到哨兵上——窄屏下它是一整页空白。
 *
 * 调用点用 `LaunchedEffect(isWide)` 驱动，因此只在窗口跨过分栏断点
 * （当前是 840dp 的 Expanded 下界）时执行，不是每次重组都跑。
 */
internal fun maintainDetailSentinel(backStack: NavBackStack<NavKey>, isWide: Boolean) {
    if (!isWide) {
        // 从后往前删，避免边遍历边改索引。
        for (index in backStack.lastIndex downTo 0) {
            if (backStack[index] is Route.DetailPlaceholder) backStack.removeAt(index)
        }
        return
    }
    val hasDetailEntry =
        backStack.any { it !is Route.Home && it !is Route.DetailPlaceholder }
    val hasSentinel = backStack.any { it is Route.DetailPlaceholder }
    if (!hasDetailEntry && !hasSentinel) backStack.add(Route.DetailPlaceholder)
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

/**
 * 首页的 `contentKey`：四个页签共用同一个值。
 *
 * 不随 `Route.Home(tab)` 变化的页签变化而变化——否则每次切页签都会被 NavDisplay
 * 当作新页面，播放全局转场（滑入 + 缩小）并让两层内容重叠。
 * 页签之间的横向切换由 `HomeScreen` 的 `HorizontalPager` 负责。
 */
private const val HOME_CONTENT_KEY = "home"

/**
 * 是否显示导航区（底部导航栏 / 侧栏）。抽成纯函数以便单测覆盖各组合。
 *
 * 规则按优先级：
 * 1. 栈里没有首页 → 永不显示（例如某些平台可能直接进入详情）。
 * 2. 固定整页路由（播放 / 多选 / 添加歌单）→ 永不显示，它们覆盖整个窗口。
 * 3. 宽屏（有分栏）→ 始终显示：详情页只是第三栏，左侧列表随时可以点。
 * 4. 窄屏 + 栈顶是首页 → 显示，用户要在页签之间切换。
 * 5. **窄屏 + 栈顶是二级页 → 隐藏**：此时二级页铺满整屏，
 *    留着导航栏既浪费高度又容易误触（点别的页签看不出发生了什么）。
 *
 * 第 5 条是本轮修的「Android 手机端导航条适配」：歌单详情 / 榜单详情 /
 * 搜索结果里的歌单详情 / 本地与下载列表 / 设置页在窄屏下都应该是全屏页面。
 */
internal fun shouldShowNavigation(
    backStack: List<NavKey>,
    isWide: Boolean,
    fixedFullScreen: Boolean,
): Boolean {
    if (backStack.none { it is Route.Home }) return false
    if (fixedFullScreen) return false
    if (isWide) return true
    return backStack.lastOrNull() is Route.Home
}
