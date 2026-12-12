---
id: architecture-playback
title: 播放链路与快照持久化
category: architecture
tags: [playback, media3, snapshot, cache-key, quality]
sources:
  - AGENTS.md#播放链路要点
  - AGENTS.md#下载与桌面歌词注意事项
  - docs/superpowers/specs/2026-12-04-phase9-refinement-design.md
updated: 2026-12-12
status: current
---

# 播放链路与快照持久化

## MediaItem 与缓存键

- `MediaItem` 的 URI 形如 `cymusic://{platform}/{songId}?q={quality}`，解析器据此取平台、ID、音质。
- 缓存键统一为 `平台:ID:音质`（`source/PlayCacheKeys.kt`），不使用临时播放地址。
- 音质在加入队列时确定；`PlaybackRepository.defaultQuality()` 读 Preference 的 `settings.quality`
  （默认 `320k`），并过滤不在 `AVAILABLE_QUALITIES` 内的值。

## 快照写盘点设计

队列快照键为 `playback_snapshot_v2`；旧键 `playback_snapshot` 直接丢弃，不做迁移。

**写盘点只有三个**：

1. 切歌（`onTrackChanged`）
2. 播放↔暂停**两个方向**的转折（`applySnapshot`）
3. 退出（`persistNow()`，Android 是服务销毁、桌面是窗口关闭）

位置心跳与 `seekTo` **刻意不写盘**，所以「播放中拖完进度条直接杀进程」会丢这次位置，这是既定取舍。
用户主动改队列的方法（`playSongs` / `clearPlaylist` / `skipToNext` …）另有自己的写盘，不算在三个点里。

`commitImmediately` 的语义是「同步写 vs 异步写」而不再是防抖（5 秒防抖窗口已删，见
§5.11），**没有默认值**，调用点必须显式表态。

### 退出写盘为什么必须用会话侧播放器的精确位置

`persistBeforeServiceStops(player)` 读的是 `player.currentPosition`（会话侧真实播放器），
经 `persistNow(positionMs)` 记进 `exitPositionMs`，teardown 期间的后续写盘沿用这个值。

不能退回 `MediaController` 的估算位置：那是 3s 周期刷新（`DEFAULT_SESSION_POSITION_UPDATE_DELAY_MS`）
加 `setPlayWhenReady` 冻结窗口的**估算值**，杀进程时会比真实位置旧几秒，表现为
「播放到 2:10、杀进程后恢复成 2:05」。`pauseAllPlayersAndStopSelf` 触发的播放→暂停转折写盘
同样受 `exitPositionMs` 保护，不能用估算值把退出位置改旧。

## 歌词加载

歌词在切歌时按 `songKey`（`平台:ID`）去重加载，写入 `lyricsBySongKey`，失败不影响播放。

## 空地址与 libVLC

**绝不能把空地址交给 libVLC**：桌面 `VlcPlayerEngine.playCurrent` 在 `item.uri.isBlank()` 时
**完全不调 `prepare`**（`media().reset()` + `stopInternal()`，再按 `autoAdvanceOnBlank` 决定
是否越过这一项，并用 `blankSkips` 封顶防止整队空地址原地绕圈）。

libVLC 3.0.24 的 `prepare("")` 会走 `libvlc_media_new_path`，把空路径当成**进程的当前工作目录**
去「播放」：目录为空时静默走完 OPENING→finished 且一次 `error` 都不发（解析失败因此没有兜底提示）；
目录有内容时递归播放里面所有文件（实测从项目根启动会播 149 个文件）。

所以「空地址 → 引擎报错」这条链根本不可靠，失败计数与文案必须由解析侧
（`DesktopPlaybackHost.resolveItemUrl` + `reportError`）承担；
`PlaybackCoordinator.onError` 对空地址的引擎错误也会直接丢弃，避免同一件事弹两条。
同一条规则也解释了 `switchSource` 为什么在 `replacement.uri` 为空时原地停住、不 `skipToIndex`。

## 下载与桌面歌词的机制背景

- 插件返回的播放地址大量是 `http://`，而 `targetSdk 36` 默认禁止明文流量。
  `res/xml/network_security_config.xml` 已全局放行明文（`base-config cleartextTrafficPermitted="true"`），
  不再按域名逐个白名单；新增 CDN 无需改配置。
- 下载用独立 OkHttp 客户端，必须手动带 `USER_AGENT`、`Sec-Ch-Ua`、`Sec-Ch-Ua-Platform`，
  与播放链路的 `DefaultHttpDataSource` 保持一致；否则多数 CDN 会直接 `Connection reset`。
- 桌面歌词的解析条件必须同时比较 `songKey` **和**歌词原文：切歌与歌词到达是两个独立事件，
  切歌瞬间歌词通常还是空串，只比较 `songKey` 会让悬浮窗永久显示空白
  （`DesktopLyricSyncTest` 覆盖该回归）。

---

相关条目：[桌面播放](desktop.md) · [音源插件运行时](../runtime/source-plugin.md) · [Sonner 提示](toast.md)

约束见 [`AGENTS.md#播放链路要点`](../../../AGENTS.md#播放链路要点)。
