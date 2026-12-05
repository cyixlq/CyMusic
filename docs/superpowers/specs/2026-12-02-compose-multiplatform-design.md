# CyMusic 三端化改造设计（Compose Multiplatform）

- 日期：2026-12-02
- 状态：待评审
- 分支：`feature/compose-multiplatform`
- 基线提交：`d24bcec`

## 1. 目标与非目标

### 目标

让现有 Android 音乐应用同时支持 **Android、Windows、macOS** 三端，追求**最大化代码复用**：

- 数据层（五平台接口逆向、实体、Repository）一套代码
- UI 一套代码，按窗口宽度自适应手机/平板/桌面
- 音源插件（lx 用户 API 脚本）一套运行时语义
- 播放能力三端各自可用

### 非目标

- **不做 iOS**（无 Kotlin/Native 需求，全部目标都是 JVM）
- **不照搬 lx-music-desktop 的 Electron 架构**（Chromium 是它的底座，我们没有）
- 不重写平台接口协议（`platform/` 的 4320 行是已验证资产，原样复用）

### 成功标准

1. 三端都能：浏览五平台歌单/榜单/搜索、解析播放地址、播放音频
2. Android 现有 399 个测试全部保持通过
3. UI 组件复用率 ≥ 70%（当前 7/14 个 widget 已共享）
4. 单一命令可产出三端安装包

## 2. 已完成的基础（基线 d24bcec）

### 2.1 模块结构

```
:shared    9975 行  KMP（android + desktop JVM 双目标）
:app      16516 行  Android 应用（Media3 / Room / QuickJS-android）
:desktop    925 行  桌面宿主
```

### 2.2 版本基线（三者必须同时满足）

| 组件 | 版本 | 约束来源 |
|---|---|---|
| AGP | 9.5.3 | ≥9.5（9.0 上限 compileSdk 36） |
| Gradle | 9.6.0 | AGP 9.5 最低要求 |
| compileSdk | 37.2 | Compose 1.13 要求 37.1；37.2 是 AGP 9.5 推荐上限 |
| Compose (AndroidX) | 1.13.0 | 由 CMP 1.13.0 自然解析 |
| Kotlin | 2.3.10 | — |

### 2.3 已完成的平台切口

| 切口 | 机制 | 文件 |
|---|---|---|
| 日志 | `CLog.Sink` 注入 | `shared/utils/CLog.kt` |
| 偏好存储 | `PreferenceStringStore.install()` | `shared/data/repository/` |
| ~~UI 文案/图标~~ | ~~`UiStringsProvider` + `CompositionLocal`~~ —— **已移除（阶段 9 批次 1）**，改为 Compose Resources 直读：`stringResource(Res.string.x)` / `painterResource(Res.drawable.x)`；按枚举选资源用返回资源对象的穷尽 `when` | ~~`shared/ui/res/UiStrings.kt`~~ → `shared/src/commonMain/composeResources/` + `shared/ui/res/ResourceLabels.kt` |
| 主题动态取色 | `expect/actual platformColorScheme` | `shared/ui/theme/` |
| 播放内核 | `PlayerEngine` 接口 | `shared/playback/PlayerEngine.kt` |
| 插件运行时 | `SourcePlatform` 接口 | `shared/source/SourcePlatform.kt` |

> **为什么 UI 文案/图标这一行不再是「切口」**：`UiStringsProvider` 那一层是 CMP 早期
> Compose Resources 在 AGP 9 KMP 下不进 AAR assets 时的绕道。阶段 9 批次 1 的探针证明
> 打开 `androidResources.enable` 后 `:shared` 的 `.cvr` 能正常打进 APK 并被 Robolectric 读到，
> 于是 `StringTable` / `IconTable` / `UiStringsProvider` / `LocalStringTable` / `LocalIconTable`
> 整层删除，两端改为同一个 `Res`。详见
> `docs/superpowers/specs/2026-12-04-phase9-refinement-design.md` §5.1。

### 2.4 已知缺口

**本节记录的是基线 d24bcec 时的状态，三条均已在阶段 4–7 关闭**（保留原文以便对照）：

| 原缺口 | 现状 | 关闭于 |
|---|---|---|
| UI 复用仅 7/14 | `:app` 的 `ui/` 只剩 5 个平台适配文件（`AndroidSongActionHost` + 4 个 `*Platform`），`ui/widget` 目录已不存在；共享层 `ui/` 有 76 个文件 | 阶段 6 |
| 桌面播放未接通 | `MediaController` 在 `desktop/` 已零引用；`VlcPlayerEngine` 经 `DesktopPlaybackHost` 接入 | 阶段 5 |
| 桌面插件运行时未接通 | `desktop` 直接用 `quickjs-kt`（自带 Windows/macOS/Linux 原生库），`SourceEngine` 在 `DesktopPlaybackHost` / `DesktopDownloader` 里真实运行 | 阶段 4 |

**当前仍存在的缺口**：见 §5 阶段 6.5 的「未做」与「已知结构问题」两节。

## 3. 关键技术决策

### 3.1 JS 引擎：统一用 `quickjs-kt`

**决策**：三端统一 `io.github.dokar3:quickjs-kt:1.0.0-alpha13`，替换 Android 现有的 `wang.harlon.quickjs:wrapper-android`。

**依据（实测）**：

```
jvm 制品 2.2MB，自带原生库：
  jni/windows_x64/libquickjs.dll      828 KB
  jni/macos_aarch64/libquickjs.dylib  817 KB
  jni/macos_x64/libquickjs.dylib      771 KB
  jni/linux_x64/libquickjs.so         968 KB

android 制品 1.6MB：
  jni/{arm64-v8a,armeabi-v7a,x86,x86_64}/libquickjs.so

实测（3 用例全过）：
  eval 1+1 = 2
  现代 JS: map:1|spread:3|tmpl:v=42|json:{"a":1}|regex:abcX
  preload 长度: 21265 → 执行成功（返回 JsObject）
```

**为什么优于备选**：

| 方案 | 原生库 | 引擎一致性 | 体积 |
|---|---|---|---|
| **quickjs-kt（选定）** | 自带 | 与 Android 同源（QuickJS） | 2.2MB |
| GraalJS | 不需要 | 不同引擎 | ~40MB |
| 自编 JNI + quickjs-ng | 要自己编 | 同源 | 取决于构建 |

**风险与缓解**：

- 版本是 `alpha13`，API 可能破坏性变更 → **锁定版本**，升级前跑全量测试
- 个人项目（Apache-2.0）→ 记录到 `NOTICE`；必要时 fork 自行维护

### 3.2 音频播放：三端各自最优

| 平台 | 引擎 | 理由 |
|---|---|---|
| Android | Media3 / ExoPlayer | 系统集成（MediaSession、通知、蓝牙控制），不可替代 |
| Windows/macOS | VLCJ 4.12.1 + 随包 libVLC | 纯 Java 无可靠解码器；libVLC 格式覆盖最全 |

统一经 `PlayerEngine` 接口。桌面 libVLC 随包分发（51MB 精简版，`.gitignore` 排除，`scripts/fetch-vlc.ps1` 重建）。
桌面端界面截图用 `scripts/capture-desktop-ui.ps1`（`PrintWindow` 抓窗口，锁屏状态下也可用）。

### 3.3 UI：基于 Navigation 3 SceneStrategy 的自适应

**不采用手写宽度断点**。改用 Material3 Adaptive 的官方方案，理由：断点判断散落在各屏幕里会形成隐式耦合，而 `SceneStrategy` 把「什么宽度显示几个窗格」收敛到导航层一处。

**依赖**（均已确认有多平台制品，含 `-desktop` / `macosarm64` / `macosx64`）：

```kotlin
org.jetbrains.compose.material3.adaptive:adaptive-navigation3:1.3.0
org.jetbrains.compose.material3.adaptive:adaptive-layout:1.3.0
```

**三类布局映射到本应用**

| 屏幕关系 | SceneStrategy | 本应用场景 |
|---|---|---|
| 列表 → 详情 | `ListDetailSceneStrategy` | 歌单列表 → 歌单详情；搜索结果 → 歌曲详情 |
| 主内容 + 辅助 | `SupportingPaneSceneStrategy` | 播放页 + 队列面板；歌词 + 评论 |
| 单栏 | 默认（无策略） | 设置、关于、桌面歌词设置 |

**关键实现约束**（来自 skill）：

1. **必须走 SceneStrategy，不用 `ListDetailPaneScaffold`/`SupportingPaneScaffold`** —— 后者是旧 API
2. 详情页在 list-detail 布局下**不显示返回箭头**
3. 详情页全屏必须是可选的，在 list-detail 下要关闭全屏
4. 列表项用 metadata 标记：`ListDetailSceneStrategy.listPane(detailPlaceholder = {...})`
5. 详情项用 `ListDetailSceneStrategy.detailPane()`

**导航区自适应**

用 `NavigationSuiteScaffold`（来自 `adaptive-layout`）替代现有 `Scaffold` + `NavigationBar`：

- 手机竖屏 → 底部导航栏
- 平板/折叠屏展开 → 侧边导航栏（`NavigationRail`）
- 桌面宽屏 → 常驻导航栏

现有 `HomeScreen` 底部的 `NavigationBar` + `PlayerCard` 需要重构为 `NavigationSuiteScaffold(navigationItems = ...)`。

**列表自适应**

`LazyColumn` → `LazyVerticalGrid(columns = GridCells.Adaptive(<最小宽度>.dp))`：

| 列表 | 最小列宽建议 |
|---|---|
| 歌单网格 | 160dp |
| 歌曲列表 | 不改为网格（行信息密度高，单列更合适） |
| 榜单 | 200dp |

**播放页的特殊性**

`PlayerScreen` 已有 `COMPACT_BREAKPOINT = 600.dp` 的横竖布局切换（实际是横屏/竖屏判断，不是窗口宽度）。这部分**保留**——它是单个屏幕内部的布局变化，不是窗格关系，不属于 SceneStrategy 的职责。但要把 `LocalConfiguration` 的判断改为 `BoxWithConstraints`，因为桌面端没有"屏幕方向"概念，只有窗口尺寸。

**截图为证**

skill 要求为各形态建立截图基线。现有 Roborazzi 已在跑，需扩展为四个 `Devices` 预设：

```kotlin
@Preview(name = "Phone", device = Devices.PHONE)
@Preview(name = "Foldable", device = Devices.FOLDABLE)
@Preview(name = "Tablet", device = Devices.TABLET)
@Preview(name = "Desktop", device = Devices.DESKTOP)
annotation class FormFactorPreviews
```

注意：Roborazzi 是 JVM 测试，`Devices.DESKTOP` 的预览需要通过 `@Config(qualifiers = ...)` 指定尺寸；桌面端的真实渲染验证仍需跑 `:desktop:run`。

## 4. 目标架构

```
┌─────────────────────────────────────────────────────────┐
│ :shared (KMP: android + desktop)                        │
│                                                          │
│  data/         五平台接口、实体、Repository（已完成）      │
│  platform/     kw/kg/tx/wy/mg 逆向实现（已完成）          │
│  source/       SourceEngine（QuickJS 统一）              │
│  playback/     PlayerEngine 接口、队列逻辑（待迁入）      │
│  ui/           主题、7 个 widget（已完成）→ 目标 14 个    │
└─────────────────────────────────────────────────────────┘
        ↑                                      ↑
   ┌────┴─────┐                        ┌───────┴──────┐
   │  :app    │                        │  :desktop    │
   │ Android  │                        │ Win / macOS  │
   │          │                        │              │
   │ Media3   │                        │ VLCJ         │
   │ Room     │                        │ SQLite KMP   │
   │ MediaStore│                       │ 文件系统      │
   │ 悬浮窗    │                        │ 独立窗口      │
   └──────────┘                        └──────────────┘
```

## 5. 实施计划

按「每阶段结束 Android 可构建可运行」推进。

### 已完成（阶段 1–8）

| 阶段 | 内容 | 状态 |
|---|---|---|
| 1 | 建 `:shared`（KMP 双目标），数据层 63 文件下沉 | ✅ |
| 2 | 版本基线上调至 CMP 可用，7 个 widget 共享，主题 expect/actual | ✅ |
| 3 | `PlayerEngine` 接口 + 两端适配，`SourcePlatform` 切口，libVLC 随包 | ✅ |
| 4 | 统一 JS 引擎（quickjs-kt），弃用 `wang.harlon.quickjs` | ✅ |
| 5 | 桌面播放接通（VLCJ），`PlaybackRepository` 拆为共享队列 + 两端适配 | ✅ |
| 6 | UI 全面共享：导航层 + 17 个 Screen + 剩余 widget | ✅ |
| 6.5 | 导航层自适应（Material3 Adaptive） | ✅ |
| 6.8 | 依赖清理 | ✅ |
| 7 | Room → KMP，8 个 Migration 迁 `SQLiteConnection` | ✅ |
| 8 | 桌面 UX 打磨（托盘 / 媒体键 / 歌词 / 下载 / 全屏）；任务栏进度暂缓 | ✅ |

**各阶段详情与踩坑见下方对应小节。** 阶段 4–6 的「范围 / 验收」保留为原始计划，
其完成情况在各小节末尾补记。

### 待执行

### 阶段 4：统一 JS 引擎（替换 QuickJS wrapper）

**范围**
- 用 `quickjs-kt` 重写 `SourceEngine` 的桥接层
- Android 弃用 `wang.harlon.quickjs:wrapper-android`
- 删除 `SourcePlatform` 的 base64/线程切口（quickjs-kt 自带协程调度）

**改动文件**
```
shared/build.gradle.kts                  换成 quickjs-kt 依赖
shared/source/SourceEngine.kt            桥接改 QuickJs API
shared/source/SourcePlatform.kt          精简为「资源读取」单一职责
app/source/AndroidSourcePlatform.kt      简化
desktop/.../DesktopSourcePlatform.kt     简化
shared/.../UserApiPreload.js 相关        native 函数注册方式改写
```

**验收**
- `DesktopPlayUrlTest` 从 SKIP 变为真正解析出 URL
- Android 插件仍能播放（真机验证）

**风险**：`quickjs-kt` 的 native 函数注册 API 与 `wrapper-android` 不同，六个必需原生函数（`utils_str2b64` 等）需要按新 API 重注册。

**完成情况（2026-12-03）**

- `SourceEngine` 全面改用 `quickjs-kt`；`wang.harlon.quickjs` 两个制品已从 toml 与所有 build 文件移除
- 六个原生函数用 `define` DSL 重新注册；`console` 也由 `SourceEngine.registerNatives` 补上
- `SourcePlatform` 精简为「读插件源码 + 读预加载脚本」单一职责
- 桌面端 `SourceEngine` 真实运行（`DesktopPlaybackHost` / `DesktopDownloader`）

**踩坑（详见 §5 阶段 8 的踩坑记录与项目 `AGENTS.md`）**：JS 函数对象不能转 Kotlin 类型、
必须先把函数挂到 `globalThis`；`evaluate` 是 suspend 而调用方是阻塞式，`SourceEngine`
内部用专用单线程调度器 + `CountDownLatch` 有界等待，**不能改回 `runBlocking(jsDispatcher)`**（会死锁）。

### 阶段 5：桌面播放接通

**范围**
- `PlaybackRepository` 改为完全依赖 `PlayerEngine`（当前 20+ 处直接操作 `MediaController`）
- 抽出 `PlaybackQueue` 纯逻辑到 shared
- 桌面注入 `VlcPlayerEngine`

**改动文件**
```
app/utils/PlaybackRepository.kt     941 行，主力改造
  → 拆为 shared/playback/PlaybackQueue.kt（纯逻辑）
  + app/playback/AndroidPlaybackController.kt（Media3 适配）
  + desktop/playback/DesktopPlaybackController.kt（VLCJ 适配）
```

**验收**
- 桌面点歌能出声（真实 CDN 流）
- Android 播放行为零回归（399 测试 + 真机）

**风险**：`PlaybackRepository` 有快照持久化、音质降级、歌词加载等业务逻辑，需逐段剥离并测试。

**完成情况（2026-12-03）**

实际落点与计划略有不同——没有拆出 `PlaybackQueue` 纯逻辑类，而是用了更贴合现有代码的形态：

| 共享层 | 内容 |
|---|---|
| `shared/playback/PlayerEngine.kt` | 播放内核接口 |
| `shared/playback/PlaybackCoordinator.kt` | 队列编排 |
| `shared/playback/PlaybackSnapshot.kt` | 队列快照（键 `playback_snapshot_v2`） |
| `shared/playback/PlayerEngineHolder.kt` | 内核持有 |
| `shared/playback/LocalLyricReader.kt` | 本地歌词读取切口 |

两端适配：`app/playback/{MediaPlayerEngine, AndroidPlaybackHost, AndroidPlaybackUi}`、
`desktop/playback/{VlcPlayerEngine, DesktopPlaybackHost, DesktopPlaybackUi, VlcRuntime}`。
`MediaController` 在 `desktop/` 已零引用。

**验收**：桌面点歌能出声（真实 CDN 流，五平台 `musicUrl` 均可解析）；Android 播放零回归。

### 阶段 6：UI 全面共享（含 Screen 与导航层）

**范围（自 2026-12-03 修订，原计划只写 widget）**

原计划只迁 7 个 widget，但那样桌面端永远只有「歌单 + 榜单」两个页面。实际目标是**整个 UI 层共享**，分三层推进：

| 层 | 内容 | 文件数 | 阻碍 |
|---|---|---|---|
| **导航层** | `Route` / `LocalNavController` / `AppNav` | 3 | 无（只依赖 `NavKey` + `@Serializable`，都可共享） |
| **Screen 层** | 17 个 Screen / Page（5399 行） | 17 | 14 个零阻碍；3 个需平台切口 |
| **widget 层** | 剩余 7 个 widget | 7 | 依赖 `PlaybackRepository`（阶段 5 已就绪） |

**Screen 层的阻碍分析（实测）**

| Screen | 真实 Android 依赖 | 对策 |
|---|---|---|
| `LocalMusicScreen` 416 行 | `Manifest` / `Build` / `rememberLauncherForActivityResult` / `ActivityResultContracts` | 抽 `LocalMusicPermissionRequester` 切口 |
| `PlayerScreen` 870 行 | `Activity` / `Configuration` / `Bitmap` / `WindowCompat` / `Palette` | 抽 `ImmersiveModeController` + `PaletteExtractor` 两个切口 |
| `SettingsScreen` 349 行 | `Context`（启动系统设置页） | 抽 `SystemSettingsLauncher` 切口 |
| 其余 14 个 | 无（只有 `stringResource`/`painterResource`） | 直接迁 |

**widget 层的阻碍与对策（沿用原计划）**

| widget | 阻碍 | 对策 |
|---|---|---|
| `SongListItem` 336 行 | 依赖 `PlaybackRepository` | 阶段 5 已提供 `PlaybackCoordinator` 接口，直接迁 |
| `LyricUI` 786 行 | `Utils.kt` 的动画扩展 | 动画工具函数迁入 shared |
| `CollapsingCoverHeader` | `coil3` AsyncImage + `LocalConfiguration` | coil3 有 KMP 版；配置改 `BoxWithConstraints` |
| `PlayerCard` / `PlayerScaffold` | `PlaybackRepository` | 同上 |
| `RefreshSongList` / `PlayListSheet` | 同上 | 同上 |

**四个平台切口**

```kotlin
// 本地音乐权限（Android 是运行时权限，桌面无此概念）
fun interface LocalMusicPermissionRequester {
    fun request(onResult: (Boolean) -> Unit)
}

// 沉浸式状态栏（Android 有状态栏，桌面无）
fun interface ImmersiveModeController {
    fun setImmersiveMode(enabled: Boolean, lightStatusBar: Boolean)
}

// 封面取色（Android 用 Palette，桌面用自写实现或 coil 内置）
fun interface PaletteExtractor {
    suspend fun extract(imageBytes: ByteArray): ArtworkPalette
}

// 跳转系统设置（Android 跳应用通知设置，桌面跳控制面板/无操作）
fun interface SystemSettingsLauncher {
    fun openAppNotificationSettings()
}
```

**验收**
- 桌面端完整可用：浏览 → 搜索 → 歌单详情 → 播放 → 歌词 → 队列 → 设置
- Android UI 零回归（Roborazzi 基线通过，423 测试全绿）

**完成情况（2026-12-03）**

三层全部完成。`:app` 的 `ui/` 目录现在只剩 5 个平台适配文件：

```
app/ui/AndroidSongActionHost.kt
app/ui/platform/{AndroidDownloadPlatform, AndroidLocalMusicPlatform,
                 AndroidPlayerPlatform, AndroidSettingsPlatform}.kt
```

`app/ui/widget` 目录已不存在；共享层 `shared/ui/` 有 76 个文件，包含全部 17 个 Screen/Page
与所有 widget。四个平台切口按计划落地（本地音乐权限、沉浸式模式、封面取色、系统设置跳转）。

**验收**：桌面端完整可用（浏览 → 搜索 → 歌单详情 → 播放 → 歌词 → 队列 → 设置）；
Android Roborazzi 基线通过、423 测试全绿。

### 阶段 6.5：导航层自适应（SceneStrategy 改造）

这个阶段独立于 widget 迁移，因为改动集中在导航层，且必须先于布局调整。

**依赖引入**

```kotlin
implementation(libs.adaptive.navigation3)  // org.jetbrains.compose.material3.adaptive:adaptive-navigation3:1.3.0
implementation(libs.adaptive.layout)       // org.jetbrains.compose.material3.adaptive:adaptive-layout:1.3.0
```

两者都需加入 `:shared` 的 `commonMain`（Android 目标会自动切 AndroidX 实现）。

**改造步骤**（按 skill 的顺序）

1. **建立截图基线**：新增 `@FormFactorPreviews`（Phone/Foldable/Tablet/Desktop 四预设），覆盖主要屏幕
2. **导航区自适应**：`HomeScreen` 的 `NavigationBar` → `NavigationSuiteScaffold`
3. **列表-详情窗格**：
   - `AppNav` 的 `NavDisplay` 加 `sceneStrategies = listOf(rememberListDetailSceneStrategy())`
   - `Route.Home` 条目加 `ListDetailSceneStrategy.listPane(detailPlaceholder = ...)`
   - `Route.PlaylistDetail` / `BoardDetail` / `MyPlaylistDetail` 条目加 `ListDetailSceneStrategy.detailPane()`
   - 搜索页不做列表-详情：搜索结果点进去就是播放，没有「详情」这一层
4. **辅助窗格**：播放页的队列面板用 `SupportingPaneSceneStrategy`（**未做**，见下）
5. **列表网格化**：歌单列表改自适应网格

**已完成（2026-12-04）**

| 项 | 实现 |
|---|---|
| 导航区 | `NavigationSuiteScaffold` + `NavigationSuiteItem`，底部栏/侧栏/抽屉由窗口宽度自动选 |
| 列表-详情 | `rememberListDetailSceneStrategy<NavKey>()` + 三个详情路由的 `detailPane()` |
| 返回箭头 | `AppToolBar(showBackButton = ...)`，由 `isDetailPane()` 判定；判定读 scaffold 的 `targetState`，转场期间就隐藏 |
| 歌单网格 | `GridCells.Fixed(手算列数)`，见下方踩坑 |
| 榜单网格 | `GridCells.Adaptive(200.dp)`，分组标题 `GridItemSpan(columns)` 横跨整行 |

**`NavigationSuiteScaffold` 不在 `adaptive-layout` 里**：它在单独的制品
`org.jetbrains.compose.material3:material3-adaptive-navigation-suite:1.9.0`。
版本号跟 Material3（1.9.0），不跟 adaptive（1.3.0）——两个制品版本线不同。

**`navigation3-ui` 1.2.0 没有单数的 `sceneStrategy` 参数**，只有
`sceneStrategies: List<SceneStrategy<T>>`，且 `T : Any`。写成
`NavDisplay<NavKey>(sceneStrategies = listOf(strategy), ...)`。

**踩坑：`GridCells.Adaptive(160.dp)` 会毁掉手机端**

spec 原写的 160dp 是拍脑袋值。360dp 手机竖屏减去 24dp padding 只有 336dp，
`Adaptive(160.dp)` 算出 **1 列**——方图卡片被撑成占满整屏的巨图，比原来的固定 3 列差得多。
Roborazzi 基线（画布约 340dp）当场抓到。

正确做法是**从既有视觉基线反推最小列宽**：3 列 @ 360dp ≈ 104dp/列。
因此用 `GridCells.Fixed(手算列数)`，列数 = `(可用宽 + 间距) / (104dp + 间距)`，
下限 3 保证窄窗口不退化成 1–2 列。
改回 3 列下限后 Roborazzi 基线**零变化**，证明与既有设计一致。

**上限不能压太死**：最初写 `coerceIn(3, 8)`，1280dp 平板被卡在 8 列，
每列 155dp，比手机端 104dp 大 50%——同一份 UI 在平板和手机上观感不一致。
四形态基线一画出来就暴露了。改成 `coerceAtLeast(3)` 后，列数跟着宽度走，
卡片尺寸在各形态之间保持接近。

**四形态截图基线（已做）**

分两条渲染路径，因为它们真的不一样：

| 路径 | 位置 | 渲染机制 |
|---|---|---|
| Android | `app/src/test/.../HomeScreenFormFactorScreenshotTest.kt` | Robolectric + layoutlib |
| Desktop | `shared/src/desktopTest/.../DesktopFormFactorScreenshotTest.kt` | 真实 Compose Desktop（Skiko + JVM） |

两处都覆盖 Phone 360 / Foldable 673 / Tablet 1280 / Desktop 1440 四种尺寸
（`app/src/test/.../FormFactor.kt` 的 `FormFactors` 与桌面测试里的 `formFactors` 保持一致）。

- Android 侧用 Robolectric 的 `@Config(qualifiers = "w360dp-h780dp-160dpi")`，
  基线落在 `app/src/test/screenshots/`
- 桌面侧用 `runSkikoComposeUiTest(size = Size(w, h))` + `roborazzi-compose-desktop`，
  基线落在 `shared/build/screenshots/desktop/`

**为什么桌面侧要单独做**：CMP 在 Android 走 AndroidX 实现、在桌面走 Skiko，
字体度量、图片解码、布局取整都可能不同。只测一条路径不能证明「同一套自适应布局两端都对」。

**踩坑：`roborazzi-compose-desktop` 的包名不统一**

`captureRoboImage` 在 `io.github.takahirom.roborazzi`，而 `RoborazziOptions` /
`provideRoborazziContext` 在 `com.github.takahirom.roborazzi`。这是 Roborazzi 自身的历史遗留，
两个包都要 import。另外桌面端没有 Gradle 任务开关，必须显式传
`RoborazziTaskType.Record`，否则 `captureRoboImage` 会因 `taskType.isEnabled() == false` 静默返回。

**未做（明确记录）**

- **辅助窗格**（`SupportingPaneSceneStrategy`）：播放页队列面板。播放页是整屏覆盖式路由，
  改成辅助窗格要重排整页，收益不抵风险，本期不做。**播放页应当全屏展示，这是有意为之。**

**结构问题已修复（2026-12-04）**

原问题：导航 rail 由 `HomeScreen` 持有，而 `HomeScreen` 正是列表窗格的内容——
双窗格下 rail 落在**列表窗格内部**，高度只到列表窗格，详情窗格没有导航。

修法是把 `NavigationSuiteScaffold` 提到 `AppNav` 层包住整个 `NavDisplay`：

| 改动 | 说明 |
|---|---|
| `Route.Home` | `data object` → `data class Home(val tab: Int = 0)`，页签由路由承载 |
| `HomeScreen` | 不再持有 scaffold 与顶栏，改为受控页签（`tab` + `onTabChange`） |
| `AppNav` | scaffold 包住 `NavDisplay`；`HomeTopBar` 也提到外面横跨两个窗格 |
| 导航区显隐 | 非首页路由（详情/设置等）调 `navState.hide()`，二级页不显示导航区 |

**顶栏必须一起提**：只提导航栏而把 `TopAppBar` 留在 `HomeScreen` 里，
详情窗格顶部会留一条空白带（截图验证过）。同理，顶栏要横跨「列表 + 详情」。

**页签切换用替换而非入栈**：`backStack[backStack.lastIndex] = Route.Home(tab)`，
否则点几次页签会堆出一串 `Home` 条目，返回键要按很多次。

**为什么用 Int 而不是 enum**：路由保持纯数据，默认值 0 让旧行为不变，
也避免 enum 序列化在 `SavedStateConfiguration` 里的额外注册。

**关键约束**

- 详情页在双窗格模式下**不显示返回箭头**
- `PlayerScreen` 的 `COMPACT_BREAKPOINT` 保留（屏幕内部布局），但 `LocalConfiguration` 改 `BoxWithConstraints`
- 不要在 list-detail 模式下让详情页全屏

**验收**
- 手机：单栏 + 底部导航，行为与现在一致
- 平板/折叠屏：左列表右详情，无返回箭头
- 桌面宽窗：三栏，导航常驻
- Roborazzi 基线通过（已确认零变化）

**依赖兼容性（已验证）**：

- `adaptive-navigation3:1.3.0` 声明依赖 `navigation3-ui:1.1.0`
- 项目现用 `navigation3-multiplatform:1.2.0`，Gradle 取高版本 → **解析为 1.2.0，无降级**
- `:shared:compileKotlinDesktop` 与 `:app:checkProDebugAarMetadata` 均通过

### 阶段 6.8：依赖清理（持续进行）

保持项目干净，避免历史包袱随三端化扩散。

**已清理（本次完成）**

| 依赖 | 依据 | 结果 |
|---|---|---|
| `retrofit2` | 0 个文件引用 | 已删（声明 + toml 条目 + 版本号） |
| `retrofit2-converter-gson` | 0 个文件引用 | 已删 |
| `okhttp-logging-interceptor` | 0 个文件引用 | 已删 |
| `androidx.media`（旧版） | 0 个引用，已被 media3 完全替代 | 已删 + 版本号 |
| `androidx.room-ktx` | 0 个引用，`room-runtime` 已足够 | 已删 |
| desktop `quickjs-kt` 重复声明 | `desktopTest` 继承 `desktopMain` | 已删冗余项 |

**验证**：`cleanTest` + `:app:testProDebugUnitTest` → **399 测试全过，0 失败**；三端编译通过。

**踩坑记录（2 处）**

1. `backdrop` 被误判未使用：grep 模式写成 `kyant0`，实际 import 是 `com.kyant.backdrop`，删除后编译失败，已恢复。
2. `coil-network-okhttp` **不能删**：它通过 SPI 注册 `NetworkFetcher`，删除后编译仍通过，但运行期 `AsyncImage` 加载网络封面会失败——**编译验证发现不了**。

**教训**

- 判定「未使用」不能只靠字符串匹配，必须编译验证
- **但编译通过也不等于可删**：SPI/反射注册的依赖（如 Coil 的网络后端）编译期无引用、运行期必需
- 这类依赖应保留，且**被其他库传递提供的直接依赖应当显式声明**

**顺带修正**：`app` 的 `DownloadWorker` 直接使用 OkHttp，此前完全依赖 `coil-network-okhttp` 传递提供，属隐式依赖；已补上显式 `implementation(libs.okhttp)`。

**保留的依赖及理由**

| 依赖 | 使用情况 |
|---|---|
| `gson` | 34 个文件（实体序列化、快照持久化） |
| `coil3` | 11 个文件（封面加载） |
| `okhttp` | 5 个文件（平台接口） |
| `backdrop` (`com.kyant`) | HomeScreen / SearchScreen 的模糊背景 |
| `palette` | PlayerScreen 封面取色 |
| `work-runtime` | DownloadScheduler / DownloadWorker |
| `kotlinx-serialization` | Route 的 `@Serializable` |

**待阶段 4 完成后清理**

- `wang.harlon.quickjs:wrapper-android`（shared/androidMain + app/androidTest 在用）
- `wang.harlon.quickjs:wrapper-java`（shared/desktopMain 在用）
- `:app` 的 `implementation(libs.quickjs.wrapper.android)`（AndroidSourcePlatform 替换后）

**持续规则**

1. 新增依赖前先检查是否已由传递依赖提供
2. 删除依赖前必须跑 `cleanTest` + 三端编译，不能只看 grep
3. 每个阶段结束时复核一次依赖清单

### 阶段 7：Room → KMP

**范围**
- `androidx.room:2.8.5` 已是 KMP 版，配合 `BundledSQLiteDriver`
- 9 个 Migration 改用 `SQLiteConnection` API
- 桌面数据落 `~/.cymusic/cymusic.db`

**验收**
- 三端自建歌单、收藏、下载记录可读写
- Android 升级路径不丢数据（Migration 全通过）

**风险**：Migration 的 `SupportSQLiteDatabase` → `SQLiteConnection` 签名变化，9 个文件都要改；需确保 Android 老用户升级不丢数据。

**完成情况（2026-12-03）**

- 实体、DAO、数据库定义、8 个 Migration 全部进 `shared/commonMain`
- Migration 改用 `SQLiteConnection` + `execSQL` 扩展（Room KMP 的唯一签名变化）
- `CyMusicDatabase` 只保留版本号与迁移数组；两端各自 build 实例：
  - Android：`AndroidDatabase.kt`，系统 SQLite
  - 桌面：`DesktopDatabase.kt`，`BundledSQLiteDriver`，落 `~/.cymusic/cymusic.db`
- `LibraryRepository` / `DownloadStore` / `LocalMusicStore` 一并下沉，两端共用
- KSP 配置：`kspCommonMainMetadata` + `kspAndroid` + `kspDesktop` 三处挂载

**验证**：schema 快照未被改动（表结构与 Android 原有版本一致）、15 个迁移测试全过、
新增 3 个桌面真库测试、实机确认库文件生成位置。

### 阶段 8：桌面 UX 打磨

**范围**
- 窗口：最小尺寸、记忆位置、全屏
- 系统集成：托盘、媒体键、任务栏进度
- 桌面歌词：独立置顶窗口
- 下载：文件系统直写（替代 MediaStore）

**完成情况（2026-12-03）**

| 项 | 状态 | 落点 |
|---|---|---|
| 窗口记忆（尺寸/位置/最大化）+ 最小尺寸 | 完成 | `ui/WindowStateStore.kt` |
| 系统托盘（播放/切歌/显示/退出） | 完成 | `ui/DesktopTray.kt` |
| 全局媒体键（Windows） | 完成 | `ui/MediaKeyHandler.kt` |
| 桌面歌词（置顶透明窗口） | 完成 | `ui/DesktopLyricWindow.kt` + 共享 `LyricLineLocator` |
| 下载直写文件系统 | 完成 | `download/DesktopDownloader.kt` + 共享 `DownloadCore` |
| 全屏（F11 切换 / Esc 退出） | 完成 | `ui/FullscreenController.kt` |
| 任务栏进度 | **暂缓（2026-12-03 决定）** | 需要 AWT `Taskbar` + 平台差异处理；用户明确暂不做 |

**踩坑记录**

- 媒体键第一版自己声明 `user32.GetMessage`，运行期 `UnsatisfiedLinkError`。
  改用 `jna-platform` 现成的 `User32` 后正常，实机输出「已注册媒体键 3/3」。
  这类错误编译期发现不了，必须实机启动验证。
- `application { }` 与 `Window { }` 的 lambda 都是 `@Composable` 作用域，
  但 `minimumSize` 不是 `Window` 的参数，要从 `FrameWindowScope.window` 上设。
- 恢复全屏前的放置状态时，若偏好里存的恰好是 `Fullscreen`，Esc「退出全屏」
  会立刻又进全屏，表现为按键失灵。`parsePlacement` 必须把 `Fullscreen`
  当作非法恢复目标退回 `Floating`（`FullscreenPlacementTest` 固定该边界）。
- 桌面壳层一度用了裸 `MaterialTheme {}` 而非 `DesktopTheme`，导致配色退回
  Material3 默认值。编译与单测都发现不了，只有真跑起来看界面才暴露。
- 截 Skiko 硬件加速窗口必须用 `PrintWindow` + `PW_RENDERFULLCONTENT`；
  常规 GDI `CopyFromScreen` 只能拿到纯色。脚本见 `scripts/capture-desktop-ui.ps1`。
- 该脚本与 `fetch-vlc.ps1` 都含中文注释，PowerShell 5.1 按 GBK 读取无 BOM 的
  UTF-8 文件会截断字符串导致解析失败。**`.ps1` 文件必须存为 UTF-8 with BOM**。

## 6. 测试策略

| 层级 | 手段 | 覆盖 |
|---|---|---|
| 共享层单测 | `:shared` desktopTest（**208 个**，2026-12-04 实测） | 平台接口、Repository、队列逻辑 |
| Android 回归 | `:app` Robolectric（**423 个**，2026-12-04 实测） | UI 行为、截图基线 |
| 桌面单测 | `:desktop` desktopTest | VLC 引擎、插件运行时 |
| 端到端 | 实网冒烟（`KW_LIVE_SMOKE=1`） | 五平台真实接口 |

**每个阶段的完成定义（DoD）**：
1. 三端编译通过
2. Android 423 测试全绿
3. `:shared` 测试全绿
4. Release APK 打包成功
5. 桌面窗口能启动

### 已修复问题（2026-12-04）

**`BatchBottomBarVisibilityTest.onlinePlaylistDownloadFollowsChannel` 在 `std` 变体下失败**

```
java.lang.AssertionError: Pro 应保留下载入口，Std 应隐藏
expected:<0> but was:<1>
```

- 测试断言 `ChannelConfig.downloadsEnabled` 为 false 时「下载」按钮应为 0 个，实际 1 个
- **已在干净 HEAD（1839814）的独立 worktree 上复现**，与阶段 6.5 的自适应改动无关
- 根因：`BatchSongsScreen` 读 `LocalCapabilities.current.downloadsEnabled`，
  而测试的 `setContent` 没有 provide `LocalCapabilities`，于是用了默认值
  `AppCapabilities(downloadsEnabled = true)` —— 默认值恰好是 Pro 的行为
- **已修复**：测试的两处 `setContent` 都包一层
  `CompositionLocalProvider(LocalCapabilities provides AppCapabilities(downloadsEnabled = ChannelConfig.downloadsEnabled))`
- 修复后 `testStdDebugUnitTest` 与 `testProDebugUnitTest` 均全绿（各 423 个）
- 这不是产品缺陷：真机上 `AndroidApp` 会 provide 正确的 `ChannelConfig.downloadsEnabled`

**教训**：共享组件读 `CompositionLocal` 时，测试必须显式 provide 真实值——
缺省值是为「预览/兜底」设计的，不能代表任何渠道的行为。

## 7. 风险登记

| 风险 | 影响 | 缓解 |
|---|---|---|
| `quickjs-kt` alpha API 变更 | 中 | 锁版本，升级前全量测试 |
| `quickjs-kt` 作者停止维护 | 高 | fork 自维；原生库已随包，可控 |
| VLCJ 51MB 体积 | 低 | 精简插件集；`.gitignore` + 重建脚本 |
| `PlaybackRepository` 改造引入回归 | **高** | 分段改造，每段跑全量测试 |
| Migration 改动丢用户数据 | **高** | 桌面用新库；Android 保持原 schema + 逐版本验证 |
| macOS 未实测（本机仅 Windows） | 中 | 依赖 quickjs-kt 与 VLCJ 的官方 macOS 二进制；CI 或借机验证 |
| SceneStrategy 改造影响导航行为 | 中 | 分步改造：先导航区 → 再列表详情；每步跑 Roborazzi 四形态基线 |

## 8. 待确认事项

1. **macOS 验证方式**：本机是 Windows，macOS 只能靠 CI 或用户实机验证 —— **仍未解决**
2. ~~**`quickjs-kt` 是否接受 alpha 依赖**~~ —— **已解决**：现用 `1.0.19`（非 alpha），
   `AGENTS.md` 已把版本与六个原生函数要求写死，无需回退 GraalJS
3. ~~**UI 三档断点的具体数值**~~ —— **已解决**：不自写断点，交给
   `NavigationSuiteScaffold` 与 `ListDetailSceneStrategy` 依据窗口宽度自动判断（见阶段 6.5）
