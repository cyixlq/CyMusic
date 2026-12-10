# 播放器迁移到 MediaMP 设计文档

> 日期：2026-12-08
> 状态：已实施（桌面端已迁移至 mediamp + MPV，Android 维持 Media3）
> 前置决策：用户选定**方案 B（重写播放编排层）**、**mediamp 0.6.0**、**桌面端不保留 VLC 后备**

## 1. 意图与为什么

现有播放器是我们自己写的两层实现：`PlaybackCoordinator`（1141 行编排）
+ 两个 `PlayerEngine` 实现（Android 用 Media3，桌面用 VLCJ）。

实际使用中反复出现问题，已修复的就有：桌面本地文件因 URI 未编码播不出来、
快照恢复时进度被写回 0、缓存代理不生效、`duration=0` 时进度条画满。
这些问题的共同点是：**我们在自己维护播放器的状态机与生命周期**，
而每次改动都会在别处引入新的边界情况。

MediaMP 把「播放器状态机」这件事独立出来，提供经过规格化（`playback-state-v2`）
的三轴状态模型，并且直接适配 Compose Multiplatform。迁移的目标是：
**把播控的正确性交给库，我们只保留业务层（队列、音源、快照、歌词）。**

## 2. 目标与非目标

### 目标

1. 播放器内核换成 mediamp 0.6.0，Android 与桌面同一套抽象
2. 三轴状态（`mediaStatus` / `playWhenReady` / `isBuffering`）直接驱动 UI，
   消除「时长未知」「缓冲中」「已结束」这些当前靠猜的状态
3. 桌面端从 VLC 换成 MPV，删掉自维护的 libVLC 运行时与绑定
4. 用户可见行为不回退：队列、播放模式、快照恢复、歌词、音源切换、
   通知栏控制、媒体键、桌面悬浮歌词、缓存

### 非目标

- **不**迁移 iOS / Web（项目不支持这两个目标）
- **不**改变音源解析（`SourceEngine` / lx 插件）——mediamp 不涉及
- **不**改变 UI 布局与交互，只改数据来源
- **不**保留 VLC 后备（用户明确要求）

### 反目标（这样算失败）

- 迁移后「播放中杀进程」丢队列或丢进度
- 通知栏 / 媒体键在某端失效
- 歌词与音频对不上
- 缓存功能在桌面失效
- 原有测试大面积删除而非替换

## 3. 约束

### 已验证的事实（本次调研实测，非推测）

| 项 | 结论 | 验证方式 |
|---|---|---|
| Kotlin 2.5.0 + KSP 2.3.15 | **可以共存**（KSP2 版本号已与 Kotlin 解耦） | 实建 Gradle 工程编译通过 |
| mediamp 0.6.0 + CMP 1.13.0 | **可用** | 实建工程编译通过 |
| mediamp 0.6.0 依赖 Kotlin 2.5.0 | 是（stdlib 2.5.0） | Gradle metadata |
| 桌面 MPV 运行时体积 | 22.6 MB（windows-x64），小于现有 VLC 51 MB | Maven Content-Length |
| `UriMediaData(uri, headers, extraFiles)` | 支持自定义 HTTP 头 | 源码 |
| Android 后端 `impl` 暴露 `ExoPlayer` | `override val impl: ExoPlayer` | 源码 |
| mediamp-on-Android 依赖 media3 | 1.9.0（我们现用 1.11.1，可统一） | POM |

### 环境约束

- 必须升 Kotlin 2.5.0（mediamp 0.6.0 的 stdlib 要求）；AGP 9.5.3 / Gradle 9.6 需一并验证
- `minSdk` 26 ≥ mediamp 要求的 24；`compileSdk` 37.2 ≥ 37.1
- 桌面运行时按平台拆包：Windows/macOS 为 LGPL，**Linux 运行时是 GPL-3.0**
  （目前只发 Windows，暂不受影响，但要在 NOTICE 记录）
- Android 端 `media3` 版本可能与 mediamp 的 1.9.0 冲突，需显式对齐

### 硬约束（来自 AGENTS.md）

- 绝不把空地址或未编码的本地路径交给播放器（这次踩过的坑要保留防护）
- 快照只在三个点写盘：切歌、播放↔暂停转折、退出
- ViewModel 不弹提示
- 截图基线变化必须说明原因

## 4. 考虑过的方案

### 方案 A：保留 `PlayerEngine` 接口，只换实现

`PlaybackCoordinator`（1141 行）完全不动，把两个 `PlayerEngine` 实现换成
mediamp 适配器，队列语义仍由我们自己在 `PlayerEngine` 里维护。

- **优点**：改动面小、可回滚、现有测试全部有效
- **缺点**：`PlayerEngine` 那 30 多个方法（队列、模式、懒解析缓冲）本来就是
  我们为了适配 VLC/Media3 写的胶水层，继续保留等于「套一层 mediamp 再套一层我们的」，两套状态机并存
- **放弃原因**：用户明确选择方案 B

### 方案 B：重写播放编排层（**已选定**）

删除 `PlayerEngine` 抽象，用 mediamp 的 `MediampPlayer` 直接承载「当前播放的那一首」；
队列、播放模式、快照、歌词、音源切换保留在 `PlaybackCoordinator` 里，但它不再面向
`PlayerEngine`，而是面向 mediamp。

```
UI（不变：PlaybackUi / PlaybackState / PlaybackQueueState）
    ↓
PlaybackCoordinator（重写内部：队列在这里，播放交给 mediamp）
    ↓
MediampPlayer（mediamp 0.6.0）
    ↓
┌──────────────┬──────────────┐
│ Android      │ Desktop      │
│ ExoPlayer    │ MPV          │
└──────────────┴──────────────┘
```

- **优点**：只有一套状态机（mediamp 的）；三轴状态直接驱动 UI；
  删掉约 900 行引擎适配代码（`VlcPlayerEngine` 874 行 + `MediaPlayerEngine` 部分）
- **缺点**：`PlaybackCoordinator` 需要重写；现有 `PlayerEngine` 相关测试要重做
- **风险控制**：对外契约（`PlaybackState` / `PlaybackQueueState`）不变，
  UI 层几乎不需要改动

### 方案 C：只换桌面端

Android 保留 Media3 自封装，桌面用 mediamp。

- **放弃原因**：用户要求全平台迁移

## 5. 设计

### 5.1 分层

| 层 | 迁移后 | 说明 |
|---|---|---|
| UI | 不变 | `PlaybackUi`、`PlaybackState`、`PlaybackQueueState` 保持 |
| 编排 | `PlaybackCoordinator` 重写内部 | 队列、模式、快照、歌词、音源切换、错误去重 |
| 播放 | **mediamp `MediampPlayer`** | 单媒体播放，不碰队列 |
| 平台 | Android `ExoPlayerMediampPlayer` / 桌面 `MpvMediampPlayer` | 由 mediamp 提供 |

### 5.2 关键映射

#### 状态

| 我们现有 | mediamp | 处理 |
|---|---|---|
| `PlaybackState.isPlaying` | `state.isPlaying`（时钟在走） | 直接映射 |
| `PlaybackState.position` | `currentPositionMillis.value` | 直接映射 |
| `PlaybackState.duration` | `mediaProperties.value?.durationMillis` | **null 时保持 UI 旧值不变**，不再写 0 |
| `PlaybackState.playbackState` | `state.mediaStatus` | 映射表见下 |
| `PlaybackState.errorMessage` | `state.errorOrNull` | 保留我们的 `errorSeq` 计数 |

`MediaStatus` → 我们的 `PlaybackStatus`：

```
Idle       → IDLE
Opening    → BUFFERING
Ready      → READY
Ended      → ENDED
Error      → IDLE（错误另走 errorSeq）
Released   → IDLE
```

#### 队列（我们保留）

`PlaybackCoordinator` 维护 `List<PlayItem>` 与 `currentIndex`；
`select(index)` 时对 mediamp 调 `setMediaData(...)`。

**播放模式**（顺序 / 单曲 / 列表循环 / 随机）仍是我们的事：
监听 `PlaybackEvent.MediaEnded`，按模式决定下一首。

#### 音源与请求头

`UriMediaData(uri = 解析后的地址, headers = CDN 需要的头, extraFiles)`。
音源解析仍走现有 `SourceEngine`，在 `setMediaData` 之前完成。

**懒解析**：保留。队列只存 `cymusic://` 占位，真正播放某一首时才解析并 `setMediaData`。

#### 播放位置恢复

`setMediaData(..., startPositionMillis = snapshot.position)`。
mediamp 在 `Opening` 期间会调整起始位置，这正好解决「恢复时位置被写 0」的根因。

#### 本地文件

`file://` 地址仍需百分号编码（`toPlayableUri`）。`setMediaData` 之前统一
`normalizeLocalFileUri`。这条防御不因换库而删除。

### 5.3 平台侧必须保留的东西

| 能力 | 迁移后归属 | 说明 |
|---|---|---|
| Android `MediaSessionService` | 我们 | `MediaSession.Builder(context, player.impl as ExoPlayer)` |
| Android 通知栏 / 媒体键 | 我们 | 依赖上一条 |
| 桌面 `MediaKeyHandler` | 我们 | Windows 全局热键，与 mediamp 无关 |
| 桌面悬浮歌词 | 我们 | 读 `PlaybackState.currentLrc`，不受影响 |
| 缓存 | **待定，见 5.4** | |
| 快照 | 我们 | 不变 |
| 歌词加载 | 我们 | 不变 |

### 5.4 缓存（需要决策）

现在桌面缓存是「本地 HTTP 回环代理 + 整首 LRU」，因为 VLC 没有可插拔的数据源。
MPV 有自己的缓存机制（`cache-secs`、`demuxer-max-bytes`），但**不等于我们的「整首落盘 LRU」**：

- MPV 缓存是内存中的预读窗口，退出即消失
- 我们的是磁盘持久化、跨次播放命中、有上限与淘汰

**设计文档的建议**：保留现有 `DesktopMediaCache` HTTP 代理不动。
`setMediaData` 的 uri 仍可指向 `http://127.0.0.1:<port>/media/<hash>`，
MPV 与 VLC 一样能播 HTTP。这样缓存这一块**零改动**。

> 这一条需要用户确认：是否接受「保留自建缓存代理」。

### 5.5 删掉的代码

| 文件 | 行数 | 处理 |
|---|---|---|
| `desktop/.../VlcPlayerEngine.kt` | 874 | 删除 |
| `desktop/.../VlcRuntime.kt` | 119 | 删除 |
| `desktop/.../VlcMediaHandle`（同文件） | — | 删除 |
| `desktop/src/desktopMain/resources/vlc/` | 51 MB | 删除 |
| `shared/.../PlayerEngine.kt` | 约 130 | 删除接口 |
| `app/.../MediaPlayerEngine.kt` | 约 200 | 删除 |
| 相关测试 | — | 重写 |

### 5.6 版本升级

```toml
kotlin = "2.5.0"           # 2.3.10 → 2.5.0
ksp = "2.3.15"             # 2.3.10 → 2.3.15（KSP2，与 Kotlin 解耦）
mediamp = "0.6.0"
```

连带需要验证：AGP 9.5.3 对 Kotlin 2.5.0 的支持、Room KSP 在 2.5 下生成是否正常、
Compose 编译器插件版本对齐。

## 6. 风险与缓解

| 风险 | 影响 | 缓解 |
|---|---|---|
| Kotlin 2.5 升级导致整个项目编译失败 | 高 | **先单独做一次「只升版本、不换播放器」的提交**，全绿后再动播放器 |
| Android media3 版本冲突（1.9.0 vs 1.11.1） | 中 | 显式 `resolutionStrategy` 锁定 |
| MPV 在某些机器上不如 VLC 兼容 | 中 | 用户已接受不保留后备；出问题再评估 |
| 播放模式 + MediaEnded 竞态 | 中 | 用 mediamp 的事件而非状态驱动切歌 |
| 缓存代理与 MPV 的兼容性 | 中 | 代理返回标准 HTTP + Range，MPV 支持 |
| 桌面 Linux 运行时的 GPL 许可 | 低（只发 Windows） | NOTICE 记录 |
| 重写协调层引入新 bug | 高 | 保留现有全部契约测试的语义，逐个改写 |

## 7. 验收标准

1. 两个平台都能播放：在线歌、本地歌、已下载歌
2. 播放模式四种都正确（尤其单曲循环与随机的边界）
3. 「播放中杀进程」后重启，队列与进度都恢复
4. 通知栏与媒体键在 Android 可用；桌面全局媒体键可用
5. 歌词与音频同步；桌面悬浮歌词跟随
6. 桌面缓存：播两遍第二遍命中；断网后重播能播（这是第 8 条遗留问题）
7. `duration` 未知时 UI 不显示 `00:00` + 满格进度
8. 全部现有测试语义保留（改写而非删除），新增 mediamp 适配测试
9. `assembleRelease` 通过；NOTICE 更新 MPV/FFmpeg 许可

## 8. 留给实施者的

- 迁移顺序（先升级版本、再 Android、再桌面、最后清理）
- `PlaybackCoordinator` 重写的具体拆分
- 测试的等价改写方式
- 各平台验证的具体命令与截图

## 8.5 实施审查发现（2026-12-08，builder check）

一个独立的实现者审查了本文档并核对了 mediamp 0.6.0 的实际 jar，发现以下**文档未覆盖**的问题。
这些不是猜测，均已从字节码/源码核实。

### 8.5.1 架构问题（最严重）

**Android 的协调层与播放器跨进程分离。**

- `PlaybackCoordinator` 在 app 进程（`AndroidPlaybackHost.kt:73`）
- `MediampPlayer` 必须在 service 进程里（`MusicPlayerService` 持有 ExoPlayer）
- 中间是 `MediaController`，它给的是 `Player`，**不是 `MediampPlayer`**

所以「协调层直接调 `setMediaData`」在 Android 上**做不到**。两条出路：

- **B1**：把 `PlaybackCoordinator` 移进 `MusicPlayerService`
  - 影响：`AndroidPlaybackHost` 的 pendingActions / 断线重连 / 状态桥接（`:79,128-140,287-312`）全部要重写
  - 优点：架构最简单，协调层与播放器同进程
- **B2**：`MusicPlayerService` 通过静态引用暴露 `MediampPlayer`，app 侧直接操作
  - 影响：跨进程直接调用，`checkMainThread` 与线程模型要仔细处理
  - 优点：app 侧改动小

**这一条必须先定，否则无法开始实施。**

### 8.5.2 `setMediaData` 的异常语义（文档缺失）

从 `AbstractMediampPlayer.kt` 核实：

- **打开失败会抛异常**（`:394, 520`），不是回调
- **连续切歌是正常路径上的异常**（`:490` "Superseded before install"）
- 用户快速点「下一首」时，前一次的 `setMediaData` 会以
  `MediaLoadCancellationException` 结束——**这是预期行为，不是错误**

旧引擎对应的是「静默作废」（`VlcPlayerEngine.kt:570-583`）。新的协调层必须：
捕获 `MediaLoadCancellationException` 并**静默忽略**，只把真正的
`PlaybackException` 计入 `errorSeq`。

### 8.5.3 主线程约束（文档缺失）

`play / pause / seekTo / close` 必须在 `mainDispatcher` 上调用，否则抛
`IllegalStateException`（`:244, 267, 288, 313`）。

而桌面端的作用域是 `Dispatchers.Default`（`Main.kt:51`），
`PlaybackCoordinator` 目前是线程无关的（`:37-40`）。迁移后协调层
所有播控调用都要切到主线程，这是新的约束。

### 8.5.4 Android 缓存链（文档错误）

文档 §5.4 只讨论了桌面缓存，但**目标 #4 承诺两端都有缓存**。

核实 `ExoPlayerMediampPlayer.kt:606-624`：`UriMediaData` 分支**写死**了
`DefaultDataSource.Factory`，我们现有的 `ResolvingDataSource` +
`CacheDataSource` + `LoadErrorHandlingPolicy` **无法传入**。

唯一入口是 `mediaSourceInterceptor: ((MediaSource, MediaData) -> MediaSource)?`
（`:147, 432`）——它拿到的是已构建好的 `MediaSource`，需要在拦截器里
**重建**带缓存的 MediaSource。

**这一条要单独立项评估**，不是「零改动」。

### 8.5.5 桌面缓存（文档错误）

文档说「缓存零改动」不准确。代理改写发生在
`DesktopPlaybackHost.resolveItemUrl` / `proxyUrlOr`（`:243-313`），
而它的调用方 `VlcPlayerEngine.playCurrent`（`:596-651`）**正要被删除**。
代理的注册与 `protectCurrent` 观察者必须迁移到新协调层。

### 8.5.6 播放模式的边界（文档不足）

- **单曲循环**：`Ended` 后应 `seekTo(0) + play()`，**不是**重新 `setMediaData`
  （否则会重新走一遍音源解析）
- **通知栏重复/随机**：现在 ExoPlayer 自己的单曲队列会接收系统的
  `repeatMode` / `shuffle` 命令，与我们的队列语义冲突，会表现为
  「点了没反应」或「连续跳两首」
- **`MediaEnded` 事件可能丢**：`MutableSharedFlow(replay=0)`，
  在启动/恢复/重连时先事件后订阅会丢——`REPEAT_ALL` 会停止推进
- **拖到结尾也会触发 `Ended`**，会误触发自动切歌

### 8.5.7 其他缺失

- `togglePlayState` 必须用 `playWhenReady`，不是 `isPlaying`（`PlaybackCoordinator.kt:683-700` 有说明）
- `blankSkips` 空地址队列保护（`VlcPlayerEngine.kt:186-193,713-726`）没有对应实现
- `retryCurrentAtLowerQuality`（`PlaybackCoordinator.kt:547-558`）与
  `engineErrorsAreFinal` 的语义没有交代
- `media3` 1.9.0（mediamp）vs 1.11.1（我们）**没有「可统一」的方向**，
  因为 `media3-session` 1.11.1 是 `MediaSessionService` 必需的，降级会破坏服务层

## 9. 需要用户确认的三件事

1. **缓存方案**：保留现有 HTTP 代理（推荐，零改动），还是改用 MPV 原生缓存？
2. **Kotlin 2.5 升级是否单独作为一个提交先做**（推荐，便于定位问题）？
3. **`duration` 为 null 时的 UI 行为**：显示 `--:--` + 不确定进度条，
   还是显示已播放时间但不画进度？
