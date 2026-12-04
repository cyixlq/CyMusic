package top.cyixlq.cymusic.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import top.cyixlq.cymusic.data.AppDependencies
import top.cyixlq.cymusic.data.LocalAppDependencies
import top.cyixlq.cymusic.desktop.playback.DesktopPlaybackHost
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import top.cyixlq.cymusic.desktop.ui.DesktopPlayerBar
import top.cyixlq.cymusic.desktop.ui.DesktopSettingsPlatform
import top.cyixlq.cymusic.desktop.ui.DesktopSongActionHost
import top.cyixlq.cymusic.desktop.ui.DesktopLyricWindow
import top.cyixlq.cymusic.desktop.ui.handleFullscreenKey
import top.cyixlq.cymusic.desktop.ui.DesktopTray
import top.cyixlq.cymusic.desktop.ui.MediaKeyHandler
import top.cyixlq.cymusic.desktop.ui.WindowStateStore
import top.cyixlq.cymusic.desktop.playback.DesktopPlaybackUi
import top.cyixlq.cymusic.desktop.source.DesktopSourcePlatform
import top.cyixlq.cymusic.navgation.AppNav
import top.cyixlq.cymusic.navgation.NoOpAppNavPlatformHooks
import top.cyixlq.cymusic.ui.AppCapabilities
import top.cyixlq.cymusic.ui.LocalCapabilities
import top.cyixlq.cymusic.ui.LocalPlaybackUi
import top.cyixlq.cymusic.ui.res.ComposeResourcesIconTable
import top.cyixlq.cymusic.ui.res.ComposeResourcesStringTable
import top.cyixlq.cymusic.ui.res.LocalIconTable
import top.cyixlq.cymusic.ui.res.LocalStringTable
import top.cyixlq.cymusic.ui.res.UiStringsProvider
import top.cyixlq.cymusic.utils.CLog

fun main() {
    // 应用级协程作用域：比任何一个 Composable 活得久。
    // 播放宿主的长任务（解析地址、拉歌单）不能挂在 `rememberCoroutineScope` 上——
    // 那个作用域会随组件离开组合而取消，而窗口关闭时才该停。
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    // 窗口状态必须在 application 作用域之外构建：application {} 不是 @Composable，
    // 而 rememberWindowState 是。
    val windowState = WindowStateStore.create()

    application {
        installDesktopWiring()
        val host = remember { DesktopPlaybackHost(DesktopSourcePlatform(), appScope) }
        val dependencies = remember { desktopDependencies() }
        Window(
            onCloseRequest = {
                // 顺序要紧：先让宿主落盘并释放引擎，再取消作用域，最后退出。
                host.shutdown()
                appScope.cancel()
                exitApplication()
            },
            title = "Cy 音乐助手",
            // 尺寸/位置/最大化由偏好记忆，重启后回到上次的样子。
            state = windowState,
            // F11 切全屏、Esc 退出。用 preview 阶段：不管焦点在哪个子组件上都响应。
            onPreviewKeyEvent = { event ->
                handleFullscreenKey(windowState, event.key, event.type)
            },
        ) {
            // 内容作用域是 @Composable，可以直接挂副作用与界面。
            WindowStateStore.persist(windowState)
            // 再小就放不下「列表 + 详情」两栏，内容会被压成一条缝。
            window.minimumSize = java.awt.Dimension(880, 560)

            // 托盘与主窗口共享同一份播放状态（都读 coordinator）。
            val playwright = host.coordinator
            val playback by playwright.state.collectAsState()
            DesktopTray(
                playback = playback,
                onTogglePlay = playwright::togglePlayState,
                onPrev = playwright::skipToPrevious,
                onNext = playwright::skipToNext,
                onShowWindow = { windowState.isMinimized = false },
                onExit = {
                    host.shutdown()
                    appScope.cancel()
                    exitApplication()
                },
            )
            // 桌面下载：直写 ~/Music/CyMusic，与 Android 共用 DownloadCore 的
            // 降级顺序与请求头。用独立的引擎实例，避免与播放抢 JS 线程。
            val downloader = remember(host) {
                top.cyixlq.cymusic.desktop.download.DesktopDownloader(
                    store = dependencies.download,
                    engine = host.downloadEngine,
                    scope = appScope,
                )
            }
            // 歌曲菜单的三个跳转动作（加入歌单 / 下载 / 换源）。
            // 不注入的话 `LocalSongActionHost` 用默认 Noop 实现，点了毫无反应——
            // 桌面验收时「添加到歌单没反应」就是这个原因。
            val songActionHost = remember(dependencies) {
                DesktopSongActionHost(library = dependencies.library)
            }
            androidx.compose.runtime.CompositionLocalProvider(
                top.cyixlq.cymusic.ui.LocalDownloadPlatform provides downloader,
                top.cyixlq.cymusic.ui.LocalSongActionHost provides songActionHost,
                // 不注入的话歌词开关会被默认实现的 hasOverlayPermission()=false
                // 与 setDesktopLyricEnabled()=false 双重拦下，永远打不开。
                top.cyixlq.cymusic.ui.LocalSettingsPlatform provides DesktopSettingsPlatform(),
            ) {
            // 全局媒体键：不支持或注册失败时静默跳过，不影响启动。
            androidx.compose.runtime.DisposableEffect(host) {
                val coordinator = host.coordinator
                MediaKeyHandler.register(
                    onTogglePlay = coordinator::togglePlayState,
                    onPrev = coordinator::skipToPrevious,
                    onNext = coordinator::skipToNext,
                )
                onDispose { MediaKeyHandler.unregister() }
            }
            // 桌面歌词：设置里开启后才显示，独立的置顶透明窗口。
            DesktopLyricWindow(
                state = playback,
                visible = true,
                onCloseRequest = { /* 由设置页控制显隐，这里不做处理 */ },
            )
            DesktopApp(host, dependencies)
            }
        }
    }
}

/** 桌面端的平台接线：日志与偏好存储。 */
private fun installDesktopWiring() {
    CLog.sink = DesktopLogSink
    CLog.isEnabled = true
    top.cyixlq.cymusic.data.repository.PreferenceStringStore.install(DesktopPreferencesStore())
    UiStringsProvider.install(ComposeResourcesStringTable, ComposeResourcesIconTable)
}

/**
 * 桌面壳层：主题、资源表、依赖与能力开关注入好之后，交给共享 `AppNav`。
 *
 * 与 Android 的 `AndroidApp` 一一对应——同一个 `AppNav`，两端各自提供自己那份注入。
 * 桌面端目前没有 Toast、下载、本地音乐等能力，对应的 `CompositionLocal` 保持默认
 * 空实现即可，界面不会崩（那些入口在桌面上本来就不出现）。
 */
@Composable
private fun DesktopApp(host: DesktopPlaybackHost, dependencies: AppDependencies) {
    val playbackUi = remember(host) { DesktopPlaybackUi(host) }

    // 必须用 DesktopTheme 而不是裸 MaterialTheme：
    // 后者是 Material3 的默认配色，与我们这份紫/粉体系不一致；
    // 而且阶段 7 接 AppNav 时漏掉了这一步，导致界面颜色全变。
    DesktopTheme {
        CompositionLocalProvider(
            LocalStringTable provides ComposeResourcesStringTable,
            LocalIconTable provides ComposeResourcesIconTable,
            LocalAppDependencies provides dependencies,
            LocalPlaybackUi provides playbackUi,
            LocalCapabilities provides AppCapabilities(
                downloadsEnabled = true,
                versionName = "2.0.0",
                // 桌面端由本壳层渲染唯一的全局播放条，页面内不再各自渲染迷你卡片。
                hostProvidesPlayerBar = true,
            ),
        ) {
            Surface(modifier = Modifier.fillMaxSize()) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Box(modifier = Modifier.weight(1f)) {
                        AppNav(hooks = NoOpAppNavPlatformHooks)
                    }
                    // 全局唯一的播放条：带完整控件（上一首/播放/下一首/歌单/顺序/进度），
                    // 常驻窗口底部，不会随页面切换增减。
                    DesktopPlayerBar(
                        host = host,
                        onOpenPlayer = {
                            // LocalNavController 里存的就是 AppNav 建的那条回退栈，
                            // 在 :shared 里直接可用；这里只按下播放页路由。
                            top.cyixlq.cymusic.navgation.LocalNavController.get()
                                ?.add(top.cyixlq.cymusic.navgation.Route.Player)
                        },
                    )
                }
            }
        }
    }
}
