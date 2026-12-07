package top.cyixlq.cymusic.source

/**
 * 「可启动的播放地址解析器」：在 [PlayUrlSource] 之上补一步 [start]。
 *
 * 存在的理由是下载链路：Android 的 `DownloadWorker` 与桌面 `DesktopDownloader` 都持有
 * **独立于播放**的引擎实例，谁都不替它们初始化。少了这一步，[resolve] 会在
 * `initLatch` 上等满整个初始化超时再返回失败（桌面实测表现为进度恒 0）。
 *
 * 抽成接口而不是让调用方直接依赖 `SourceEngine`，是为了让下载器能用假实现做单测——
 * 真实 `SourceEngine` 构造就要 QuickJS 运行时，单测里造不出来。
 */
interface PlayUrlResolver : PlayUrlSource {

    /**
     * 启动引擎，返回是否就绪。
     *
     * **必须是幂等的**：已启动（无论成功还是失败）都应立即返回既有状态，
     * 不重复跑 preload / 插件初始化。调用方不需要自己记「是否调过」。
     */
    fun start(): Boolean
}
