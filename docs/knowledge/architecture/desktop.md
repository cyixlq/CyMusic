---
id: architecture-desktop
title: 桌面播放链路（懒解析 / 缓存 / 渠道 / 扫描）
category: architecture
tags: [desktop, vlc, lazy-resolve, media-cache, channel, local-music, album-art]
sources:
  - AGENTS.md#桌面播放链路
  - docs/superpowers/specs/2026-12-08-mediamp-migration-design.md
  - docs/superpowers/plans/2026-12-07-phase9-batch3-desktop.md
updated: 2026-12-12
status: current
---

# 桌面播放链路

桌面端的播放是「编排层 → 引擎 → libVLC」三段，与 Android 的区别只在**解析的时机**。

## 懒解析（`VlcPlayerEngine` + `DesktopPlaybackHost`）

### 判据

**只有 `cymusic://` 需要解析**，判据是 `item.uri.startsWith("cymusic://")`。
`PlaybackCoordinator.buildItem` 已经把本地歌的 `localUri`（`file://`）直接写进 `item.uri`，
这些条目必须**原样**交给 libVLC。用「uri 是否为空」当解析判据会把每一首本地歌
都送去解析成空地址，表现为「本地歌全放不出来」。
非 `cymusic://` 的地址（本地文件、已下载文件、直链）一律同步 prepare，不经过 `resolveUrl`。

### 空地址分支

空地址永远不交给 libVLC（完整原因见 [playback.md](playback.md) 的「空地址与 libVLC」）。

### 解析结果校验

有两个条件，**缺一不可**：

1. 解析代数 `mySeq == resolveSeq`
2. `items.getOrNull(current) === item`（**引用**比较）

`resolveSeq` 在**每次** `playCurrent` 都自增（同步路径也自增），这样「A 解析中 → 用户切到本地文件 B」
时 A 的晚到结果也会作废。只校验其中一个，都会出现「点了第 5 首，第 1 首的地址晚到把它顶掉」。

### 解析期间的意图缓冲

`prepare` 之后再应用：

- `seekTo` 在 `resolveSeq != 0 && !prepared`（即「已经发起过播放、还没 prepare 完」）时只写
  `pendingSeekMs`（VLC 在 `prepare` 之前会丢弃 `setTime`）；
- `play()` / `pause()` 只改 `pendingPlay`，`prepared` 为 false 时**不碰 handle**
  （否则会放出/暂停还在挂着的上一首）；
- `applyPrepared` 的顺序固定为 `prepare(url)` → 应用 `pendingSeekMs` → 按 `pendingPlay` play/pause。
  先清 `prepared` 再 `prepare` 是错的：那一段里到达的 seek 会打到还没换掉的旧媒体上直接丢失。

### 过期事件与过期解析

解析期间的 `finished` / `error` 属于**上一首**的媒体，由 `staleMediaEvent()`（即 `resolving`）
屏蔽；解析开始时就 `p.stop()` 停掉上一首，否则用户点第 5 首时第 1 首还在响。
排队中的过期解析任务在**联网之前**就检查作废，避免一条 30s 的任务拖住后面所有点歌。

### `switchSource` 回显合并

换源时 `replaceItem` 与随后的 `skipToIndex` 都会进 `playCurrent`（`PlaybackCoordinator.switchSource`
的顺序是 `replaceItem` → `skipToIndex` → `seekTo`）。`switchEchoItem` / `switchEchoArmed`
把第二次识别为同一次换源的「回显」：不重新解析、不重新 prepare、**不清 `pendingSeekMs`**、
`autoAdvanceOnBlank` 取更保守的 false。紧跟着的 `seekTo` 落在「已 prepare 就直设、未 prepare 就缓冲」
两条路上，都不会丢位置。不要把它「修」成两次独立播放——那会丢用户原来的位置，
而且换源失败会把用户甩到下一首。

### 失败提示的三处分工

解析失败时**由 `DesktopPlaybackHost.resolveItemUrl` 调 `coordinator.reportError` 计数**，返回空串；
引擎侧对空地址只负责「不交给 libVLC」，不再报错；`PlaybackCoordinator.onError`
对「当前条目 uri 为空」的引擎错误也直接丢弃。三处合起来才是「一次失败一条提示」。

### 平台 / ID / 音质来源

从 `PlayCacheKeys.parse(item.key)` 取，**不要读 `item.extras`**：extras 的键
是 `SongExtras` 的私有命名空间常量（`top.cyixlq.cymusic.extra.*`，文件级 private），
按字面量拼键名等于抄一份 schema，迟早漂移。

## 媒体缓存（`DesktopMediaCache`）

VLC 没有 Media3 那种可插拔的 `CacheDataSource`，所以缓存的形态是**回环 HTTP 代理**：
`com.sun.net.httpserver.HttpServer` 绑 `127.0.0.1:0`，播放地址被改写成
`http://127.0.0.1:<port>/media/<sha1(缓存键)>`。缓存键仍是 `平台:ID:音质`，
文件名是它的 sha1（`MediaCacheKey.fileName`，40 位小写十六进制；`:` 在 Windows 上是保留字符）。

**Range 支持是硬要求**：VLC 拖进度条会发 `Range`，必须回 `206` + `Content-Range`，
另外要处理 `bytes=a-b` / `bytes=a-` / 后缀 `bytes=-N` / 越界 `416` / `HEAD`。
缺了它拖动会失效或整首重拉。实现约定是「先确保整首在盘上，再从盘上切片」——
不做边下边发的部分缓存（那会在反复拖动时留下一堆互不相连的片段，第二遍仍要重拉）。

淘汰与 Android `SongLruEvictor` 同构：单位是**整首歌**，按 `lastUsed` 从旧到新删，
**当前播放的键不淘汰**。保护键由 `DesktopPlaybackHost` 在切歌观察者里
`mediaCache.protectCurrent(current?.cacheKey)` 写入——观察者一挂，这里就静默失效。
淘汰用 `tryLock`（文件正被 VLC 读取时不能让设置页 UI 线程挂住），并有 `attempted`
集合防止删不掉的条目让循环空转。

`clear()` **只删字节、不删登记**：正在播的那首清空后还要继续取剩余字节，登记没了就 502，
表现为「点清空缓存，歌停了」。

**绑定失败必须退化为直链**：`baseUrl` 为 null 时 `register` 返回 null，宿主原样使用上游地址。
代理挂掉最多是「没有缓存」，绝不能变成「没有声音」。是否走缓存由共享
`SettingsStore.cacheWritesEnabled()` 现读（开关 + 上限档位），不是问缓存实例。

## 渠道构建（`DesktopChannel`）

渠道常量 `DesktopChannel.DOWNLOADS_ENABLED` / `NAME` 由 Gradle 的 `generateChannelSource`
按 `-Pchannel=std|pro`（不传默认 `pro`）生成到 `build/generated/channel/`，**不进版本库、不要手改**。
`compileKotlinDesktop` 依赖它；`-Pchannel` 传别的值在配置期直接失败。

**打包必须用两个独立的 Gradle 进程**（`scripts/package-desktop.ps1` 顺序起两次
`gradlew :desktop:packageMsi`）。同一次 Gradle 调用里跑两遍 `packageMsi` 会共用同一份编译
产物，后一次的 `-Pchannel` 会把前一次的常量覆盖掉，两个包里必然有一个是错的。

Std 与 Pro 的差别是**编译期常量折叠**（`AppCapabilities.downloadsEnabled` 与是否注入
`LocalDownloadPlatform`），运行时没有可切换的东西。Std 连下载器都不构造。
两个渠道共用 `~/.cymusic`（数据库、偏好、缓存同路径）：Pro 下载的歌在 Std 里可见，
但 Std 无法继续下载新歌。这是用户拍板的取舍。

## 桌面下载引擎

`DesktopPlaybackHost.downloadEngine` 是**独立于播放**的 `SourceEngine` 实例，
没有任何人替它启动。`DesktopDownloader.download` 必须在 `resolve` 之前调
`engine.start()`（幂等，已启动直接返回既有状态），否则会干等满初始化超时再失败，
表现为「进度恒 0」。失败文案按「引擎未就绪 / 解析超时 / 解析拒绝」三种分开写。

## 本地音乐扫描（`DesktopLocalMusicPlatform`）

扫描根目录固定为 `~/Music` 与 `~/Downloads`（递归，深度上限 12，按规范化路径去重，
扩展名 `mp3/flac/m4a/ogg/wav/ape`）。根目录是 `defaultRoots()` 里的**显式列表**，
不是散落的字面量。

标签与内嵌封面用 **jaudiotagger**（`JaudioTaggerMetadataReader`）。读失败只回退字段
（标题用文件名、其余空 / 0），**条目必须保留**——录音、下载中断、罕见 ape 变体都会让
`AudioFileIO.read` 抛异常，但文件本身仍可能被 VLC 正常播放。

`id = sha1(规范化路径) 的前 16 位`。同一路径重扫必须得到同一个 id，否则每次扫描都会
在数据库里变成一批「新歌」。封面按绝对路径的 sha1 命名写进 `~/.cymusic/covers/<sha1>.img`，
**内容相同就跳过写盘**：每次扫描都无条件重写会让上千个文件在同一秒里被重写。

jaudiotagger 是 **LGPL-2.1**，只在 `:desktop` 引入（`desktop/build.gradle.kts`），
Android 端不依赖不打包。署名与合规说明在仓库根目录的 `NOTICE`。

## 取色（`AlbumArt`）

取色走「Coil 解码出的 `coil3.Image` → `Image.toImageBitmapOrNull()`（expect/actual）→
kmpalette 的 `rememberPaletteState()`（位图级）」。**不要切回 `rememberPainterPaletteState()`**：
它内部的 `PainterLoader` 在桌面（Skiko）上取不到色。

`AsyncImagePainter.state` 是 `StateFlow<State>`，**必须 `collectAsState()`** 后再判断
`is State.Success`。直接对 `painter.state` 做 `is` 判断恒为 false，effect 根本不会进入，
而且静默——这条曾经真的发生过。

---

相关条目：[播放链路](playback.md) · [音源插件运行时](../runtime/source-plugin.md)

约束见 [`AGENTS.md#桌面播放链路`](../../../AGENTS.md#桌面播放链路)。
