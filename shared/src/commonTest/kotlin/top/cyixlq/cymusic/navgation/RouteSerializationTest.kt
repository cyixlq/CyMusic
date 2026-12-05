package top.cyixlq.cymusic.navgation

import kotlinx.serialization.KSerializer
import kotlin.test.Test
import kotlin.test.assertNotNull

/**
 * 守 `Route` 的可序列化契约。
 *
 * 为什么值得一个测试：`Route` 搬到 `:shared` 后，桌面端的 `rememberNavBackStack`
 * **必须**手写 `SerializersModule { polymorphic(NavKey::class) { subclass(...) } }`
 * （Android 有反射重载，非 Android 没有）。漏注册一个子类，编译和单测都发现不了，
 * 要到真机/桌面恢复导航栈时才炸——这正是本项目在 UI 字符串映射上踩过的坑。
 *
 * 两个作用：
 * 1. [everyRouteSubtypeIsExhaustivelyListed] 的 `when` **没有 else 分支**：
 *    新增 `Route` 子类而没在这里登记，测试代码直接编译失败。
 * 2. 逐个取 `.serializer()`，顺带守住「每个子类都带 `@Serializable`」。
 *
 * 将来 Task 7 写桌面 `SavedStateConfiguration` 时，照着这里的清单抄即可。
 */
class RouteSerializationTest {

    @Test
    fun everyRouteSubtypeIsExhaustivelyListed() {
        val routes = listOf(
            Route.Home(),
            Route.Home(tab = 2),
            Route.Player,
            Route.Search,
            Route.PlaylistDetail(platform = "kw", playlistId = "1"),
            Route.MyPlaylistDetail(playlistId = 1L),
            Route.Settings,
            Route.BoardDetail(platform = "kw", boardId = "b", boardName = "n"),
            Route.LocalMusic,
            Route.SongFilter,
            Route.AddToPlaylist,
            Route.BatchSongs(),
            Route.BatchSwitch(playlistId = 1L),
            Route.About,
            Route.DesktopLyricSettings,
            Route.DetailPlaceholder,
        )

        for (route in routes) {
            assertNotNull(serializerOf(route), "${route::class.simpleName} 缺少 @Serializable")
        }
    }

    /** 穷尽 `when`（无 `else`）：新增子类会在此处编译失败，逼开发者登记到上面的清单。 */
    private fun serializerOf(route: Route): KSerializer<out Route> = when (route) {
        is Route.Home -> Route.Home.serializer()
        is Route.Player -> Route.Player.serializer()
        is Route.Search -> Route.Search.serializer()
        is Route.PlaylistDetail -> Route.PlaylistDetail.serializer()
        is Route.MyPlaylistDetail -> Route.MyPlaylistDetail.serializer()
        is Route.Settings -> Route.Settings.serializer()
        is Route.BoardDetail -> Route.BoardDetail.serializer()
        is Route.LocalMusic -> Route.LocalMusic.serializer()
        is Route.SongFilter -> Route.SongFilter.serializer()
        is Route.AddToPlaylist -> Route.AddToPlaylist.serializer()
        is Route.BatchSongs -> Route.BatchSongs.serializer()
        is Route.BatchSwitch -> Route.BatchSwitch.serializer()
        is Route.About -> Route.About.serializer()
        is Route.DesktopLyricSettings -> Route.DesktopLyricSettings.serializer()
        is Route.DetailPlaceholder -> Route.DetailPlaceholder.serializer()
    }
}
