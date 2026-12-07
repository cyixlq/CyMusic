# 阶段 9 第三批：桌面补齐 实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**目标：** 把桌面端补齐到与 Android 等价：悬浮歌词响应设置、本地音乐扫描、下载可用且分 Std/Pro 渠道、播放改为懒解析、媒体缓存接本地代理、封面取色可用、快照写盘收紧、窗口图标；顺带修 Android 两处小问题（本地歌下载按钮、大屏播放页按钮位置）。

**架构：** 全部落在 `:desktop`（宿主与播放链路）+ 少量 `:shared`（播放编排、播放页）。核心是把「入队即解析」改成「播放时才解析」：`VlcPlayerEngine` 接受一个 `resolveUrl` 回调，解析在独立单线程执行器里跑，期间缓冲 seek / 播放意图。

**技术栈：** VLCJ 4.12.1 + libVLC 3.0.24、jaudiotagger（LGPL）、`com.sun.net.httpserver.HttpServer`（JDK 内置缓存代理）、coil3 + kmpalette

**Spec:** `docs/superpowers/specs/2026-12-04-phase9-refinement-design.md`（§5.4–§5.12、§4.9、§7）

## Global Constraints

- Windows 环境，命令一律 `./gradlew.bat`（Git Bash）；JDK 17+：
  `export JAVA_HOME="C:/Program Files/Android/Android Studio Rabbit/jbr"`
- 每个 Task 结束都要：`:app:testProDebugUnitTest` + `:app:testStdDebugUnitTest` +
  `:shared:desktopTest` + `:desktop:desktopTest` 全绿；UI 改动再加 `:app:verifyRoborazziProDebug`
- 截图基线随代码提交；基线变化必须在提交信息里说明原因
- 新依赖进 `gradle/libs.versions.toml`，不内联版本号；首次引入**不能**加 `--offline`
- 文案/图标一律 `stringResource(Res.string.x)` / `painterResource(Res.drawable.x)`；
  资源访问器是 `Res` 的扩展属性，**必须按名 import**
- 新文案只加在 `shared/src/commonMain/composeResources/values/strings.xml`；
  格式化只认 `%1$s`/`%1$d`，**不认 `%%`**
- 中文注释与周围一致；包名 `top.cyixlq.cymusic`
- **绝不把空地址交给 libVLC**（它会把当前工作目录当媒体播放，见 `VlcPlayerEngine.playCurrent`）
- 不绕过第三方服务端访问控制；桌面端不得引入 `procwork` 之类的规避手段

## Review Focus

第三批最容易被忽略、出错代价最高的六处：

1. **懒解析把播放意图弄丢**：`pause()` 在解析完成前到达、`seekTo` 在 `prepare` 之前到达，
   VLC 都会直接丢弃。Task 4 必须用测试锁住「解析期间 pause → 解析完成后不自动播」与
   「解析期间 seek → prepare 后落在目标位置」。
2. **解析完成时用户已切歌**：结果回来时必须校验 `items[current] === 发起解析的那个条目`，
   否则用户点了第 5 首，第 1 首的地址晚到会把它顶掉。
3. **缓存代理破坏 Range**：VLC 拖进度条发 `Range`，代理不返回 `206` + `Content-Range`
   会让拖动失效或整首重拉。Task 6 必须有 Range 用例。
4. **淘汰把正在播的歌删了**：`protectCurrent(key)` 必须在每次切歌时更新，且淘汰在选择
   受害者之前就要排除它。Task 6 要有「当前播放键不被淘汰」的用例。
5. **渠道常量串味**：同一次 Gradle 调用里 `packageMsi` 跑两次会共用编译产物。
   Task 5 必须用「源码生成 + 两个独立进程」实现，并在 Std 包里用 strings/javap 实际验证常量。
6. **桌面歌词的 px/dp 单位**：`DesktopLyricBounds` 是 px，`WindowState` 是 dp。
   125%/150% 缩放下混用会整体偏移。Task 1 必须在 125% 缩放下验算。

---

## 文件结构

**新增**

| 文件 | 职责 |
|---|---|
| `desktop/.../localmusic/DesktopLocalMusicPlatform.kt` | `LocalMusicPlatform` 桌面实现（jaudiotagger） |
| `desktop/.../localmusic/JaudioTaggerMetadataReader.kt` | 标签 → `Song` 的纯函数 + 封面落盘 |
| `desktop/.../cache/DesktopMediaCache.kt` | 本地 HTTP 缓存代理 + 整首 LRU |
| `desktop/.../cache/MediaCacheKey.kt` | 缓存键与磁盘路径/hash 的纯函数 |
| `desktop/.../DesktopChannel.kt`（**生成**） | 渠道常量 `DOWNLOADS_ENABLED` |
| `scripts/package-desktop.ps1` | 两次独立构建 + 重命名产物 |
| `shared/.../ui/ImageBitmapConvert.kt`（expect/actual） | coil `Image` → `ImageBitmap` |

**修改**

| 文件 | 改动 |
|---|---|
| `desktop/.../ui/DesktopLyricWindow.kt` | 按屏幕/密度换算尺寸与位置，订阅设置即时生效 |
| `desktop/.../ui/DesktopSettingsPlatform.kt` | 歌词预览、缓存四项接通 |
| `desktop/.../data/settings/DesktopLyricPreview.kt`（新增） | 预览背景状态流（供窗口订阅） |
| `desktop/.../playback/VlcPlayerEngine.kt` | `resolveUrl` 回调 + 异步解析 + pendingSeek/pendingPlay |
| `desktop/.../playback/DesktopPlaybackHost.kt` | 删 `resolvePlayUri` 阻塞与 `playGate`，接恢复 |
| `desktop/.../download/DesktopDownloader.kt` | 解析前确保引擎已启动 |
| `desktop/.../Main.kt` | 注入 localmusic / 缓存 / 图标 / 渠道开关 |
| `desktop/build.gradle.kts` | channel 源码生成任务、jaudiotagger 依赖 |
| `gradle/libs.versions.toml` | jaudiotagger 版本与坐标 |
| `shared/.../ui/PlayerPlatform.kt` | `AlbumArt` 改走 coil `Image` → `ImageBitmap` |
| `shared/.../playback/PlaybackCoordinator.kt` | 快照写盘收紧（§5.11） |
| `shared/.../ui/player/PlayerScreen.kt` | 本地歌隐藏下载、大屏按钮位置（§5.8/§5.9） |
| `NOTICE` | 增补 jaudiotagger（LGPL）与 VLC 之外的第三方声明 |

---

### Task 1: 桌面悬浮歌词响应设置（§5.4）

**目标：** 设置页拖动宽度 / 字号 / X / Y，悬浮歌词即时变化；125% 缩放下位置与宽度准确。

**现状：** `style.widthPercent.dp` 被当作宽度、`xPercent`/`yPercent` 未使用、
`rememberWindowState` 只取初始值。

- [ ] 新建 `DesktopLyricPreview`（桌面侧）：`MutableStateFlow<Boolean>`，
      `enter()` / `exit()` / `flash()`（`flash` 起协程 500ms 后置 false）。
- [ ] `DesktopLyricWindow` 用 `WindowState` 而不是 `rememberWindowState` 的初值：
      ```kotlin
      val windowState = rememberWindowState(width = 400.dp, height = 64.dp)
      val screen = rememberPrimaryScreenPx()   // 监听显示器/缩放变更
      val density = LocalDensity.current
      LaunchedEffect(style, screen, density) {
          val widthPx = DesktopLyricBounds.widthPx(style.widthPercent, screen.width)
          val heightPx = DesktopLyricBounds.lyricHeightPx(style.fontSizeSp, scaledDensity) + padding
          windowState.width  = (widthPx / density.density).dp
          windowState.height = (heightPx / density.density).dp
          windowState.position = WindowPosition(
              (DesktopLyricBounds.xPx(style.xPercent, screen.width, widthPx) / density.density).dp,
              (DesktopLyricBounds.yPx(style.yPercent, screen.height, heightPx) / density.density).dp,
          )
      }
      ```
      > `WindowPosition(x, y)` 是绝对坐标（dp）。`rememberWindowState` 的
      > `WindowPosition(Alignment.BottomCenter)` 只用于初始值，之后必须用绝对坐标，
      > 否则对齐方式会覆盖我们算出的位置。
- [ ] `rememberPrimaryScreenPx()`：`GraphicsEnvironment.getLocalGraphicsEnvironment()
      .defaultScreenDevice.defaultConfiguration.bounds`（px），并注册
      `GraphicsEnvironment.isHeadless` 防护；显示器变更通过轮询（每秒一次）足够，
      不做 AWT 事件监听（事件监听在 headless / 多线程下易漏）。
- [ ] `DesktopSettingsPlatform.applyLyricStyle → DesktopLyricSettings.setStyle`；
      `enterLyricPreview / exitLyricPreview / flashLyricPreviewBackground` 改调
      `DesktopLyricPreview`。
- [ ] `DesktopLyricContent` 背景读 `DesktopLyricPreview` 状态：true 时用不透明深色，
      false 时 `Color.Black.copy(alpha=0.35f)`。
- [ ] 测试：`desktop/src/desktopTest/.../LyricWindowPlacementTest.kt` —— 纯函数测
      「style + 屏幕 + density → dp 尺寸/位置」，覆盖 100%/125%/150% 与
      宽 10%/100%、X/Y 0%/100%，断言与 `DesktopLyricBounds` 的 px 结果一致。

**验收：** 设置页拖滑块，歌词窗口尺寸与位置即时变化；退出设置页背景恢复透明。

---

### Task 2: 桌面本地音乐扫描（§5.5）

- [ ] `gradle/libs.versions.toml` 增 `jaudiotagger = "3.0.1"` 与
      `jaudiotagger = { module = "net.jthink:jaudiotagger", version.ref = "jaudiotagger" }`；
      `desktop` 的 `desktopMain` 依赖加它。
- [ ] `JaudioTaggerMetadataReader`：`AudioFileIO.read(file)` → `AudioHeader` + `Tag`。
      标题 / 歌手 / 专辑 / 时长（秒→毫秒）；内嵌封面取 `Artwork` 第一张，
      写 `~/.cymusic/covers/<sha1(路径)>.img`，返回 `file://` URI。
      任何一项读不出（抛异常、空值）→ 回退文件名（不带扩展名）与 0。
- [ ] `DesktopLocalMusicPlatform`：
  - `hasReadPermission() = true`
  - `rememberPermissionRequester` → 直接回调 true
  - `scan()`：`File(home, "Music")` + `File(home, "Downloads")` 递归，
    扩展名 `mp3/flac/m4a/ogg/wav/ape`（忽略大小写），去重（绝对路径 → id 用
    `sha1(absolutePath)` 的前 16 位），返回 `Song(platform = LOCAL, localUri = file.toURI())`
  - `deleteFromDevice(song, deleteFile)`：`deleteFile` 时删文件（不存在视为成功），
    返回是否删掉文件。
- [ ] `Main.kt` 注入 `LocalLocalMusicPlatform`。
- [ ] 测试：`DesktopLocalMusicScanTest` —— 在临时目录建空文件（`File.createTempFile`
      带扩展名），断言扫描只收音频扩展名、id 稳定（同一路径两次扫描相同）、
      读不出标签时回退文件名。**不依赖真实音频文件**（jaudiotagger 对空文件会抛，
      正好覆盖回退分支）。

**验收：** 点「扫描歌曲」，列表出现文件；可播放（VLC 直读 `file://`）；可删除。

---

### Task 3: 桌面下载可用（§5.6 前半）

根因：`source.start()` 从未被 `DesktopDownloader` 调用。

- [ ] `DesktopDownloader.download()` 在 `engine.resolve(...)` 之前先
      `if (!engine.start()) return store.fail(...)`。`start()` 幂等（已启动直接返回 true），
      不会重复初始化。
- [ ] 失败文案区分「引擎未就绪」与「解析失败」，便于用户区分。
- [ ] 测试：`DesktopDownloaderTest` —— 假 `SourceEngine`（做不到就抽一个
      `PlayUrlResolver` 接口并让 `SourceEngine` 实现它，测试注入假实现），
      断言：`start()` 被调用一次、`resolve` 失败时写下失败状态、成功时写 RUNNING。

**验收：** Pro 包下载一首歌进度 0→100，文件落在 `~/Music/CyMusic`。

---

### Task 4: 桌面懒解析（§5.7）——本批最核心

- [ ] `VlcPlayerEngine` 构造加 `resolveUrl: ((PlayerEngine.Item) -> String)? = null`。
- [ ] **只有 `cymusic://` 需要解析**：`PlaybackCoordinator.buildItem` 已经把本地歌的
      `localUri`（`file://` 或绝对路径）直接写进 `item.uri`，这些条目必须原样交给
      libVLC。解析分支的判据是 `item.uri.startsWith("cymusic://")`，**不是**「空或非空」——
      把 `file://` 也送去解析会把本地歌解析成空地址，表现为「本地歌全放不出来」。
- [ ] `playCurrent` 重写为两段：
  ```kotlin
  private fun playCurrent(playWhenReady: Boolean, autoAdvanceOnBlank: Boolean = true) {
      // 1. 取当前项；空 uri 且没有 resolveUrl → 走现有的空地址分支
      // 2. 有 resolveUrl 且 item.uri 是 cymusic:// 或空 → 异步解析
      resolveSeq += 1
      val mySeq = resolveSeq
      pendingPlayIntent = playWhenReady
      pendingSeekMs = null
      post { listener?.onTrackChanged(current) }
      emitSnapshot()                       // 状态先到「加载中」
      resolverExecutor.execute {
          val url = runCatching { resolveUrl(item) }.getOrNull().orEmpty()
          callbackExecutor.execute {
              synchronized(this) {
                  if (mySeq != resolveSeq) return@execute     // 用户已切歌
                  if (items.getOrNull(current) !== item) return@execute
              }
              if (url.isBlank()) { 走空地址分支（不 prepare、按 autoAdvanceOnBlank 决定是否前进）; return }
              applyPrepared(url)
          }
      }
  }
  ```
- [ ] `seekTo`：解析未完成时只记 `pendingSeekMs`，不调 `player.setTime`。
- [ ] `pause()`：解析未完成时只置 `pendingPlay = false`。
- [ ] `applyPrepared(url)`：`prepare(url)` → 若 `pendingSeekMs != null` 则 `setTime` →
      最后按 `pendingPlay` 决定 play/pause。
- [ ] `DesktopPlaybackHost`：删除 `resolvePlayUri`、`playGate`；
      `PlaybackCoordinator(...)` **不再传 `playUri`**（用默认的 `cymusic://` 协议）；
      `playSongs` / `addSongs` / `playNext`
      不再 `scope.launch(ioDispatcher)`，直接调用协调层。
      **`resolveUrl` 的实现**放在宿主里：从 `item.extras` 取平台/ID/音质 →
      `playUrlSource.resolve(...)`；失败时 `coordinator.reportError(...)` 并返回空串。
- [ ] 初始化末尾：`coordinator.restoreFromSnapshot()` + `coordinator.syncFromEngine()`。
- [ ] 测试（`VlcPlayerEngineTest` 扩展，不依赖 libVLC 的部分用假 resolver）：
      1. 解析完成前 `pause()` → 完成后不 `play()`
      2. 解析期间 `seekTo(30_000)` → `prepare` 后 `setTime(30_000)` 被调用
      3. 解析结果晚到时用户已切到另一首 → 旧结果被丢弃（`prepare` 只被调用一次，且是新的）
      4. 解析返回空串 → 不进 libVLC、按 `autoAdvanceOnBlank` 决定是否前进
      > 用一个可记录调用的假播放器替身（现有 `RecordingEngine` 模式）而不是真 libVLC。

**验收：** 100 首点「全部播放」1 秒内起播第一首；切到第 50 首才发起解析；
重启后队列与进度恢复、只解析恢复用的那一首。

---

### Task 5: Std/Pro 渠道与打包（§5.6 后半）

- [ ] `desktop/build.gradle.kts`：
  ```kotlin
  val channel = providers.gradleProperty("channel").getOrElse("pro")
  val generateChannelSource = tasks.register("generateChannelSource") { … }
  // 写 build/generated/channel/DesktopChannel.kt:
  //   object DesktopChannel { const val DOWNLOADS_ENABLED = <channel == "pro"> ; const val NAME = "<channel>" }
  kotlin.sourceSets["desktopMain"].kotlin.srcDir(generateChannelSource.map { it.outputs.files })
  tasks.named("compileKotlinDesktop") { dependsOn(generateChannelSource) }
  ```
- [ ] `Main.kt`：`downloadsEnabled = DesktopChannel.DOWNLOADS_ENABLED`；
      Std 下不注入 `LocalDownloadPlatform`（保持 `NoopDownloadPlatform`）。
- [ ] `nativeDistributions` 的 `packageName = "CyMusic-${channel.capitalize()}"`。
- [ ] `scripts/package-desktop.ps1`：顺序执行两次
      `./gradlew.bat :desktop:packageMsi -Pchannel=std`、`... -Pchannel=pro`，
      各自独立进程；产物改名为 `CyMusic-Std-2.0.0.msi` / `CyMusic-Pro-2.0.0.msi`。
      失败即中止，不静默跳过。
- [ ] 验证（本机无 WiX 时**记录为未验证**，不得声称通过）：
      `javap -c -p` 或 `strings` 检查 Std 包里 `DOWNLOADS_ENABLED` 为 false。

**验收：** 两次构建产出两个包；Pro 有下载入口，Std 没有。

> 已知限制：本机 JBR 缺 `jpackage`、WiX 下载证书失败，打包结果无法在本机验证。
> Task 必须报告实际跑到了哪一步，不能把「脚本写好了」当成「打包验证通过」。

---

### Task 6: 桌面媒体缓存代理（§5.7.1）

- [ ] `MediaCacheKey`：`Platform:ID:Quality` → 文件名 `sha1(key)`；纯函数，可测。
- [ ] `DesktopMediaCache`（`Closeable`）：
  - `HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)`
  - 路由 `/media/<hash>`，按 hash 查内部 `ConcurrentHashMap<key, Entry(cdnUrl, size, lastUsed)>`
  - **Range**：命中缓存且带 `Range` → 读文件对应区间 → `206` + `Content-Range` +
    `Accept-Ranges: bytes`；未命中 → 边下载边写盘；不支持 Range 的上游回退整首返回 `200`
  - `protectCurrent(key)`；`evictIfNeeded()` 按 `lastUsed` 升序整首删除、跳过当前键
  - `sizeBytes()`；`clear()`；`applyLimit(bytes)`
  - 端口占用 → 记录日志、`baseUrl = null`，调用方退化为直链（播放不受影响）
- [ ] `DesktopSettingsPlatform` 接通 `cacheSizeBytes` / `clearCache` / `applyCacheLimit` /
      `cacheEnabled`（读共享 `SettingsStore`）。
- [ ] `DesktopPlaybackHost`：懒解析成功后，若缓存开启则把 URL 改写成
      `http://127.0.0.1:<port>/media/<hash>` 并登记映射；切歌观察者里调 `protectCurrent`。
- [ ] `Main.kt` 启动代理、`onExit` 关闭。
- [ ] 测试：`DesktopMediaCacheTest`
      1. 首次请求 `200` + 完整字节，二次请求命中（上游只被调用一次）
      2. `Range: bytes=10-19` → `206` + `Content-Range: bytes 10-19/N` + 10 字节
      3. 上限 2 首、请求 3 首 → 最旧的被删、当前键保留
      4. `clear()` 后占用 0

**验收：** 同一首播两遍第二遍命中；设置页显示非 0；清空归 0；调低上限立即淘汰。

---

### Task 7: 桌面取色（§5.10）

- [ ] `shared` 新增 `expect fun coil3.Image.toImageBitmapOrNull(): ImageBitmap?`；
      `androidMain` 用 `toBitmap().asImageBitmap()`，`desktopMain` 用
      `toBitmap().asComposeImageBitmap()`（`coil3.toBitmap`）。
- [ ] `AlbumArt`：`AsyncImagePainter.State.Success` 时取 `result.image` →
      `toImageBitmapOrNull()` → `rememberPaletteState<ImageBitmap>().generate(bitmap)`。
      保留现有「一个 effect 内 reset → generate」的结构（阶段 8 修过的竞态），
      只把 `generate(painter)` 换成 `generate(bitmap)`。
- [ ] 失败只 `CLog.w`，不阻塞封面。
- [ ] 测试：现有 `albumArt_default_placeholder` 基线不变；新增一条断言
      「`toImageBitmapOrNull` 在桌面端对已解码图片返回非 null」（用 `getResource` 读一张小图）。

**验收：** 桌面播放页背景色随封面变化（真机目视）。

---

### Task 8: 快照写盘收紧（§5.11）

- [ ] 删 `SNAPSHOT_SAVE_INTERVAL_MS`、`isWithinSaveInterval()`、`lastSnapshotSavedAt`。
- [ ] `persistSnapshot` 去掉防抖分支；保留版本号（异步写盘排序仍需要）。
- [ ] `seekTo` 不再调 `persistSnapshot()`（位置变化不再触发写盘）。
- [ ] 文档注明三个写盘点：切歌（`onTrackChanged`）、播放→暂停转折（`applySnapshot`）、
      退出（`persistNow()`）。
- [ ] 测试：`PlaybackCoordinatorTest` 新增
      1. 连续 `seekTo` 10 次 → 落盘 0 次
      2. 切歌 → 落盘 1 次
      3. 播放→暂停 → 落盘 1 次
      4. 暂停→播放 → 落盘 1 次
      5. `persistNow()` → 落盘 1 次

**验收：** 拖动进度条不再产生写盘；切歌与暂停仍能恢复。

---

### Task 9: Android 两处小修（§5.8 / §5.9）

- [ ] §5.8：`PlayerScreen` 的两处下载按钮都加 `currentSong?.isLocalFile != true` 条件
      （竖排 `TopAppBar` actions 与横排 `TransparentTopBar`）。
- [ ] §5.9：横排布局把「加入歌单」「评论」从 `TransparentTopBar` 移到
      `ExpandedPlaybackControls` 的进度条上方左右两端；`TransparentTopBar` 只留返回 + 下载。
- [ ] 测试：新增 `PlayerScreenLocalSongTest`（Robolectric 语义断言：本地歌不出现
      `contentDescription == download`）；按钮位置靠截图基线 + 目视。
- [ ] 跑 `:app:verifyRoborazziProDebug`，基线变化逐张确认是预期改动。

**验收：** 播放本地歌无下载按钮；大屏播放页「加入歌单/评论」在进度条上方两侧。

---

### Task 10: 桌面窗口图标（§5.12）

- [ ] `Main.kt`：`Window(icon = painterResource(Res.drawable.ic_app_logo))`。
- [ ] 不实现自绘标题栏（spec 明确记录可行性即可）。

**验收：** 任务栏/窗口图标与 Android 应用图标一致。

---

### Task 11: 文档与 NOTICE

- [ ] `NOTICE` 增补 jaudiotagger（LGPL-2.1）声明。
- [ ] `AGENTS.md` 新增「桌面播放链路」小节：懒解析、缓存代理、渠道构建、扫描目录、
      libVLC 空地址禁忌。
- [ ] spec §5.4–§5.12 各补「完成情况」，记录实际与设计的偏差。

---

## 自检记录

- [ ] 每个 Task 的验证命令都实际跑过，输出贴在报告里
- [ ] 未验证项（打包、真机目视）明确标注，不含糊
- [ ] 全批结束后：四套件全绿 + `:app:assembleRelease` 通过 + 基线比对
