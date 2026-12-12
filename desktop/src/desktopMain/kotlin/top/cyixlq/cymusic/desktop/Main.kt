package top.cyixlq.cymusic.desktop

import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.isTraySupported
import androidx.compose.ui.window.application
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import top.cyixlq.cymusic.data.AppDependencies
import top.cyixlq.cymusic.data.LocalAppDependencies
import top.cyixlq.cymusic.data.repository.PreferenceStringStore
import top.cyixlq.cymusic.data.settings.SettingsStore
import top.cyixlq.cymusic.desktop.cache.DesktopMediaCache
import top.cyixlq.cymusic.desktop.localmusic.DesktopLocalMusicPlatform
import top.cyixlq.cymusic.desktop.playback.DesktopPlaybackHost
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import top.cyixlq.cymusic.desktop.ui.DesktopSettingsPlatform
import top.cyixlq.cymusic.desktop.ui.DesktopSongActionHost
import top.cyixlq.cymusic.desktop.ui.DesktopLyricWindow
import top.cyixlq.cymusic.desktop.ui.handleFullscreenKey
import top.cyixlq.cymusic.desktop.ui.DesktopPlatformAdaptation
import top.cyixlq.cymusic.desktop.ui.DesktopTray
import top.cyixlq.cymusic.desktop.ui.MediaKeyHandler
import top.cyixlq.cymusic.desktop.ui.WindowStateStore
import top.cyixlq.cymusic.desktop.playback.DesktopPlaybackUi
import top.cyixlq.cymusic.desktop.source.DesktopSourcePlatform
import top.cyixlq.cymusic.navgation.AppNav
import top.cyixlq.cymusic.desktop.update.DesktopAppNavPlatformHooks
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.ic_app_logo
import top.cyixlq.cymusic.resources.app_name
import top.cyixlq.cymusic.resources.tray_exit
import top.cyixlq.cymusic.resources.tray_show_window
import top.cyixlq.cymusic.resources.previous
import top.cyixlq.cymusic.resources.next
import top.cyixlq.cymusic.resources.play
import top.cyixlq.cymusic.resources.pause
import top.cyixlq.cymusic.desktop.ui.TrayLabels
import top.cyixlq.cymusic.ui.AppCapabilities
import top.cyixlq.cymusic.ui.LocalCapabilities
import top.cyixlq.cymusic.ui.LocalPlaybackUi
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
        // 媒体缓存代理（阶段 9 §5.7.1）：随应用启动、随退出关闭。
        // 必须在 `installDesktopWiring()` 之后构造：启动时要读偏好的上限档位并立刻淘汰一次。
        // 端口绑定失败不会抛，只会让 `baseUrl` 为 null，播放链路自动退化为直链。
        val mediaCache = remember {
            DesktopMediaCache().also { cache ->
                // 把上次设置的上限应用到缓存，并立刻淘汰一次：上次退出时盘上可能已经
                // 超了（用户调低上限时没退，或者换了个版本）。
                // `<= 0` 表示关闭自动缓存，此时不淘汰已有文件。
                runCatching {
                    cache.applyLimit(SettingsStore(PreferenceStringStore).effectiveCacheBytes())
                }.onFailure { CLog.w("DesktopMediaCache", "应用缓存上限失败", it) }
            }
        }
        val host = remember { DesktopPlaybackHost(DesktopSourcePlatform(), appScope, mediaCache = mediaCache) }
        val dependencies = remember { desktopDependencies() }

        // 真正的退出动作：只由托盘菜单的「退出」触发。
        //
        // 顺序要紧：先让宿主落盘并释放引擎，再关代理、取消作用域，最后退出。
        val quitApp: () -> Unit = remember(host, mediaCache) {
            {
                host.shutdown()
                mediaCache.close()
                appScope.cancel()
                exitApplication()
            }
        }

        // 主窗口可见性。标题栏的 × 只把它置为 false（隐藏），
        // 程序继续在托盘里跑；只有托盘菜单的「退出」才真正结束进程。
        //
        // 用 `visible` 参数而不是 `dispose()`：前者保留整个组合与 AWT 窗口
        // （播放、缓存代理、托盘监听都不受影响），后者会销毁窗口 peer。
        var windowVisible by remember { mutableStateOf(true) }

        // 主窗口的 AWT 引用。`Window` 的内容作用域里才能拿到它（`FrameWindowScope.window`），
        // 托盘在本组件之外，需要通过这个中转。
        var awtWindow by remember { mutableStateOf<java.awt.Window?>(null) }

        // 「把主界面带回来」：托盘「显示主界面」与 macOS 点 Dock 图标共用同一条路径。
        // 抽成 lambda 而不是两处各写一遍，避免两边行为漂移（一处置前、另一处忘了）。
        val showMainWindow: () -> Unit = {
            windowVisible = true
            windowState.isMinimized = false
            // 置为可见是异步生效的（Compose 在下一个 AWT tick 里设置 isVisible），
            // 紧接着同步调 toFront 会作用在还没显示的窗口上。交给下一轮事件循环。
            javax.swing.SwingUtilities.invokeLater {
                awtWindow?.let { w ->
                    runCatching { w.toFront() }
                        .onFailure { CLog.w("Main", "窗口置前失败", it) }
                    runCatching { w.requestFocus() }
                        .onFailure { CLog.w("Main", "窗口聚焦失败", it) }
                }
            }
        }

        // 平台适配：macOS 的 Dock 唤起 / Cmd+Q 拦截。
        //
        // 用 `DisposableEffect(Unit)` 而不是 `LaunchedEffect`：注册是「一次性副作用」，
        // 不需要协程；重复注册由 `DesktopPlatformAdaptation` 内部兜住。
        DisposableEffect(Unit) {
            DesktopPlatformAdaptation.install(
                onReopen = showMainWindow,
                onQuitRequested = quitApp,
            )
            onDispose { }
        }

        // 托盘**放在 Window 外面**：它与主窗口的可见性无关，关掉窗口后仍要能右键操作。
        // 放在 Window 内容里虽然也能工作（`visible = false` 不会取消内容组合），
        // 但那是依赖实现细节——把生命周期独立出来更稳妥。
        val playback by host.coordinator.state.collectAsState()
        DesktopTray(
            playback = playback,
            onTogglePlay = host.coordinator::togglePlayState,
            onPrev = host.coordinator::skipToPrevious,
            onNext = host.coordinator::skipToNext,
            onShowWindow = { showMainWindow() },
            onExit = quitApp,
            icon = painterResource(Res.drawable.ic_app_logo),
            appName = stringResource(Res.string.app_name),
            // 文案来自共享资源，与界面内同名条目同源（改一处两端同时变）。
            // 用 SideEffect 更新到长期存活的菜单对象上，所以每次重组都会重新取一次。
            labels = TrayLabels(
                toggle = stringResource(if (playback.isPlaying) Res.string.pause else Res.string.play),
                prev = stringResource(Res.string.previous),
                next = stringResource(Res.string.next),
                showWindow = stringResource(Res.string.tray_show_window),
                exit = stringResource(Res.string.tray_exit),
            ),
        )

        // 桌面歌词：设置里开启后才显示，独立的置顶透明窗口。
        //
        // **必须放在主 `Window` 外面**。它是第二个顶层窗口，与主窗口互不隶属；
        // 曾放在主窗口的内容作用域里，结果主窗口 `visible = false` 后内容组合停止
        // 调度，歌词窗口跟着不再重组——表现为「关掉主窗口后歌词卡住不动」。
        //
        // 它只用到 `LocalDensity`（由 `Window` 自己提供）与 `MaterialTheme`，
        // 后者需要在外面补上，否则排版会读到默认的 Material3 值。
        DesktopTheme {
            DesktopLyricWindow(
                state = playback,
                visible = true,
                onCloseRequest = { /* 由设置页控制显隐，这里不做处理 */ },
            )
        }

        Window(
            onCloseRequest = {
                // 关闭按钮的语义按平台决定，见 `DesktopPlatformAdaptation.shouldHideOnClose`：
                // - Windows / macOS：隐藏窗口、进程保活（托盘 / Dock 能召回）；
                // - Linux 且托盘不可用：直接退出——否则窗口没了又没托盘，
                //   用户除了去终端 kill 进程没有任何办法找回界面。
                if (DesktopPlatformAdaptation.shouldHideOnClose(trayAvailable = isTraySupported)) {
                    // 隐藏前落盘：用户可能把应用丢在托盘里很久，休眠/断电不该丢掉进度。
                    // `persistNow` 是同步写，且不会停播放——隐藏窗口不打断音乐。
                    runCatching { host.coordinator.persistNow() }
                        .onFailure { CLog.w("Main", "隐藏窗口时落盘失败", it) }
                    windowVisible = false
                } else {
                    CLog.i("Main", "当前桌面环境不支持托盘，关闭按钮改为退出程序")
                    quitApp()
                }
            },
            visible = windowVisible,
            // 与界面内的显示名同源（`:shared` 的 `Res.string.app_name`），不在这里另写一份字面量。
            // `application { }` 的 lambda 是 @Composable 作用域，可以直接取资源。
            title = stringResource(Res.string.app_name),
            // 窗口/任务栏图标与 Android 应用图标同源（`:shared` 的 `ic_app_logo`）。
            // 不手绘标题栏：那要牵动窗口拖动、双击最大化、系统按钮三套行为，
            // 各平台标题栏高度与按钮布局都不同，需要单独设计与验证（§5.12 记录为后续项）。
            icon = painterResource(Res.drawable.ic_app_logo),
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

            // 把 AWT 窗口暴露给外层的托盘（它在 Window 之外，拿不到 `window`）。
            // `window` 是 `FrameWindowScope` 的属性，只有内容作用域里才有。
            // 用 `SideEffect` 而不是直接在组合体里赋值：组合函数必须是纯的，
            // 在组合期间写外部状态会在重组时重复触发。
            SideEffect { awtWindow = window }
            // 桌面下载：直写 ~/Music/CyMusic，与 Android 共用 DownloadCore 的
            // 降级顺序与请求头。用独立的引擎实例，避免与播放抢 JS 线程。
            //
            // Std 渠道不注入下载器（也不构造它）：`LocalDownloadPlatform` 未提供时
            // 共享层落到 `NoopDownloadPlatform`，配合下面的 `downloadsEnabled = false`，
            // 下载入口整体隐藏——与 Android 的 Std flavor 行为一致。
            // 渠道常量是编译期写死的（见 desktop/build.gradle.kts 的 generateChannelSource）。
            val downloader = if (DesktopChannel.DOWNLOADS_ENABLED) {
                remember(host) {
                    top.cyixlq.cymusic.desktop.download.DesktopDownloader(
                        store = dependencies.download,
                        engine = host.downloadEngine,
                        scope = appScope,
                    )
                }
            } else {
                null
            }
            // 歌曲菜单的三个跳转动作（加入歌单 / 下载 / 换源）。
            // 不注入的话 `LocalSongActionHost` 用默认 Noop 实现，点了毫无反应——
            // 桌面验收时「添加到歌单没反应」就是这个原因。
            val songActionHost = remember(dependencies) {
                DesktopSongActionHost(library = dependencies.library)
            }
            // 本地音乐扫描：无权限概念，扫 ~/Music 与 ~/Downloads，可删文件。
            // 不注入的话「扫描歌曲」会走 Noop 实现，永远扫不到东西。
            val localMusicPlatform = remember { DesktopLocalMusicPlatform() }
            // Std 不提供 LocalDownloadPlatform：保持默认 null，共享层回落 NoopDownloadPlatform
            // （界面里读到 null 的分支都写成了 `?: NoopDownloadPlatform` / 可空调用）。
            val platformOverrides = buildList<androidx.compose.runtime.ProvidedValue<*>> {
                if (downloader != null) {
                    add(top.cyixlq.cymusic.ui.LocalDownloadPlatform provides downloader)
                }
                add(top.cyixlq.cymusic.ui.LocalLocalMusicPlatform provides localMusicPlatform)
                add(top.cyixlq.cymusic.ui.LocalSongActionHost provides songActionHost)
                // 不注入的话歌词开关会被默认实现的 hasOverlayPermission()=false
                // 与 setDesktopLyricEnabled()=false 双重拦下，永远打不开。
                add(top.cyixlq.cymusic.ui.LocalSettingsPlatform provides DesktopSettingsPlatform(mediaCache))
            }
            androidx.compose.runtime.CompositionLocalProvider(*platformOverrides.toTypedArray()) {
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
}

/**
 * 桌面壳层：主题、依赖与能力开关注入好之后，交给共享 `AppNav`。
 *
 * 与 Android 的 `AndroidApp` 一一对应——同一个 `AppNav`，两端各自提供自己那份注入。
 * 下载 / 本地扫描 / 歌曲菜单等平台能力都在外层的 `CompositionLocalProvider` 里注入，
 * 这里只剩主题与共享依赖，漏注时界面不会崩但对应入口会静默失效。
 */
@Composable
private fun DesktopApp(host: DesktopPlaybackHost, dependencies: AppDependencies) {
    val playbackUi = remember(host) { DesktopPlaybackUi(host) }
    // 无状态、无可变字段，remember 只是避免每次重组都新建对象。
    val desktopHooks = remember { DesktopAppNavPlatformHooks() }

    // 必须用 DesktopTheme 而不是裸 MaterialTheme：
    // 后者是 Material3 的默认配色，与我们这份紫/粉体系不一致；
    // 而且阶段 7 接 AppNav 时漏掉了这一步，导致界面颜色全变。
    DesktopTheme {
        CompositionLocalProvider(
            LocalAppDependencies provides dependencies,
            LocalPlaybackUi provides playbackUi,
            LocalCapabilities provides AppCapabilities(
                // 与下载器注入同源：Std 包这里也是 false，入口自然隐藏。
                downloadsEnabled = DesktopChannel.DOWNLOADS_ENABLED,
                // 与 Android 的 BuildConfig.VERSION_NAME 同源（都来自版本目录），
                // 不在这里写死字面量——否则改版本要改两处，迟早漂移。
                versionName = DesktopChannel.VERSION_NAME,
                // 桌面禁用手势滑动切页签：鼠标/触控板拖拽容易误触，
                // 页签走导航区点击即可（Android 侧保持默认的 true）。
                pagerSwipeEnabled = false,
            ),
        ) {
            Surface(modifier = Modifier.fillMaxSize()) {
                // 播放条不再是桌面壳层的一部分：它已上移为 `AppNav` 里的全局卡片，
                // 因此这里只剩 `AppNav` 本身（卡片、导航区、三栏、提示都在里面）。
                //
                // **播放失败提示也搬进去了**：`PlaybackErrorToasts` 由 `AppNav` 自己
                // 在 Sonner provider 之内观察。曾经它挂在这里（provider 之外），
                // 读到的会是 `NoopToaster`，播放失败反馈会完全静默。
                // 检查更新走与 Android 完全相同的接口与逻辑（同一份 version.json、
                // 同一套比较规则），只有「版本号从哪来」与「怎么打开链接」是平台专属。
                AppNav(hooks = desktopHooks)
            }
        }
    }
}
