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
| UI 文案/图标 | `UiStringsProvider` + `CompositionLocal` | `shared/ui/res/UiStrings.kt` |
| 主题动态取色 | `expect/actual platformColorScheme` | `shared/ui/theme/` |
| 播放内核 | `PlayerEngine` 接口 | `shared/playback/PlayerEngine.kt` |
| 插件运行时 | `SourcePlatform` 接口 | `shared/source/SourcePlatform.kt` |

### 2.4 已知缺口

1. **UI 复用仅 7/14**：剩余 widget 依赖 `PlaybackRepository`、`ChannelConfig`、`coil3`、`LocalConfiguration`
2. **桌面播放未接通**：`VlcPlayerEngine` 已实现并验证能加载 libVLC，但 `PlaybackRepository` 仍直接操作 `MediaController`
3. **桌面插件运行时未接通**：`DesktopSourcePlatform` 已实现，但 `wrapper-java` 缺原生库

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

### 3.3 UI：单套自适应布局

沿用现有 `COMPACT_BREAKPOINT = 600.dp`，扩展为三档：

| 宽度 | 布局 | 主要形态 |
|---|---|---|
| < 600dp | 手机 | 底部导航 + 单栏 |
| 600–1000dp | 平板 | 双栏（列表 + 详情） |
| > 1000dp | 桌面 | 三栏（导航栏 + 列表 + 常驻播放栏） |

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

### 已完成（阶段 1–3，基线 d24bcec）

| 阶段 | 内容 | 状态 |
|---|---|---|
| 1 | 建 `:shared`（KMP 双目标），数据层 63 文件下沉 | ✅ |
| 2 | 版本基线上调至 CMP 可用，7 个 widget 共享，主题 expect/actual | ✅ |
| 3 | `PlayerEngine` 接口 + 两端适配，`SourcePlatform` 切口，libVLC 随包 | ✅ |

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

### 阶段 6：UI 全面共享

**范围**
- 剩余 7 个 widget 迁入 shared
- 建立三档自适应布局

**阻碍与对策**

| widget | 阻碍 | 对策 |
|---|---|---|
| `SongListItem` 336 行 | 依赖 `PlaybackRepository`（阶段 5 后可用接口） | 阶段 5 之后迁移 |
| `LyricUI` 786 行 | `Utils.kt` 的动画扩展 | 动画工具函数迁入 shared |
| `CollapsingCoverHeader` | `coil3` AsyncImage + `LocalConfiguration` | coil3 有 KMP 版；配置改 `BoxWithConstraints` |
| `PlayerCard` / `PlayerScaffold` | `PlaybackRepository` | 同 SongListItem |
| `RefreshSongList` / `PlayListSheet` | 同上 | 同上 |

**验收**
- 桌面端完整可用：浏览 → 搜索 → 播放 → 歌词 → 队列
- Android UI 零回归（Roborazzi 基线通过）

### 阶段 7：Room → KMP

**范围**
- `androidx.room:2.8.5` 已是 KMP 版，配合 `BundledSQLiteDriver`
- 9 个 Migration 改用 `SQLiteConnection` API
- 桌面数据落 `~/.cymusic/cymusic.db`

**验收**
- 三端自建歌单、收藏、下载记录可读写
- Android 升级路径不丢数据（Migration 全通过）

**风险**：Migration 的 `SupportSQLiteDatabase` → `SQLiteConnection` 签名变化，9 个文件都要改；需确保 Android 老用户升级不丢数据。

### 阶段 8：桌面 UX 打磨

**范围**
- 窗口：最小尺寸、记忆位置、全屏
- 系统集成：托盘、媒体键、任务栏进度
- 桌面歌词：独立置顶窗口
- 下载：文件系统直写（替代 MediaStore）

## 6. 测试策略

| 层级 | 手段 | 覆盖 |
|---|---|---|
| 共享层单测 | `:shared` commonTest（120 个已有） | 平台接口、Repository、队列逻辑 |
| Android 回归 | `:app` Robolectric（399 个） | UI 行为、截图基线 |
| 桌面单测 | `:desktop` desktopTest | VLC 引擎、插件运行时 |
| 端到端 | 实网冒烟（`KW_LIVE_SMOKE=1`） | 五平台真实接口 |

**每个阶段的完成定义（DoD）**：
1. 三端编译通过
2. Android 399 测试全绿
3. `:shared` 测试全绿
4. Release APK 打包成功
5. 桌面窗口能启动

## 7. 风险登记

| 风险 | 影响 | 缓解 |
|---|---|---|
| `quickjs-kt` alpha API 变更 | 中 | 锁版本，升级前全量测试 |
| `quickjs-kt` 作者停止维护 | 高 | fork 自维；原生库已随包，可控 |
| VLCJ 51MB 体积 | 低 | 精简插件集；`.gitignore` + 重建脚本 |
| `PlaybackRepository` 改造引入回归 | **高** | 分段改造，每段跑全量测试 |
| Migration 改动丢用户数据 | **高** | 桌面用新库；Android 保持原 schema + 逐版本验证 |
| macOS 未实测（本机仅 Windows） | 中 | 依赖 quickjs-kt 与 VLCJ 的官方 macOS 二进制；CI 或借机验证 |

## 8. 待确认事项

1. **macOS 验证方式**：本机是 Windows，macOS 只能靠 CI 或用户实机验证
2. **`quickjs-kt` 是否接受 alpha 依赖**：若不可接受，回退 GraalJS（已验证可用，体积 40MB）
3. **UI 三档断点的具体数值**：600/1000dp 是初值，需真机/真窗口调优
