# CyMusic 阶段 9：资源统一 / 三栏布局 / 桌面补齐 设计

- 日期：2026-12-04
- 状态：待评审
- 前置：阶段 8（桌面 UX 打磨）已完成；账本见 `.superpowers/sdd/2026-12-03-phase6-ui-sharing/progress.md`

## 1. 意图与为什么

阶段 6–8 把 UI 与数据层做到了三端共享，但留下了几处「当时能跑、现在难维护」的结构：

- 文案/图标仍在 `:app` 与 `:shared` 各存一份（251 条 strings、39 个 drawable 逐字节相同），
  中间还夹着一层 `StringTable` / `IconTable` 运行时映射，命中失败只在运行期炸。
- 大屏布局用 `SupportingPaneSceneStrategy`，语义是「主内容 + 辅助」，不是需求要的
  「列表 / 内容 / 详情」三栏；未选中时也不留占位。
- 迷你播放卡片挂在每个页面里，桌面另有一套自绘的 `DesktopPlayerBar`（无玻璃、无环形进度），
  两端观感与代码都不一致。
- 桌面端多个功能只完成了一半：下载引擎从未启动（进度恒 0）、本地扫描未实现、
  悬浮歌词不响应设置、点「全部播放」同步解析所有地址导致卡顿、播放页取色未生效。

本轮目标是**收口**：把资源合成一份、把布局收敛到官方推荐的 SceneStrategy 路线、
把播放卡片做成真正的全局组件，并补齐桌面端的功能缺口。

## 2. 目标与非目标

### 目标

1. `:app` 的字符串/图标资源与 `:shared` 合并为单一来源，UI 代码直接使用 `Res.string.*` / `Res.drawable.*`
2. 大屏默认三栏：导航区 / 内容页 / 详情页；第三栏无内容时显示占位
3. 全局迷你播放卡片（两端同一份）：液态玻璃、环形进度、不覆盖导航区；大屏元素更丰富
4. 桌面：悬浮歌词按设置实时响应；本地音乐扫描可用；下载进度可用；播放懒解析；播放页取色生效
5. 桌面：媒体缓存可用（设置页的占用/上限/清空不再是空壳）
6. 桌面端 Std / Pro 两个渠道包，Pro 才有下载能力
7. Android：播放页本地歌不再显示下载入口
8. 提示系统统一为 Sonner：ViewModel 不再弹 Toast，两端同一份实现

### 非目标

- **不做**桌面自绘标题栏（窗口图标本期做，标题栏美化仅记录可行性）
- **不做** macOS 实机验证（本机只有 Windows，沿用既有风险登记）
- **不做**任务栏下载进度（阶段 8 已明确暂缓）
- **不做**播放页队列的辅助窗格（播放页整页展示是有意为之）
- **不做**点赞能力（应用没有这个业务概念）；卡片上的「收藏」改为「添加到歌单」
- **不做**本地扫描目录的配置化（本期固定 `~/Music` + `~/Downloads`，后续升级）

### 反目标（做到这些算失败）

- Android 现有 427 个测试出现回归，或 Roborazzi 基线在**非预期**的地方变化
- 三栏布局在手机上退化成「一栏半」或出现空白带
- 全局卡片在某个页面重复渲染成两个
- 资源统一后出现「编译通过、运行期 `MissingResourceException` / 显示成 key 名」

## 3. 约束

| 约束 | 来源 |
|---|---|
| 自适应必须走 Navigation 3 `SceneStrategy`，不用 `ListDetailPaneScaffold` | `.claude/skills/jetpack-compose/adaptive/SKILL.md` |
| 详情页在双窗格下不显示返回箭头 | 同上 |
| 每次改 UI 后跑 Roborazzi 基线，变化需说明原因 | `AGENTS.md` |
| 发布包只保留 `arm64-v8a`；release 需 R8 + `verifyReleasePlugin` | `AGENTS.md` |
| 新依赖进 `gradle/libs.versions.toml`，不内联版本号 | `AGENTS.md` |
| 首次引入新依赖不能加 `--offline` | `AGENTS.md` |
| Compose 依赖一律显式坐标（`libs.compose.multiplatform.*`），不用 `compose.material3` DSL | `AGENTS.md` |

## 4. 方案与取舍（已由用户拍板）

### 4.1 资源统一

| 方案 | 取舍 | 结论 |
|---|---|---|
| **A. 先探针 KMP 资源开关**：`:shared` 开 `androidResources.enable = true`，验证 `:app` 能否直接用 `Res` | 半天探针成本；成立则删除两份副本，不成立再退回结构改造 | **选中** |
| B. 把 `:app` 改成 KMP application 模块 | 一定可行，但 Gradle 结构、Roborazzi、签名、flavor 全部重接，回归面最大 | 备选（A 失败时） |
| C. 保留 `UiStrings` 间接层，只搬资源文件 | 资源单一来源达成，「过度设计」仍在 | 否决 |

### 4.2 桌面渠道

| 方案 | 取舍 | 结论 |
|---|---|---|
| **A. 两次打包，两个安装包**（`packageStd` / `packagePro`），能力在编译期写死 | 与 Android 渠道语义一致 | **选中** |
| B. 单包 + 设置里切换 | 打包最简，语义不一致 | 否决 |
| C. 拆 `desktopStd` / `desktopPro` 两个模块 | 隔离彻底，维护成本最高 | 否决 |

### 4.3 桌面本地音乐扫描范围

固定扫 `~/Music` 与 `~/Downloads`（递归）。不做目录选择器——零交互，点扫描就有结果。

> **已知局限，后续需扩展**：用户明确记录此项为「先这样做，之后要升级」。
> 升级方向（本期不做，仅登记）：可配置扫描目录、目录选择器、多目录记忆、
> 以及可选的目录变更监听。实现时把扫描根目录做成一个**显式常量列表**而不是散落的字面量，
> 方便后续替换成可配置项。

### 4.4 懒解析（第 6 项）

| 方案 | 取舍 | 结论 |
|---|---|---|
| **C. 把 `cymusic://` 搬进 VLC 引擎**：队列条目保留 `cymusic://`，VLC 真正加载前回调解析器换真实地址 | 与 Android `ResolvingDataSource` 语义完全一致；`PlaybackCoordinator` / `PlayerEngine` 接口零改动；快照恢复自动懒解析。代价：首帧多等解析时间 | **选中** |
| B. 只预解析当前 + 下一首 | 改动最小，点队列靠后的歌仍卡 | 否决 |
| A. 给 `PlayerEngine` 加异步 URI 契约 | 最干净，两端引擎 + 编排层全改 | 否决 |

### 4.5 第三栏的「替换 / 入栈」边界

按**点击发生在哪一层**决定，而不是按路由类型（用户选定「按入口层级划分」）：

| 点击来源 | 行为 |
|---|---|
| **内容页（第一栏，即首页）** 里点出的任意页面 | **替换第三栏**：先清掉栈里所有非 Home 条目，再压入。因此没有返回箭头 |
| **第三栏页面内部** 再点出的任意页面 | **入栈**：保留当前第三栏内容，可返回上一页 |

**为什么不用「路由类型」判定**：搜索页是第三栏内容，用户在搜索结果里点一个歌单，
若因为 `PlaylistDetail` 属于「根级」就把它当成替换，会把搜索页连同查询词一起弹掉，
返回时落到首页、结果全丢。同理在播放页点「加入歌单」，若直接入栈会在
`ListDetailSceneStrategy` 下拼出「空列表窗格 + 一页内容」的两栏怪样子。

因此 `LocalNavController` 提供两个入口，**由调用方声明意图**：

- `openAsDetail(route)`：内容页调用。先 `popUntil { it is Route.Home }`，再压入。
- `openAsChild(route)`：第三栏页面调用。只保证栈里没有整页路由（`Route.Player`），
  然后压入。

调用点改动只有几处（`HomeScreen` 的三个页签回调、搜索页的歌单结果、`SongActionHost`），
每个调用点都在对应 Screen 里，语义一目了然。**不新增 `isRootPane()`**。

播放页是完全独立的整页路由：从播放页打开任何页面，先弹掉 `Player` 再按上面的规则压入，
否则 `NavDisplay` 会把无窗格元数据的 `Player` 当成场景边界，拼出空窗格。

### 4.6 快照写入时机

现状澄清：**不是只在退出保存**。切歌、队列变化、暂停转折都是立即写盘；位置更新走 5 秒防抖
（超窗仍会真写一次），且每次位置回调都递增版本号并打日志。

| 方案 | 取舍 | 结论 |
|---|---|---|
| **A. 只在切歌、暂停、退出三个点写盘** | 去掉防抖与版本号递增；崩溃最多丢一首歌内的进度 | **选中** |
| B. 保留 5 秒防抖，只清理无效递增 | 进度保护更细，仍有周期写盘 | 否决 |
| C. 播放中每 30 秒定时写 | 正是用户指出的浪费 | 否决 |

### 4.7 全局卡片可见性

- 仅在 **播放页** 隐藏；没有歌曲在播时整个卡片不渲染。
- 搜索页**不做全屏**，进第三栏，卡片照常显示。

### 4.7.1 提示系统的宿主

`Toaster` 只做一件事：把一条已解析好的文案交给 Sonner。它必须是 **UI 层**的
CompositionLocal，而不是 ViewModel 的构造依赖：

| 方案 | 取舍 | 结论 |
|---|---|---|
| **A. Sonner 挂在 `AppNav` 壳层，`LocalToaster` 由壳提供** | 任何一个页面（含第三栏）都看得到；Android 不再用系统 Toast；桌面天然可用 | **选中** |
| B. 保留 Android `Toast`，只在桌面用 Sonner | 两端观感不一致，且 Android 系统 Toast 在边到边/大屏下位置怪异 | 否决 |
| C. ViewModel 继续持有 `Toaster` | 正是本轮要去掉的职责错位 | 否决 |

### 4.8 桌面本地音乐元数据

| 方案 | 取舍 | 结论 |
|---|---|---|
| **A. 引入 jaudiotagger** | mp3/flac/m4a/ogg/wav 全覆盖，能拿标题/歌手/专辑/时长/内嵌封面。新增 LGPL 依赖，需更新 `NOTICE` | **选中** |
| B. 手写标签解析 | 无新依赖，但要写 ~300 行且覆盖不如库 | 否决 |
| C. libVLC meta 接口 | 封面提取很绕 | 否决 |

## 4.9 执行批次（用户选定）

设计范围较大且含两个新子系统，按**可独立验收**切三批。每批结束都要满足第 7 节的
「构建 + 测试 + 基线」全绿，才进入下一批。

| 批次 | 内容 | 为什么单独成批 |
|---|---|---|
| **第一批：资源统一** | §5.1（KMP 资源开关探针 → 删 app 资源 → 删 `StringTable`/`UiStrings` → 285+85 处调用点 → 动态 key 收敛为资源对象） | 探针结果决定后续所有代码的写法（`stringResource(Res.string.x)` 还是别的）。若探针失败要退回方案 B（`:app` 改 KMP application），那就是另一个量级的重构，不能和别的改动混在一起。 |
| **第二批：布局与提示** | §5.2 三栏、§5.3 全局卡片、§5.7.2 Sonner 提示、§4.5 的 `openAsDetail`/`openAsChild` | 三者都改 `AppNav` 壳层，必须一起改否则壳层结构会反复推倒；且都属于「看得到的东西」，一次目视验收。 |
| **第三批：桌面补齐** | §5.4 歌词、§5.5 扫描、§5.6 下载+渠道、§5.7 懒解析、§5.7.1 缓存、§5.10 取色、§5.11 快照、§5.12 图标、§5.8/§5.9 Android 小修 | 全是桌面宿主与播放链路，互相关联（懒解析要接缓存代理、缓存要接设置页）；Android 两处小修体量小，搭车放这里。 |

**批次之间的顺序不可颠倒**：第一批改的是所有 UI 文件的文案调用形态，第二批和第三批都要新建/改写 UI 文件；反过来做会产生两轮冲突。

## 5. 要做什么

### 5.1 资源单一来源（第 1 项 + 补充 1）

**探针（先做，决定后续路线）**

1. `:shared` 的 `android { androidResources.enable = true }`（AGP 9.5.3 的
   `KotlinMultiplatformAndroidLibraryExtension` 已确认有该属性）。
2. 在 `shared/src/androidMain` 写 `stringResource(Res.string.play_all_songs)`，`assembleDebug` 后
   解包 APK 检查 `.cvr` 资源文件存在且非 0。
3. 探针失败 → 退回方案 B（`:app` 改 KMP application），本轮其余工作不受影响。

**探针通过后的改造**

- **先修字符串格式化差异**：Compose Resources 的格式化只处理 `%1$d` / `%1$s`，
  **不认 `%%` 转义**。`value_percent`（`%1$d%%`）与 `download_status_running`
  在 Android 上现在显示 `50%`，迁到 Compose Resources 后会变成 `50%%`。
  改法：把这两条文案改成单 `%` + 参数拼接的写法，或改为 `%1$d` 后由调用方补 `%`；
  实现者任选，但必须保证两端显示一致，并把这两条加进截图/单测断言。
- 删除 `:app/src/main/res/values/strings.xml` 与 `:app/src/main/res/drawable/`（39 个）。
  **注**：两者内容并非逐字节相同（部分 drawable 的白色写法 `@android:color/white` vs
  `#FFFFFFFF`），但语义等价；Compose Resources 消费的是 shared 那份，删 app 副本不影响渲染。
- **例外集合**留在 `:app`（Android 清单/系统通道读取，Compose Resources 覆盖不到）：
  `app_name`、通知渠道与权限提示（`tip` / `request_permission` / `go_setting_notification` 等）、
  `ic_launcher*`、`themes.xml`、`colors.xml`、`xml/`、`raw/`。这些是平台系统资源，不是 UI 文案。
- 删除中间层：`ui/res/UiStrings.kt` 的 `StringTable` / `IconTable` / `UiStringsProvider` /
  `LocalStringTable` / `LocalIconTable` / `uiString` / `uiIcon`，以及
  `app/AndroidUiStrings.kt`、`shared/src/desktopMain/.../ComposeResourcesStringTable.kt`、测试桩 `TestUiStrings.kt`。
- 285 处 `uiString("x")` → `stringResource(Res.string.x)`；85 处 `uiIcon("x")` → `painterResource(Res.drawable.x)`。
- **动态 key 收敛为返回 `StringResource` / `DrawableResource` 的纯函数**，不再传字符串：
  `HomeTab.titleKey(tab)`、`platformLabel(...)`、`qualityLabel(...)`、`sortLabel(...)`、
  `statusTextOf(task)`、`PlayModeToggleButton` 的图标选择、`LocalStateMessage(iconName)` 等，
  一律改成穷尽 `when` 返回资源对象（新增枚举值时编译即失败）。
- `Toaster.showResource(name: String)` 改为 `showResource(res: StringResource, vararg args: Any)`。
  `StringResource` 是普通数据对象，ViewModel 可以持有；平台侧用 Compose Resources 的
  挂起 `getString(res, *args)` 解析（Android 在应用协程里、桌面同理）。
- 删除探针文件 `ui/probe/ResProbe.kt`。

**验收**：`assembleDebug` 后 APK 内 `.cvr` 数量 > 0；Android 真机/桌面启动后逐页浏览无异常；
`grep -rn "uiString\|uiIcon"` 在 `shared/src` 归零。

**探针实测结果（2026-12-04，批次 1 Task 1，commit `c022cd6`）**

| 门 | 基线 | 实测 | 判定 |
|---|---|---|---|
| APK 内 `.cvr` 数量 | 0 | **1**（`assets/composeResources/top.cyixlq.cymusic.resources/values/strings.commonMain.cvr`，13139 字节）；std / pro / release 三个产物一致 | PASS |
| Robolectric 能否读 `.cvr` | 未知 | **PASS**：`ComposeResourcesProbeTest` 1 test / 0 fail，pro 与 std 两个变体各跑一次 | PASS |

- **没有退回方案 B**：探针通过，`:app` 与 `:shared` 的 Compose Resources 直接可用，
  未把 `:app` 改成 KMP application 模块。
- **`.cvr` 只有 1 个不代表图标缺失**：drawable 在 Android 上是**原样拷贝**的 xml/webp，
  不走 `.cvr`。控制器补验：APK 内 `assets/composeResources/` 共 40 个条目（1 个 `.cvr` + 39 个 drawable）。
- **release 包同样保留**：`isMinifyEnabled` + `isShrinkResources` 下 `.cvr` 仍在（它是 asset 而非
  Android resource，R8 不碰）。
- **反向对照（额外做的，用于排除假通过）**：把 `shared` 的 `play_all` 值临时改成
  `播放全部NEGCTRL`，探针**如期 FAILED**；改回后 **PASS**。证明断言文本确实穿透到了 `:shared` 的 `.cvr`。
- **`.cvr` 格式**：Base64 编码的 `key|value` 行（`string|about_audio_title|6Z+z6aKR5p2l5rqQ` …），
  解码后 `play_all` = `播放全部`。

**验收实测（批次 1 收尾时）**

- `grep -rn "uiString\|uiIcon" shared/src` 归零（`StringTable` / `IconTable` / `UiStringsProvider` /
  `LocalStringTable` / `LocalIconTable` 同样归零）。
- `:app/src/main/res/values/strings.xml` 从 251 条缩到 12 条（值逐字节不变），
  `app/src/main/res/drawable/` 39 个全删；`R.drawable` 在 `:app` 零引用，13 处 `R.string.*`
  全部命中保留的 12 条。
- 测试：app 430 / shared 212 / desktop 28 全绿；Roborazzi PNG 基线零改动。

### 5.2 三栏布局（第 2 项）

**替换 SceneStrategy**

- `AppNav` 的 `SupportingPaneSceneStrategy` → `ListDetailSceneStrategy`。
- `Route.Home` 元数据：`ListDetailSceneStrategy.listPane(detailPlaceholder = { DetailPlaceholder() })`。
- 根级路由元数据：`ListDetailSceneStrategy.detailPane()`；子级路由同样 `detailPane()`
  （`ListDetailSceneStrategy` 只展示该角色栈顶的一条，天然支持第三栏内入栈）。
- 第三栏占位：居中图标 + 「从左侧选择一个歌单」文案（走 `Res`）。

**替换 vs 入栈的实现**

`LocalNavController` 增加一个入口 `openInThirdPane(route)`：压入前若 `backStack` 中存在
非 `Home` 条目，先全部弹出；子级页面用普通 `add`。根级/子级的判定集中在一个穷尽 `when`
（`Route.isRootPane()`），新增路由不表态即编译失败。

**导航区显隐**

- 只有 `Route.Player` 全屏，其余路由都在三栏壳里。
- **窄屏（单栏）与宽屏（多栏）用同一套规则**：栈里有 `Home` 且栈顶不是 `Player` 就显示导航区。
  这是对现状的**有意改变**——现在窄屏下设置/关于/本地音乐会隐藏底部导航，改后它们仍是
  首页的一部分（只是被压在栈顶），导航区常驻，用户任何时候都能切页签。
  产品上这是「三栏结构对手机也成立」的一致化，不是回归。
- `HomeTopBar` 仍在壳层横跨内容区。

**搜索页**

- `Route.Search` 改为第三栏内容，不再整页覆盖；搜索框留在页面内部（顶栏不变）。
- 搜索结果里点歌单走 `openAsChild`，搜索页与其查询词保留在第三栏里，返回即回到结果列表。
- 手机单栏时 `ListDetailSceneStrategy` 不生效（`paneCount <= 1` 时该策略返回 null），
  走普通单页导航，行为与现在一致。

**验收**：Roborazzi 四形态基线更新并逐个目视确认；手机 360dp 仍为单栏 + 底部导航。

**完成情况（2026-12-05，第二批 Task 2/3/5）**

实际实现与上面的草案有三处不同：

| 草案 | 实际 | 为什么 |
|---|---|---|
| 只靠 `listPane(detailPlaceholder = …)` 显示空态 | **两层**：宽屏时栈里常驻 `Route.DetailPlaceholder` 哨兵，`detailPlaceholder` 只作兜底 | 计划曾断言「兜底在宽屏下不可达」，实测（adaptive 1.3.0，1280dp，栈只有 `[Home]`）**兜底确实会渲染**——策略对 Primary 也分了分区，`paneCount == 2`，`calculateScene` 不返回 null。哨兵仍保留：兜底依赖 `paneCount` 的算法（实现细节，不保证跨版本）、返回语义需要栈里有条目、`openAsDetail` 的「清空到 Home」约定需要哨兵这个概念存在。代价是宽屏下按一次返回会先弹掉哨兵（界面无可见变化，兜底立刻补位）。 |
| `openInThirdPane(route)` 单一入口 + `Route.isRootPane()` 穷尽 `when` | 两个入口 `openAsDetail(route)` / `openAsChild(route)`，**由调用方声明**，`isRootPane()` 未实现 | 语义取决于点击发生在哪一层，路由类型表达不了（§4.5 已修正方向，这里是落地形态）。 |
| 返回行为用策略默认值 | `BackNavigationBehavior.PopUntilContentChange` | 默认的 `PopUntilScaffoldValueChange` 在 `[Home, Search]` 与 `[Home, Search, X]` 上窗格值相同，一次返回连弹两条，搜索页与查询词一起丢。 |

- `shouldHandleSinglePaneLayout` 保持默认 `false`：窄屏仍由 `NavDisplay` 回退到单页场景。
- 哨兵由 `maintainDetailSentinel(backStack, isWide)` 维护，**只在宽度变化时**跑
  （`LaunchedEffect(isWide)`）。窄屏删**全部**哨兵——宽屏下压入详情后哨兵会被埋进栈中间，
  只弹栈顶那一个会让用户从详情返回时落到一整页空白上。`openAsDetail` 之后不补哨兵
  （壳层与栈变化同时补会形成退不出去的循环）。
- 导航区可见性为 `backStack.any { it is Route.Home } && backStack.lastOrNull() !is Route.Player`，
  即「栈里还有首页」而不是「栈顶是首页」；页签高亮取栈里那份 `Home`。
  `HomeTopBar` 与导航区都在 `AppNav` 层，横跨列表 + 详情两个窗格。
- 返回箭头：`PaneMode.kt` 的 `isDetailPane()` 读 `LocalListDetailSceneScope` 的
  `targetState.primary/secondary` 是否同时 Expanded，无 scene 作用域时返回 `false`。
  `AppToolBar` 系页面写 `showBackButton = !isDetailPane()`，手写工具栏的 `LocalMusicScreen` /
  `SearchScreen` 用 `if (!isDetailPane())` 包住按钮；Task 5 落地后共 9 个页面各 1 处
  （`BoardDetailScreen`、`LocalMusicScreen`、`MyPlaylistDetailScreen`、`PlaylistDetailScreen`、
  `SearchScreen`、`AboutScreen`、`DesktopLyricSettingsScreen`、`SettingsScreen`、
  `SongFilterScreen`）。`AddToPlaylistScreen` / `BatchSongsScreen` / `BatchSwitchScreen`
  用文字按钮（取消 / 关闭），**有意保留**：桌面没有系统返回键，隐藏即无法退出。
- 验收实况：本批的基线变化只有 Task 4 新增的两张 `player_card_*.png`，其余基线零改动
  ——`AppNav` 本身没有截图基线。因此三栏在宽窗口下的实际观感**未目视确认**，
  这是这一节最弱的证据。

### 5.3 全局迷你播放卡片（第 4 项 + 补充 2）

**结构**

- 卡片从 `HomeScreen` / `PlayerScaffold` / `MiniPlayerScaffold` 中移除，上移到 `AppNav` 壳层：
  `Column { HomeTopBar; Box(weight 1) { NavDisplay(layerBackdrop); PlayerCard(底部对齐) } }`。
- 卡片在 `NavigationSuiteScaffold` 的内容区内，**不会覆盖左侧导航条**；手机端位于底部导航之上。
- 卡片可见条件：`currentPlayInfo != null && 栈顶 !is Route.Player`。
- 删除 `DesktopPlayerBar`；`AppCapabilities.hostProvidesPlayerBar` 常量删除
  （两端统一由壳层渲染），页面侧的 `PLAYER_CARD_RESERVED_HEIGHT` 预留改为读壳层提供的
  `LocalGlobalPlayerBar`（无歌播放时为 0dp）。

**外观**

- 保持现有 `PlayerCard` 的液态玻璃实现（`drawBackdrop` + blur/lens/highlight/innerShadow + 玻璃边框 + sheen）。
- 封面环形进度条保留（围绕封面一圈），与 Android 现状一致。

**元素布局（参照图 1，左端曲目信息 + 右端操作组）**

| 断点 | 元素 |
|---|---|
| 紧凑（< 600dp） | 封面(环形进度) · 歌名/歌手 · 播放/暂停 · 队列 |
| 展开（≥ 600dp） | 封面(环形进度) · 歌名/歌手 · **添加到歌单** · **评论** · ‖ · 上一首 · 播放/暂停 · 下一首 · 队列 |

元素顺序照图 1：曲目信息在左，`添加到歌单` 与 `评论` 紧跟在曲目信息之后，
中间留弹性空隙，右侧是 `上一首 / 播放 / 下一首 / 队列` 一组。

- **图片里的「收藏（爱心）」替换为「添加到歌单」按钮**，复用现有 `openAddToPlaylist`。
  **不做**点赞、不做数字计数（应用无此业务概念，计数还需额外请求）。
- 评论按钮打开共享 `CommentSheet`。
- 点击卡片进播放页（现有行为保留）。

**验收**：进入任意非播放页都能看到唯一一个卡片；宽窗口下卡片右缘不与导航条重叠；
Roborazzi 基线更新。

**完成情况（2026-12-05，第二批 Task 4）**

实际结构（`AppNav.kt` 的 `AppNavContent`）：

```
BoxWithConstraints（测窗口宽度，定 compact = maxWidth < 600.dp）
└ NavigationSuiteScaffold
  └ content slot {
      CompositionLocalProvider(LocalGlobalPlayerBar provides playerBarHeight)
      └ Box {
          Column.layerBackdrop(backdrop) { HomeTopBar(if showNavigation); NavDisplay }
          PlayerCard(backdrop, compact)                     // align BottomCenter
          SonnerToasterSurface(padding bottom = playerBarHeight)
        }
    }
```

- **backdrop 的位置**：`rememberLayerBackdrop { drawRect(background); drawContent() }` 挂在包住
  `HomeTopBar` + `NavDisplay` 的那个 `Column` 上。这是卡片上移的核心收益——页面自持的
  backdrop 只能折射自己那一屏，壳层的能折射整个内容区（顶栏 + 三栏）。
  卡片本身仍是原来的 `drawBackdrop`（vibrancy / blur / lens / Highlight / Shadow / InnerShadow /
  玻璃边框 / sheen），未改视觉参数。
- **可见性与底部预留同源**：`showPlayerCard = currentPlayInfo != null && 栈顶 !is Route.Player`，
  `playerBarHeight = if (showPlayerCard) PLAYER_CARD_RESERVED_HEIGHT else 0.dp`，
  经 `LocalGlobalPlayerBar` 下发。页面因此不需要知道卡片在不在。
- **进度只有封面外圈的环**，没有可拖动进度条（`PlayerCard` 里没有 `Slider`）；
  桌面删掉 `DesktopPlayerBar` 后，拖动进度只能进播放页。
- **展开形态多了三个入口**：除了草案列出的「添加到歌单 / 评论」，还加了**播放模式切换**
  （删掉桌面播放条后它同样无处可点）。顺序为
  封面(环形进度) · 歌名/歌手 · 添加到歌单 · 评论 · ⟨弹性空隙⟩ · 播放模式 · 上一首 · 播放 · 下一首 · 队列。
  曲目信息列在宽屏下用 `widthIn(max = 240.dp)` 收缩，两个按钮才紧跟其后而不是被推到卡片中央。
- `DesktopPlayerBar.kt` 已删除；`AppCapabilities.hostProvidesPlayerBar` 也一并删除
  （删除时核实过：零生产读取点，留着只会让下一个人多查一次）。
- 两条截图基线（`shared/src/desktopTest/screenshots/player_card_{compact,expanded}.png`）
  用真实 Skiko 渲染 + 假 `PlaybackUi`。**卡片在运行中的真实桌面窗口里是否出现未目视验证**
  （实现时那台机器处于锁屏），与三栏的宽窗观感同属未验证项。

### 5.4 桌面悬浮歌词（第 3 项）

现状根因：`widthPercent` 被当作 dp 直接给窗口宽度；`xPercent` / `yPercent` 完全没参与定位；
`rememberWindowState` 只在创建时取值，之后设置变化不生效。

- **单位换算必须过 density**。`DesktopLyricBounds` 是 px 语义（沿用 Android），
  而 Compose Desktop 的 `WindowState` / `WindowPosition` 是 dp。AWT 的
  `GraphicsEnvironment` 给的是 px。125%/150% 缩放下直接把 px 填进 dp 会整体偏移一个缩放比。
  实现：从 `LocalDensity` 取 `density`，`dp = px / density`，反向同理。
- **「屏幕」取主显示器**（`GraphicsEnvironment.getLocalGraphicsEnvironment()
  .defaultScreenDevice`），与 Android 的 `DEFAULT_DISPLAY` 语义对齐；同时监听显示器变更与
  缩放变更事件重新换算。
- `DesktopLyricWindow` 内部按屏幕尺寸换算：
  - `width = widthPercent% × 屏幕宽`
  - `x = xPercent% × (屏幕宽 − 窗口宽)`
  - `y = yPercent% × (屏幕高 − 窗口高)`
  - 换算复用共享的 `DesktopLyricBounds`（它已有纯函数与单测），再转 dp。
- 用 `LaunchedEffect(style, screenPx, density)` 写回 `WindowState`（尺寸/位置），
  设置一变就即时生效。
- 字号直接生效（已有），颜色直接生效（已有）。
- `DesktopSettingsPlatform` 的预览空实现补上：通过 `DesktopLyricSettings` 暴露的
  `previewBackground: StateFlow<Boolean>` 驱动窗口背景，`enterLyricPreview` /
  `flashLyricPreviewBackground`（500ms 后自动关）与 Android 语义一致。

**验收**：在设置页拖动宽度/字号/X/Y 滑块，悬浮歌词即时变化；退出设置恢复透明背景；
Windows 125% 缩放下位置与宽度仍与设置值吻合。

**完成情况（2026-12-07，第三批 Task 1）**

- 落地：`desktop/.../ui/LyricWindowPlacement.kt`（纯函数换算 + `physicalScreenPx`）、
  `DesktopLyricPreview`（`enter` / `exit` / `flash` 500ms 自动熄灭）、
  `DesktopLyricWindow` 用 `rememberWindowState(绝对坐标)` + `LaunchedEffect(placement)` 写回，
  主显示器尺寸每秒轮询一次（`rememberPrimaryScreenPx`），headless 兜底 1920×1080。
  `DesktopSettingsPlatform` 的预览三方法转发给 `DesktopLyricPreview`。
- **本节单位换算是错的**，已按实测改写：

  | 本节原文 | 实际 | 后果 |
  |---|---|---|
  | 「AWT 的 `GraphicsEnvironment` 给的是 px」 | `GraphicsConfiguration.bounds` 是**用户空间**尺寸（125% 下 2560 屏报 2048） | 直接把 bounds 当 px 再除以 density，125% 下宽度缩成设置值的 80% |
  | 「`dp = px / density`」这一句本身 | 正确，但 px 必须是**物理像素** `bounds × defaultTransform.scaleX` | 公式实际是 `dp = (bounds × scale) / density` |
  | 隐含「`WindowState` 的 dp 要经过 density 才落到屏幕」 | `WindowState` 的 `DpSize` 被 `roundToDimension` **1:1 写进 AWT 用户空间**（`Geometry.desktop.kt`），不经过 density | 所以「dp 与 AWT 用户空间单位」是同一个空间 |

  补充事实：Compose 1.13 的 `LocalDensity.density` **就等于** `defaultTransform.scaleX`
  （`LayoutConfiguration.desktop.kt`）。分子分母同源，换算对「bounds 到底是物理还是逻辑」
  并不敏感——但写成 `bounds × scale / density` 才在两种说法下都成立。
- 另一处与本节写法不同：本节说「监听显示器变更与缩放变更事件」，实际是**每秒轮询**主显示器
  尺寸（`rememberPrimaryScreenPx`）。理由：`GraphicsEnvironment` 的监听在 headless 下拿不到、
  回调线程不确定，跨线程回写 Compose 状态易出竞态；显示器插拔与改缩放都不是高频操作。
  尺寸/位置写回也从「`windowState.width/height/position` 分三次」收敛成
  `DpSize` + `WindowPosition(绝对坐标)` 两个赋值（1.13 起 `width`/`height` 已并入 `DpSize`）。
- 一处实现偏差（由控制器改正）：`DesktopLyricPreview.enter()` 初版写成了**常亮背景**，
  与 Android 的 `enterPreview`（只同步样式、背景靠 `flash` 闪 500ms）不符；
  现在 `enter` 不点亮、只作废在途计时。
- 未验证：真实缩放下的窗口落位（本机 `scaleX=1.0`，改系统缩放需重新登录），
  只有单测锁定 100% / 125% / 150% 的换算；headless 兜底路径同样只有单测。

### 5.5 桌面本地音乐扫描（第 5 项前半）

- 新增 `desktop/.../localmusic/DesktopLocalMusicPlatform`，实现共享的 `LocalMusicPlatform`：
  - `hasReadPermission()` 恒 `true`（桌面无运行时权限概念）
  - `scan()` 递归扫描 `~/Music` 与 `~/Downloads`，扩展名 `mp3/flac/m4a/ogg/wav/ape`；
  - 元数据用 **jaudiotagger**：标题/歌手/专辑/时长/内嵌封面；封面写到 `~/.cymusic/covers/<id>.img` 返回 `file://` 地址；
  - `id` 用文件路径的稳定哈希（相对身份的绝对路径），同一文件重复扫描得到同一 id；
  - `deleteFromDevice(deleteFile=true)` 删除文件。
- 在 `Main.kt` 注入 `LocalLocalMusicPlatform`。
- 文件大小/时长为 0 或标签读不出时回退文件名，不丢条目。

**验收**：点「扫描歌曲」后列表出现文件、可播放（VLC 直读 `file://`）、可删除。

**完成情况（2026-12-07，第三批 Task 2）**

- 落地 `desktop/.../localmusic/{DesktopLocalMusicPlatform,JaudioTaggerMetadataReader}.kt`，
  依赖 `net.jthink:jaudiotagger:3.0.1`（LGPL-2.1，只在 `:desktop`，`NOTICE` 已署名）。
  `Main.kt` 注入 `LocalLocalMusicPlatform`。
- 实际行为与本节一致的部分：`hasReadPermission() = true`、递归扫 `~/Music` + `~/Downloads`、
  `deleteFromDevice` 删 `file:` 文件、读不出标签时回退文件名。
- 本节未写、实现时补上的几处：
  - 深度上限 12（防符号链接成环无限下钻）、按 `canonicalPath` 去重、结果按
    `absolutePath` 排序（不受文件系统枚举顺序影响）；
  - `id` 是 `sha1(canonicalPath)` 的**前 16 位**，不是全 40 位；
  - 封面按**绝对路径**的 sha1 命名落进 `~/.cymusic/covers/<sha1>.img`（不是按 id）；
  - `artist` 缺 `ARTIST` 时回退 `ALBUM_ARTIST`（与 Android 侧顺序一致）；
  - 封面写入前比对内容，相同则跳过（实现者初版无条件 `writeBytes`，每次扫描都会重写整棵树）。
- 未验证：没在真实 `~/Music` / `~/Downloads` 上扫过，只跑临时目录；上千首的性能未压测
  （串行逐首读标签，有 IO 线程隔离，预期慢）；`file:` URI 能否被 libVLC 播放归 §5.7 的验证。
  扫描范围按用户决定**不收窄** `~/Downloads`，风险留档：下载目录很大时扫描会慢。

### 5.6 桌面下载（第 5 项后半 + 补充 3）

**进度恒 0 的根因**：`DesktopPlaybackHost.downloadEngine` 从未调用 `start()`，
`SourceEngine.resolve` 会等满 20 秒初始化超时后返回失败。

- `DesktopDownloader` 在解析前确保引擎已启动（幂等，`start()` 已具备 latch 语义）。
- `DesktopDownloader` 的进度回调用共享 `DownloadStore.updateProgress`，与 Android 一致。

**渠道怎么在编译期写死（关键约束）**

`desktop` 是纯 JVM KMP 目标，没有 `BuildConfig`；而**同一次 Gradle 调用里两次
`packageMsi` 共用同一份编译产物**，用 `-Pchannel` 切两次必然有一个包的常量是错的。
因此渠道由**源码生成 + 两次独立构建**实现：

1. `desktop/build.gradle.kts` 增加一个 `generateChannelSource` 任务，按
   `providers.gradleProperty("channel").getOrElse("pro")` 生成
   `build/generated/channel/DesktopChannel.kt`（`const val DOWNLOADS_ENABLED`）。
2. 该目录加入 `desktopMain` 的 `kotlin.srcDir`，`compileKotlinDesktop` 依赖它。
3. 打包用两个顶层任务，各自在**独立的 Gradle 进程**里执行，避免产物串味：

   ```
   packageDesktopStd  -> gradlew :desktop:packageMsi -Pchannel=std
   packageDesktopPro  -> gradlew :desktop:packageMsi -Pchannel=pro
   ```

   两个任务通过 `ExecOperations` 或（更简单）`dependsOn` 一个包装 shell/ps1 脚本实现；
   采用后者，脚本放 `scripts/`，与既有 `fetch-vlc.ps1` 同一目录。
4. MSI 输出文件名带渠道后缀（`CyMusic-Std-2.0.0.msi` / `CyMusic-Pro-2.0.0.msi`）。

`Main.kt` 的 `LocalCapabilities.downloadsEnabled` 与 `LocalDownloadPlatform` 注入都读
`DesktopChannel.DOWNLOADS_ENABLED`：Std 不注入下载器（`NoopDownloadPlatform`），
下载菜单自然隐藏（现有 UI 已统一读该开关）。

**验收**：Pro 包下载一首歌进度从 0 走到 100，文件落在 `~/Music/CyMusic`；
Std 包内 `DesktopChannel.DOWNLOADS_ENABLED == false`（用 `javap -c` 或直接搜索字符串确认），
且界面无下载入口。

**完成情况（2026-12-07，第三批 Task 3 + Task 5）**

- 进度恒 0：`DesktopDownloader.download` 在 `resolve` 之前调 `engine.start()`，
  失败按「引擎未就绪 / 解析超时 / 解析拒绝」三种文案分开；新增 `PlayUrlResolver` 接口便于注入假引擎。
  **本节/计划写的「`start()` 已具备 latch 语义、幂等」当时是错的**：每次调用都会
  `jsScope.launch { boot() }`，`boot()` 里 `QuickJs.create` 新建 native runtime，旧的无处 close。
  改动前无人受影响（下载器从没调过、Android 每个 DownloadWorker 各调一次）；
  下载器改成每次下载都调之后就是每首歌泄漏一个 runtime。现已用 `bootStarted: AtomicBoolean`
  修成真幂等，并有带负向对照的单测。
- 渠道：`desktop/build.gradle.kts` 的 `generateChannelSource` 按 `-Pchannel` 生成
  `build/generated/channel/DesktopChannel.kt`（`NAME` + `DOWNLOADS_ENABLED`），
  `compileKotlinDesktop` 依赖它；`scripts/package-desktop.ps1` 顺序起两个独立 Gradle 进程。
  `Main.kt` 的 `downloadsEnabled` 与下载器注入都读该常量；Std 下不构造下载器。
- **验证到的**：两个渠道 `compileKotlinDesktop` 均成功且生成源码逐字不同；字节码层面
  `AppCapabilities` 实参 std=`iconst_0` / pro=`iconst_1`，`MainKt` 引用 `DesktopDownloader`
  的次数 std=0 / pro=3（证明常量真被折叠，不是运行时开关）；`:desktop:desktopTest` 两渠道各 75 条全绿；
  `-Pchannel=foo` 配置期报错；`generateChannelSource` 第二次为 UP-TO-DATE。
  脚本的失败退出码与「回滚本次产物」分支属**未执行**（见下）。
- **未验证（本机环境限制，如实记录）**：`:desktop:packageMsi` 在本机走不下去——
  `:desktop:checkRuntime` 报 `'jpackage.exe' is missing`（JBR 不含 jpackage）、
  `:downloadWix` 报 `PKIX path building failed`（证书链）。**没有产出任何 MSI**，因此
  「两个包并存 / Pro 有下载入口」这条端到端验收、脚本的重命名与汇总分支、Std 包界面目视
  都未验证。没有安装或绕过任何工具链。
- 用户已决定：两个渠道共用 `~/.cymusic`（数据库与偏好同路径）。后果：Pro 下载的歌在 Std 里
  可见但无法继续下载新歌。

### 5.7 桌面懒解析（第 6 项）

- `PlaybackCoordinator` 的默认 `playUri`（`cymusic://平台/ID?q=音质`）在桌面也生效。
- `VlcPlayerEngine` 增加构造参数 `resolveUrl: (PlayerEngine.Item) -> String`：
  - `playCurrent` 先置为「解析中」（不阻塞调用线程），在**独立单线程执行器**里解析；
  - 解析完成且 `items[current] === 该条目` 时才 `prepare(真实地址)` 并起播，否则丢弃（用户已切歌）；
  - 解析失败回调 `listener.onError`，不自动跳下一首（与 Android 行为一致）。
- **解析期间的位置/播放意图要缓冲**：VLC 的 `setTime` 在 `prepare` 之前会被丢弃。
  `VlcPlayerEngine` 增加 `pendingSeekMs: Long?`，解析期间收到的 `seekTo` 只记下，
  `prepare` 成功后立即应用；`pause()` 在解析期间只置 `pendingPlay = false`，
  解析完成后直接不 `play()`。这保证换源保持位置、恢复播放进度两条链路不丢。
- `DesktopPlaybackHost` 删除 `resolvePlayUri` 阻塞路径与 `playGate`（队列操作变为瞬时），
  `playSongs` / `addSongs` / `playNext` 不再包 IO 线程。
- **桌面快照恢复本期接通**：`DesktopPlaybackHost` 初始化末尾调用
  `coordinator.restoreFromSnapshot()` + `syncFromEngine()`（与 Android 的
  `onEngineReady` 顺序一致）。因为解析是懒的，恢复 100 首不再解析 100 次。

**验收**：100 首歌单点「全部播放」1 秒内起播第一首；切到第 50 首时才发起该首解析；
重启应用后队列与进度恢复且只解析恢复用的那一首。

**完成情况（2026-12-07，第三批 Task 4，`74dcbb0`）**

- 落地：`VlcPlayerEngine` 加 `resolveUrl` 构造参数 + 异步解析（`resolverExecutor` 单线程），
  `pendingSeekMs` / `pendingPlay` / `prepared` / `resolveSeq`；`DesktopPlaybackHost` 删掉阻塞的
  `resolvePlayUri` 与 `playGate`，初始化末尾 `restoreFromSnapshot()` + `syncFromEngine()`。
  抽 `VlcMediaHandle` 接口把播放动作与 libVLC 解耦（测试用假替身，不装 VLC 也能测时序）。
- 本节未写、实现时必须补的五处守卫（缺任一条都会出回归）：
  1. `resolveSeq` 在**每次** `playCurrent` 都自增，不只异步路径——否则「A 解析中 → 切到本地歌 B」
     时 A 的晚到结果会把 B 顶掉；
  2. 解析期间屏蔽上一首媒体的 `finished` / `error`（`staleMediaEvent`）——否则会白跳一首、
     或给一首还没解析完的歌弹失败提示；
  3. 解析一开始就 `p.stop()` 停掉上一首——否则用户点第 5 首，第 1 首还在响；
  4. 排队中的过期解析任务在**联网之前**就作废——否则一条 30s 的任务会拖住后面所有点歌；
  5. `switchSource` 的 `replaceItem → skipToIndex` 回显识别并合并（见下）。
- **`item.extras` 取平台/ID/音质是错的**：extras 的键是 `SongExtras` 的**文件级 `private`**
  命名空间常量（`top.cyixlq.cymusic.extra.PLATFORM` 等），外部按字面量拼等于抄一份 schema。
  实际改为 `PlayCacheKeys.parse(item.key)`——`key` 由 `buildItem` 用同一个
  `PlayCacheKeys.format` 写成，与 extras 三段严格同源。
- `switchSource` 的回显：`replaceItem` 与 `skipToIndex` 两次都进 `playCurrent`。第二次若当新歌
  处理会重新解析、清掉 `pendingSeekMs`（**用户位置丢失**）、并把 `autoAdvanceOnBlank` 恢复成
  默认 true（换源再失败就把用户甩到下一首）。现在第二次只合并意图。
  （代码里那段注释写的是「replaceItem → seekTo → skipToIndex」，`PlaybackCoordinator` 的
  实际顺序是 `replaceItem` → `skipToIndex` → `seekTo`，结论不变，以代码为准。）
- **未验证**：真实 libVLC 播放（能加载，但无从听音）；「100 首 1 秒内起播」只有逻辑推断，
  没有计时测量；重启恢复进度只在单测层面；真实引擎在解析期间收到的 `seekTo` 是否精确落在
  目标位置依赖 vlcj 语义，未实测。

### 5.7.1 桌面端媒体缓存（补充项）

**现状**：`DesktopSettingsPlatform` 的 `cacheSizeBytes()` 恒 0、`clearCache()` 空实现，
设置页在桌面上永远显示 `0 B`，清空缓存无反应。Android 的缓存是
Media3 `SimpleCache` + 自写 `SongLruEvictor`（整首淘汰、跳过当前播放）。

**难点**：VLC 没有 Media3 那种可插拔的 `CacheDataSource`。用户选定方案：
**本地 HTTP 缓存代理**。

**设计**

- 新增 `desktop/.../cache/DesktopMediaCache`：
  - 用 JDK 自带 `com.sun.net.httpserver.HttpServer` 绑定 `127.0.0.1:0`（随机端口），
    对外暴露 `baseUrl`（含实际端口）。
  - 请求路径携带缓存键 `平台:ID:音质`，上游地址由查询参数或内部映射表给出
    （**不把真实 CDN 地址拼进 URL**，避免日志/曝光，也避免 URL 过长）。
  - **必须支持 `Range`**：VLC 拖进度条会发 `Range: bytes=...`；命中缓存时按区间读盘返回
    `206 Partial Content` + `Content-Range`，未命中时边拉上游边写盘。
  - 落盘目录 `~/.cymusic/cache/media/<hash(缓存键)>`，记录 `size` 与 `lastUsed`。
- **淘汰策略与 Android 完全一致**（用户选定）：
  - 单位是**整首歌**（缓存键），不是分片；
  - 达到上限时按 `lastUsed` 从旧到新整首删除；
  - **当前播放的键不淘汰**（`DesktopMediaCache.protectCurrent(key)`，由播放宿主在
    切歌观察者里调用，与 Android 的 `MediaCache.protectCurrentSong` 对齐）。
- `DesktopSettingsPlatform` 接通四个方法：
  `cacheSizeBytes()` → 扫缓存目录求和；`clearCache()` → 删目录并返回清理量；
  `applyCacheLimit(bytes)` → 立即触发一次淘汰；`cacheEnabled()` → 读共享 `SettingsStore`。
- 播放链路：`VlcPlayerEngine` 的懒解析（§5.7）拿到真实地址后，改写为
  `http://127.0.0.1:port/<缓存键>` 交给 VLC；代理内部去取真实地址。
  **缓存关闭时**直接返回真实地址，不经过代理。
- 代理随应用启动、随 `shutdown()` 关闭；端口占用时退化为「暂停缓存」并记日志，
  不能让播放失败。

**不在本期**：代理的磁盘配额并发写保护（同键并发请求串行化，可先用 `synchronized`）、
HTTP 代理的 TLS（上游是 http/https，代理本身只在回环地址，不需要 TLS）。

**验收**：桌面上播一首歌两遍，第二遍缓存命中（日志可见）；设置页显示非 0 占用；
清空后占用归 0；调低上限立即淘汰；当前播放歌不被淘汰。

**完成情况（2026-12-07，第三批 Task 6，`a6cb085`）**

- 落地 `desktop/.../cache/{DesktopMediaCache,MediaCacheKey}.kt`。`Main.kt` 启动时构造并在退出时
  `close()`；`DesktopPlaybackHost` 的 `proxyUrlOr` 决定是否把解析结果改写成代理地址；
  `DesktopSettingsPlatform` 四个缓存方法（外加 `setCacheEnabled`）全部接通。
- 实际形态与本节一致的：`127.0.0.1:0` 随机端口、`/media/<hash>`、整首 LRU、`protectCurrent`、
  端口绑定失败退化为直链、缓存键 `平台:ID:音质`、落盘 `~/.cymusic/cache/media/<sha1(键)>`。
- 本节/计划没写、实现时补的：
  - **`setCacheEnabled` 不能是空操作**：不重算上限的话，运行时打开开关后上限会永远停在 0，
    淘汰器再也不跑（`SettingsPlatform` 本来就要求它落盘后重新应用一次上限）；
  - host 加 `cacheEnabledProvider`（默认读 `SettingsStore.cacheWritesEnabled()`），
    否则测试无法在同一个缓存实例上验开关的两侧；
  - 「未命中边下边写」改为「未命中先下整首再切片」（计划给了两个选项并要求记录取舍）：
    部分缓存在 VLC 反复拖动时会留下一堆互不相连的片段，第二遍仍要重拉；
  - `clear()` 只删字节、不删登记；淘汰用 `tryLock` + `attempted` 防 UI 线程挂住与空转；
    `keep` 参数保证「上限比单曲还小时」不会下完立刻把自己删掉导致这一遍播放失败。
- 未验证：本节的四条验收（第二遍命中 / 设置页非 0 / 清空归 0 / 调低立即淘汰）都需要真实播放，
  测试只用本地上游计数器间接证明。**回环代理意味着本机任何进程都能读到缓存音频**——
  与缓存文件本身同等的暴露面，已记档。

### 5.7.2 提示（Toast）改到 UI 层：Sonner（补充项 2）

**现状问题**

- `MineViewModel` 通过构造参数持有 `Toaster`，在导入歌单的失败/成功分支里直接弹提示——
  这是 ViewModel 承担 UI 职责，且让 ViewModel 依赖了平台注入的服务。
- `AndroidApp` 的 `Toaster` 实现是 `Toast.makeText`。桌面端**没有**这个实现，
  `NoopToaster` 让所有桌面提示静默消失。
- `LocalToaster` 被 14 个文件直接使用，其中大部分是 Screen 里的回调（这部分本身合规）。

**设计**

1. **依赖**：`io.github.dokar3:sonner:0.3.9`（Apache-2.0）。
   **必须锁 0.3.9**：0.4.0/0.5.0 由 Kotlin 2.4.x 编译，与项目的 Kotlin 2.3.10
   存在元数据兼容风险；0.3.9 依赖 Kotlin 2.3.0 + Compose runtime 1.10.0，Gradle 取高版本即可。
   进 `libs.versions.toml`，更新 `NOTICE`。

2. **ViewModel 不再弹提示**：
   - 新增 `UiMessage(id: Long, res: StringResource, args: List<Any>, type: MessageType)`。
   - `MineViewModel` 去掉 `Toaster` 构造参数，改为暴露
     `val messages: StateFlow<List<UiMessage>>`，用 `_messages.update { it + … }` 追加。
   - `MinePage` 订阅 `messages`，用 Sonner 的 `toaster.listenMany { }` 展示，
     `onDismissed` 回传 `viewModel.consumeMessage(id)` 移除（Sonner README 的官方模式）。
   - 提示文案的解析在 UI 层完成（`getString(res, *args)` 是挂起函数，在 UI 协程里调用）。

3. **`Toaster` 接口收敛并保留在 UI 层**：
   - 接口改为 `fun showRes(res: StringResource, vararg args: Any)` 与 `fun show(text: String)`；
     **移除 `showResource(name: String)`**——它正是「字符串 key 满天飞」的来源。
   - 壳层实现 `SonnerToaster`：持有 `ToasterState`、一个应用级 `CoroutineScope` 与
     `ResourceEnvironment`；`showRes` 里 `scope.launch { state.show(getString(res, *args)) }`。
   - `AndroidApp` 删除 `Toast.makeText` 实现；两端都由 `AppNav` 壳层的 Sonner 提供 `LocalToaster`。
   - 14 个 Screen 的调用点只改参数形态（key 字符串 → `StringResource`），位置不变（UI 层合规）。

4. **Sonner 的宿主**：`Toaster(state = toaster)` 放在 `AppNav` 壳层的 `NavDisplay` 外层，
   与全局播放卡片同层，因此任何页面（含第三栏、Flutter 式弹层）都能看到。
   位置用 `Alignment.BottomCenter` 并预留全局播放卡片的高度，避免被卡片盖住。

5. **`UiServices` 删除**：它唯一的消费者是 `MineViewModel` 的 `toaster`
   （`playback` 字段无任何使用）。改造后 `UiServices` 整个删除，
   `appViewModel` 的 `(AppDependencies, UiServices)` 重载一并删除，只保留单参重载。
   这是本轮「去过度设计」的一部分。

**不做**：提示的排队/去重策略（Sonner 自带的 stack 已够用）；提示的动作按钮。

**验收**：桌面端点「导入歌单」失败时能看到提示；Android 端提示不再走系统 Toast；
`grep -rn "toaster" shared/src/commonMain --include=*ViewModel.kt` 归零。

**完成情况（2026-12-05，第二批 Task 1/6）**

| 项 | 实际 |
|---|---|
| 依赖 | `io.github.dokar3:sonner` **0.3.9**（`libs.versions.toml` 的 `sonner`，`NOTICE` 已补）。代码里的包名是 `com.dokar.sonner`，不是 `dev.dokar3.sonner`。 |
| 宿主 | 拆成**两半**：`SonnerToasterProvider`（只铺 `LocalToaster` + `LocalSonnerToasterState`，在 `AppNav` 根部）与 `SonnerToasterSurface`（画 Sonner 的 `Toaster`，在 `NavigationSuiteScaffold` 的内容 `Box` 里、`PlayerCard` 之后）。 |
| `UiMessage` | `data class UiMessage(val id: Long, val res: StringResource, val args: List<Any> = emptyList(), val type: MessageType = MessageType.NORMAL)`；`MessageType` 是 `NORMAL/SUCCESS/INFO/WARNING/ERROR`。 |
| `MineViewModel` | 去 `Toaster` 构造参数；暴露 `messages: StateFlow<List<UiMessage>>` + `consumeMessage(id: Long)`。id 自增（不用时间戳），在 `_messages.update { }` **外面**取（`update` 是 CAS 循环，闭包可能跑多次）。 |
| ViewModel 侧验收 | `grep -rn "toaster" shared/src/commonMain --include=*ViewModel.kt` **归零**。 |
| 删除项 | `UiServices` 类、`appViewModel` 的 `(AppDependencies, UiServices)` 双参重载、`Toaster.showResource(name: String)`；`AndroidApp` 的 `Toast.makeText` 实现。 |

三处偏离草案，都是实现期被迫改的：

1. **`Toaster` 的接口形状**：草案写 `showRes(res, vararg args)` 与 `show(text)`，
   实际删除的是 `showResource(name: String)`（草案 §5.7.2 第 3 条即此意，§5.1 的写法是
   `showResource(res: StringResource, …)`，两处措辞不一致）。现在只有 `show` / `showRes` 两个成员。
2. **不用 `listenMany`**：本节草案设想 `MinePage` 用 Sonner 的 `toaster.listenMany { }` 展示。
   实际 `MinePage` 用 `LaunchedEffect(messages)` 遍历，逐条 `toaster.showRes(message.res, *args)`
   后 `consumeMessage(id)`（批次计划 Task 6 已改为这个形态）——`Toaster` 是项目自己的同步契约，
   不需要 Sonner 的 listener API。
   `SonnerBackedToaster` 显式给每条 toast 传自增 id：`state.show` 的默认 id 是 `currentNanoTime()`，
   同 id 是**更新**而不是新增，两条同文案提示会互相覆盖。
3. **提示的协程作用域是进程级的**（`SonnerToaster.kt` 顶层 `lazy` 的 `CoroutineScope`，
   `SupervisorJob + Dispatchers.Main.immediate`），不是组合内的 `remember { CoroutineScope(...) }`：
   `showRes` 里的 `getString` 首次读 `.cvr` 要走 IO，转屏那一帧组合被销毁会把解析连提示一起取消。

附带的失败提示链路（不在本节草案内，是 Task 6 为解决「桌面删掉播放条后没有失败反馈」而落的）：

- `PlaybackState.errorSeq: Long` 每次**用户可见的失败** +1，`PlaybackErrorToasts` 只认计数器。
  不能用文案：`errorMessage` 是 `StateFlow` 的值，写同一句不会重发；VLC 又对所有失败发同一句。
- `engineErrorsAreFinal`：桌面 `true`（VLC 无降级），Android `false`（Media3 中途失败可能被音质
  降级救回，计进去会出现「其实播出来了却闪一条失败」）。Android 的最终失败由平台入口
  `reportError` 表达，它**总是**计数。
- `engineErrorCountedForCurrentTrack` 吸收 libVLC 对同一坏媒体连发的多次 `error`；
  切歌与 `reportError` 时归零。
- `PlaybackErrorToasts` 的 `handledSeq` 用 `rememberSaveable`（Android 转屏不重弹），
  并在代数**倒退**（播放层被重建）时归零。
- **`VlcPlayerEngine` 绝不把空 URI 交给 libVLC**：libVLC 把空 MRL 当成进程的当前工作目录，
  从项目根启动会递归播放 149 个文件（实测），空目录则静默走完且不发 `error`。
  引擎层直接挡掉（不 `prepare`，`media().reset()`，`blankSkips` 封顶），失败计数完全由解析侧承担；
  编排层的 `onError` 对「当前条目 URI 为空」的引擎错误也直接丢弃。
  换源目标解析失败时 `switchSource` 原地停住，不 `skipToIndex`、不发 play/pause。

### 5.8 Android 本地歌隐藏下载入口（第 7 项）

- `PlayerScreen` 的紧凑顶栏与 `TransparentTopBar` 的下载按钮都补 `!currentSong.isLocalFile` 判断
  （`isLocalFile` 已存在于共享 `MusicEntities.kt`）。
- 下载完成、带 `localUri` 的歌同样不显示（`isLocalFile` 覆盖两种情况）。

**完成情况（2026-12-07，第三批 Task 9，`4e4a1f7`）**

- 落地：`canDownload = LocalCapabilities.current.downloadsEnabled && currentSong?.isLocalFile != true`，
  竖排 `TopAppBar` 与横排 `TransparentTopBar`（参数名 `showDownload`）共用这一个判据。
  `isLocalFile` 即 `platform == Platform.LOCAL || !localUri.isNullOrBlank()`，两种情况都覆盖。
- 与本节写法的小差异：本节只说「补 `!currentSong.isLocalFile`」，实际把渠道开关与本地判断
  合成**一个** `canDownload`，两个按钮共用——改之前两处各写了一遍
  `LocalCapabilities.current.downloadsEnabled`（竖排顶栏、横排 `showDownload` 的默认值），
  只补本地判断会漏掉渠道那一半。
- 未覆盖的验证：`downloadsEnabled = false` 这条分支没有测试（测试环境的 `LocalCapabilities`
  恒为 true，`:app:testStdDebugUnitTest` 也证明不了），只能靠 Task 5 的字节码验证推断；
  新增的 `PlayerScreenLocalSongTest` 覆盖的是「竖排/横排 × 本地歌/在线歌」四例 + 两个按钮各只出现一次。

### 5.9 大屏播放页按钮位置（第 8 项）

- 展开布局：`TransparentTopBar` 只保留返回 + 下载；「加入歌单」「评论」移到
  `ExpandedPlaybackControls` 进度条上方，左右两端各一个（与紧凑布局一致）。
- 顶栏自动隐藏逻辑不变。

**完成情况（2026-12-07，第三批 Task 9，`4e4a1f7`）**

- 落地：`ExpandedPlaybackControls` 顶部新增一行（左「加入歌单」右「评论」，`Spacer(weight 1)` 分隔），
  `TransparentTopBar` 只留返回 + 下载。
- **实现者超出本节范围补的一处（核实后保留）**：横屏原本**没有** `CommentSheet`——「评论」按钮
  只改状态、什么都不弹（竖屏有）。按钮挪到进度条上方后这个漏洞更显眼，一并补上。这是修既有 bug。
- 基线：`expandedPlaybackControls_playing_900x500` 变化（单行 Row → 两行 Column，
  高度 54px → 82px）。其余三张玩家基线逐字节不变（实现者逐个还原后重验过）。
- 未验证：横屏按钮位置的**目视**效果只能靠这张基线；顶栏自动隐藏逻辑未改动。

### 5.10 桌面取色（补充 2）

现状：`AlbumArt` 用 kmpalette 的 `PainterLoader`（把 Painter 画成位图）。桌面端实际不生效。

- 改为：`AsyncImagePainter.State.Success.result.image`（`coil3.Image`）→ 平台 actual
  `Image.toImageBitmapOrNull()`（Android: `asImage().toBitmap().asImageBitmap()`；
  桌面: `toBitmap().asComposeImageBitmap()`）→ `rememberPaletteState<ImageBitmap>().generate(bitmap)`。
- 保留现有「`pic` 变化先 `reset` 再 `generate`」的单一 effect 结构（阶段 8 修复过的竞态）。
- 取色失败只记日志，不阻塞封面展示。

**完成情况（2026-12-07，第三批 Task 7，`2932610`）**

- 落地：`shared/src/commonMain/.../ui/ImageBitmapConvert.kt`（`expect fun coil3.Image.toImageBitmapOrNull()`），
  `androidMain` 用 `coil3.toBitmap().asImageBitmap()`、
  `desktopMain` 用 `coil3.toBitmap().asComposeImageBitmap()`（即本节写的 `toBitmap()` 那一步），
  两端都 `runCatching` 收敛成 null。`AlbumArt` 改用位图级 `rememberPaletteState()`。
- **本节的根因判断是错的**。真正的原因在更前面：`AsyncImagePainter.state` 是
  `StateFlow<State>`（`javap` 已确认 `private final StateFlow<State> state`），
  而原代码写的是 `painter.state is AsyncImagePainter.State.Success`——**拿 StateFlow 对象做 `is`
  判断，恒为 false**。也就是说取色那条 effect 从来没进过，`PainterLoader` 根本没被调用过。
  只换位图而不修这一处，桌面端仍然不会取色（Android 端同样一条色都取不到，只是没人注意）。
- 另一处 API 误写：`rememberPaletteState<ImageBitmap>()` 不存在带类型参数的重载，
  无参版本已返回 `PaletteState<ImageBitmap>`（kmpalette 4.0.0 sources jar + javap 核实）。
- 验证：四套件全绿（`--rerun-tasks` 全量），4 张播放器基线 `pixelDifferences=0`
  （占位图路径不进 `Success` 分支，所以基线本就不该动）。
- 未验证：桌面**实际取色效果**（需启动应用播一首有封面的歌目视）；Android 侧只过了编译与基线。

### 5.11 快照写入时机（补充 4）

- `PlaybackCoordinator`：删除 `SNAPSHOT_SAVE_INTERVAL_MS` 防抖与位置触发的 `persistSnapshot()` 调用；
  保留并在文档中固定三个写盘点：**切歌**（`onTrackChanged`）、**播放→暂停转折**（`applySnapshot`）、
  **退出/服务断开**（`persistNow()`）。
- `applySnapshot` 里只判断播放转折，不再为位置更新递增版本号。
- 版本号机制保留（仍是异步写盘的严格排序保障），但调用频次降到每次切歌/暂停各一次。

**完成情况（2026-12-07，第三批 Task 8，`5176d97`）**

- 落地：删掉 `SNAPSHOT_SAVE_INTERVAL_MS` / `isWithinSaveInterval()` / `lastSnapshotSavedAt`
  与 `seekTo` 的写盘，三个写盘点固定在 `onTrackChanged`（切歌）、`applySnapshot`（播放转折）、
  `persistNow()`（退出）。
- **本节写「播放→暂停转折」只是一半**：快照里没有 `isPlaying` 字段，只存暂停不存恢复就丢了
  播放意图。实际两个方向（播放→暂停、暂停→播放）都写盘，测试断言「每次转折 1 次」。
- `commitImmediately` **保留但改成必填**：它的语义已从「防抖跳过」变成「同步写 vs 异步写」，
  没有默认值后由编译器强制每个调用点表态。目前只有 `togglePlayState` 的「起播」方向传 false。
- 用户主动改队列的方法（`playSongs` / `addSongs` / `clearPlaylist` / `skipToNext` / 换源 …）
  另有各自的写盘，它们是「队列变了」的关键节点，**不在三个点之内**。
- 已接受的取舍：播放中拖完进度条直接杀进程会丢这次位置。
- 验证：shared 261、desktop 75、app Pro/Std 各 430 全绿；`PlaybackCoordinatorTest[desktop]`
  57 条含新增 7 条。
- 未验证：真实进程上的「拖进度后杀进程丢位置」需要人工确认；未启动桌面窗口观察关闭时的
  `persistNow()`（代码路径未变）。

### 5.12 桌面窗口图标（补充 5）

- `Window(icon = painterResource(Res.drawable.ic_app_logo))`。
- 自绘标题栏：**仅记录可行性**，本期不做（会牵动窗口拖动、双击最大化、系统按钮三套行为，
  且各平台标题栏高度/按钮布局不同，需要单独设计与验证）。

**完成情况（2026-12-07，第三批 Task 10，`6e4397f`）**

- 落地 `Main.kt` 的 `Window(icon = painterResource(Res.drawable.ic_app_logo))`，与 Android 应用图标同源。
- 托盘图标（`DesktopTray`）在阶段 8 就用同一张 `ic_app_logo`，本次没有改动它。
- 未验证：任务栏与窗口图标的实际观感（需启动 GUI 目视）。自绘标题栏按本节决定**不做**。

## 6. 对既有代码的主要改动面

| 文件/目录 | 改动 |
|---|---|
| `shared/build.gradle.kts` | `androidResources.enable = true`（探针） |
| `app/src/main/res/{values/strings.xml, drawable/}` | 删除（保留清单/系统例外集） |
| `shared/.../ui/res/UiStrings.kt`、`app/AndroidUiStrings.kt`、`shared/desktopMain/.../ComposeResourcesStringTable.kt` | 删除 |
| `shared/.../navgation/AppNav.kt` | ListDetailSceneStrategy、全局卡片、导航区条件、替换语义 |
| `shared/.../navgation/Route.kt` | 新增 `isRootPane()` 穷尽判定 |
| `shared/.../ui/widget/PlayerCard.kt` | 展开态元素布局（评论/上一首/下一首） |
| `shared/.../ui/widget/{MiniPlayerScaffold,PlayerScaffold}.kt` | 移除卡片渲染，改读 `LocalGlobalPlayerBar` |
| `shared/.../ui/home/HomeScreen.kt` | 移除卡片 |
| `shared/.../ui/search/SearchScreen.kt` | 进第三栏，移除 `MiniPlayerScaffold` 依赖 |
| `shared/.../playback/PlaybackCoordinator.kt` | 快照写盘收紧 |
| `shared/.../ui/player/{PlayerScreen,PlayerPlatform}.kt` | 按钮位置、本地歌下载、取色路径 |
| `desktop/.../ui/DesktopPlayerBar.kt` | 删除 |
| `desktop/.../cache/DesktopMediaCache.kt` | 新增（本地 HTTP 缓存代理 + 整首 LRU） |
| `desktop/.../ui/DesktopSettingsPlatform.kt` | 缓存四项接通 |
| `shared/.../ui/AppUiServices.kt` | `UiServices` 删除；`Toaster` 改收 `StringResource` |
| `shared/.../ui/mylist/MineViewModel.kt` | 去 `Toaster`，改暴露 `messages: StateFlow<List<UiMessage>>` |
| `shared/.../ui/mylist/MinePage.kt` | 订阅 messages，经 Sonner 展示 |
| `shared/.../navgation/AppNav.kt` | 壳层挂 `Toaster(state) + SonnerToaster` |
| `app/.../AndroidApp.kt` | 删除 `Toast.makeText` 实现 |
| `gradle/libs.versions.toml`、`NOTICE` | `sonner` 0.3.9 |
| `desktop/.../ui/DesktopLyricWindow.kt` | 百分比定位与实时响应 |
| `desktop/.../playback/VlcPlayerEngine.kt` | 懒解析回调 |
| `desktop/.../playback/DesktopPlaybackHost.kt` | 去阻塞解析 |
| `desktop/.../download/DesktopDownloader.kt` | 启动下载引擎 |
| `desktop/.../localmusic/DesktopLocalMusicPlatform.kt` | 新增 |
| `desktop/build.gradle.kts`、`desktop/.../Main.kt` | 渠道、图标、依赖注入 |
| `gradle/libs.versions.toml` | `jaudiotagger` |
| `NOTICE` | jaudiotagger 署名 |

## 7. 测试与验收

| 层级 | 断言 |
|---|---|
| 共享单测 | `DesktopLyricBounds` 换算；快照只在三处写盘（注入时钟验证「位置变化不写」）；`openAsDetail` / `openAsChild` 的栈变换；`MineViewModel` 的 `messages` 追加/消费 |
| Android | `testProDebugUnitTest` 与 `testStdDebugUnitTest` 全绿；`verifyRoborazziProDebug` 基线按预期更新 |
| 桌面 | `:shared:desktopTest`、`:desktop:desktopTest` 全绿；窗口能启动 |
| 桌面缓存 | `DesktopMediaCache` 单测：Range 命中/未命中、整首淘汰、当前歌保护、清空 |
| 构建 | `assembleDebug` / `assembleRelease`（R8 + `verifyReleasePlugin`）/ `packageDesktopStd` / `packageDesktopPro` |
| 资源 | APK 解包 `.cvr` > 0；全仓 `uiString(` / `uiIcon(` 归零 |
| 实机 | 桌面：三栏、卡片玻璃、歌词滑块、扫描、下载、懒解析、取色、窗口图标；Android：本地歌无下载按钮、大屏按钮位置 |

## 8. 明确留给实现者决定的事

- `.cvr` 的具体打包校验方式（按文件数还是按字节比对）
- 占位页的具体图标与文案
- jaudiotagger 版本号的选取与封面落盘目录的清理策略
- 桌面显示器/缩放变更的监听实现（`GraphicsEnvironment` 轮询 vs 显示器事件）
- 生成渠道源码的目录命名与脚本语言（ps1 与既有脚本一致，或 Gradle `ExecOperations`）

## 9. 用户补充（2026-12-04 第二轮起）

| 补充 | 落点 |
|---|---|
| 桌面端缓存没实现，需要补 | §5.7.1：本地 HTTP 缓存代理 + 与 Android 一致的整首 LRU；`DesktopSettingsPlatform` 四项接通 |
| 不做点赞；图片里的「收藏」替换成「添加到歌单」 | §5.3 元素布局：展开态加「添加到歌单」，明确不做点赞与计数 |
| 本地扫描范围先固定，后续升级 | §4.3 加「已知局限，后续需扩展」说明，实现时扫描根目录做成显式常量列表 |
| ViewModel 不该弹 Toast，改用 Sonner 并下沉到 UI 层 | §5.7.2：Sonner 0.3.9；`MineViewModel` 改暴露 `UiMessage` 流；`UiServices` 删除；两端统一 Sonner |

## 10. 文档修订记录（builder check 后）

| 问题 | 处理 |
|---|---|
| 桌面两个渠道包共用一次编译产物会导致串味 | 改为「源码生成 + 两次独立 Gradle 调用」（§5.6） |
| 搜索页内点歌单会把搜索页弹掉 | 改为按**点击来源**决定替换/入栈，不按路由类型（§4.5） |
| 窄屏下导航区是否仍隐藏 | 明确改为「常驻」，是有意的产品一致化（§5.2） |
| 播放页里点「加入歌单」会拼出空窗格 | 规定先从播放页弹出的路径（§4.5） |
| 全局卡片是否在设置页显示 | 用户已明确：只在播放页隐藏（§4.7） |
| 桌面快照恢复是否在范围内 | 明确纳入本期，且懒解析使其成本可接受（§5.7） |
| 懒解析期间 seek 会丢 | 增加 `pendingSeekMs` 缓冲（§5.7） |
| 歌词窗口 px/dp 单位混淆 | 明确过 `LocalDensity` 换算，屏幕取主显示器（§5.4） |
| `%%` 格式化在 Compose Resources 下会退化 | 迁移前先修这两条文案（§5.1） |
