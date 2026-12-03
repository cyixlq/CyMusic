# 阶段 6：UI 全面共享 实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 把导航层、17 个 Screen、7 个 widget 全部迁入 `:shared`，让桌面端拥有与 Android 完整的 UI；同时把 `AppContainer` 从 Android 单例改造为构造注入的 `AppDependencies`。

**Architecture:** 三层推进——先改造依赖注入让 ViewModel 可跨端（否则 Screen 搬不走），再下沉导航层（Route/LocalNavController/AppNav），最后按「零阻碍 → 需切口」的顺序迁 Screen 与 widget。Room 相关能力先抽接口，实体层留到阶段 7。

**Tech Stack:** Kotlin 2.3.10 / Compose Multiplatform 1.13.0 / Navigation 3 多平台版 1.2.0 / coil3（KMP）/ Room 2.8.5（Android 侧，接口隔离）

**Spec:** `docs/superpowers/specs/2026-12-02-compose-multiplatform-design.md`（阶段 6，2026-12-03 修订版）

## Global Constraints

- AGP 9.5.3 / Gradle 9.6.0 / compileSdk 37.2 / Kotlin 2.3.10 / minSdk 26（不得降级）
- **Android UI 零回归**：`:app:testProDebugUnitTest` 423 测试全绿，Roborazzi 截图基线不变
- `:shared` 的 commonMain **不得引用** `android.*` / `androidx.activity` / `androidx.palette` / `androidx.core.view`
- ViewModel 必须是可构造注入的（不得在 ViewModel 内部直接读全局单例）
- 每个 Task 结束必须：三端编译 + Android 423 测试 + shared 192 测试 + desktop 20 测试全绿

---

## 现状分析（写计划前实测）

### 依赖注入的阻碍

`AppContainer` 是 Android 单例，`initialize(context)` 里创建 6 个 repository：

| Repository | 依赖 | 可否共享 |
|---|---|---|
| `PlatformRepository` | 纯 shared（OkHttp + Gson） | ✅ 直接共享 |
| `PlaylistImporter` | `PlatformRepository` | ✅ 直接共享 |
| `SongSourceSwitcher` | `PlatformRepository` | ✅ 直接共享 |
| `LibraryRepository` | **Room `PlaylistDao`** | ⚠️ 需接口隔离 |
| `DownloadStore` | **Room `DownloadTaskDao`** | ⚠️ 需接口隔离 |
| `LocalMusicStore` | **Room `LocalSongDao`** | ⚠️ 需接口隔离 |

### ViewModel 的容器使用分布（12 个）

| 只用 `platform()` | 用 `library()` / `download()` |
|---|---|
| BoardsViewModel、BoardDetailViewModel、CommentViewModel、PlaylistsViewModel、PlaylistDetailViewModel、SettingsViewModel | BatchSwitchViewModel、MineViewModel、MyPlaylistDetailViewModel、PlaylistPickerViewModel、SwitchSourceViewModel、LocalMusicViewModel |

### Screen 的 Android 依赖（实测）

17 个 Screen / Page 中，**14 个零 android 特化 import**，3 个需要切口：

| Screen | 真实 Android 依赖 |
|---|---|
| `LocalMusicScreen` | `Manifest` / `Build` / `rememberLauncherForActivityResult` / `ActivityResultContracts` |
| `PlayerScreen` | `Activity` / `Configuration` / `Bitmap` / `WindowCompat` / `Palette` / `ColorUtils` |
| `SettingsScreen` | `Context`（启动系统设置页） |

---

## 文件结构

| 文件 | 职责 | 动作 |
|---|---|---|
| `shared/.../data/AppDependencies.kt` | **新建**：构造注入的依赖容器 | 替代 `AppContainer` 的全局单例 |
| `shared/.../data/LibraryStore.kt` | **新建**：`LibraryRepository` 的接口 | Room 隔离 |
| `shared/.../data/DownloadStoreApi.kt` | **新建**：`DownloadStore` 的接口 | Room 隔离 |
| `shared/.../data/LocalMusicStoreApi.kt` | **新建**：`LocalMusicStore` 的接口 | Room 隔离 |
| `shared/.../navgation/{Route,LocalNavController,AppNav}.kt` | **迁移**：导航层 | 零改动搬迁 |
| `shared/.../ui/plat/` | **新建**：4 个平台切口 | 权限/沉浸式/取色/系统设置 |
| `shared/.../ui/**`（17 个 Screen + 7 个 widget） | **迁移**：UI 层 | 分批 |
| `app/.../AppContainer.kt` | 改为组装 `AppDependencies` | Android 侧实现 Room |
| `desktop/.../DesktopDependencies.kt` | **新建**：桌面侧容器 | 内存实现 Room 接口 |

---

### Task 1: 抽 AppDependencies 与 Room 接口

**Files:**
- Create: `shared/src/commonMain/kotlin/top/cyixlq/cymusic/data/AppDependencies.kt`
- Create: `shared/src/commonMain/kotlin/top/cyixlq/cymusic/data/LibraryStore.kt`
- Create: `shared/src/commonMain/kotlin/top/cyixlq/cymusic/data/DownloadStoreApi.kt`
- Create: `shared/src/commonMain/kotlin/top/cyixlq/cymusic/data/LocalMusicStoreApi.kt`
- Test: `shared/src/commonTest/kotlin/top/cyixlq/cymusic/data/AppDependenciesTest.kt`

**Interfaces:**
- Consumes: `PlatformRepository`、`PlaylistImporter`、`SongSourceSwitcher`（已共享）
- Produces:
  ```kotlin
  class AppDependencies(
      val platform: PlatformRepository,
      val playlistImporter: PlaylistImporter,
      val sourceSwitcher: SongSourceSwitcher,
      val library: LibraryStore,
      val download: DownloadStoreApi,
      val localMusic: LocalMusicStoreApi,
  )
  ```

- [ ] **Step 1: 抽三个 Room 接口**

先看现有类的公有方法签名：

```bash
grep -n '^    \(suspend \)\?fun ' app/src/main/java/top/cyixlq/cymusic/data/repository/LibraryRepository.kt
grep -n '^    \(suspend \)\?fun ' app/src/main/java/top/cyixlq/cymusic/data/repository/DownloadStore.kt
grep -n '^    \(suspend \)\?fun ' app/src/main/java/top/cyixlq/cymusic/data/repository/LocalMusicStore.kt
```

再让现有类 `implement` 新接口（接口方法签名与类完全一致，只是把类声明改成 `class X : XApi`）。

**注意**：三个类都引用了 `data.local` 的实体（`PlaylistEntity`、`DownloadTaskEntity`、`LocalSongEntity`）。这些实体依赖 Room 的 `@Entity`/`@PrimaryKey` 注解，**不能搬到 commonMain**。

**解法**：接口只暴露 `Song`、`PlaylistSummary` 这类共享实体，实体 ↔ 共享实体的转换留在 Android 侧实现里。检查现有方法签名是否已经这样——如果返回 `PlaylistEntity`，需要在接口层改成返回 `Song` 或 `PlaylistSummary`。

- [ ] **Step 2: 建 AppDependencies**

```kotlin
package top.cyixlq.cymusic.data

import top.cyixlq.cymusic.data.repository.PlatformRepository
import top.cyixlq.cymusic.data.repository.PlaylistImporter
import top.cyixlq.cymusic.data.repository.SongSourceSwitcher

/**
 * 应用级依赖容器，构造注入。
 *
 * 替代原先的 `AppContainer` 全局单例：那个对象在 `initialize(context)` 里
 * 直接 `new` 出所有 repository，导致 ViewModel 必须读全局状态、无法跨端复用。
 *
 * 现在由平台入口（Android 的 `CyMusicApp`、桌面的 `main`）各自组装一份，
 * ViewModel 从构造参数拿依赖。
 */
class AppDependencies(
    val platform: PlatformRepository,
    val playlistImporter: PlaylistImporter,
    val sourceSwitcher: SongSourceSwitcher,
    val library: LibraryStore,
    val download: DownloadStoreApi,
    val localMusic: LocalMusicStoreApi,
)
```

- [ ] **Step 3: 写测试**

```kotlin
class AppDependenciesTest {
    @Test
    fun exposesAllRepositories() {
        // 用 fake 实现三个接口，验证容器能正常构造并取出
    }
}
```

- [ ] **Step 4: 让 Android 侧实现接口**

`LibraryRepository` / `DownloadStore` / `LocalMusicStore` 加上接口实现声明。若方法签名与接口不符，以接口为准调整（返回共享实体）。

- [ ] **Step 5: AppContainer 改为组装**

```kotlin
object AppContainer {
    private var deps: AppDependencies? = null

    fun initialize(context: Context) {
        val database = CyMusicDatabase.get(context)
        val platform = PlatformRepository(cache = ListCache(PreferenceStringStore))
        deps = AppDependencies(
            platform = platform,
            playlistImporter = PlaylistImporter(platform),
            sourceSwitcher = SongSourceSwitcher(platform),
            library = LibraryRepository(database.playlistDao()),
            download = DownloadStore(database.downloadTaskDao()),
            localMusic = LocalMusicStore(database.localSongDao()),
        )
    }

    fun dependencies(): AppDependencies = deps ?: error("AppContainer not initialized")
}
```

保留旧的 `library()` / `platform()` 等访问器作为过渡（转发到 `dependencies()`），避免一次性改动 12 个 ViewModel。

- [ ] **Step 6: 全量验证 + 提交**

```bash
./gradlew.bat :app:testProDebugUnitTest :shared:desktopTest --console=plain
```
Expected: 423 / 192+ 全绿。

```bash
git commit -m "refactor(data): AppDependencies 构造注入 + 三个 Room 仓储抽接口"
```

---

### Task 2: ViewModel 改为构造注入

**Files:**
- Modify: 12 个 ViewModel（`app/.../ui/**/*ViewModel.kt`）
- Modify: 对应的 Screen（`viewModel(XxxViewModel::class.java)` → 传构造参数）

**Interfaces:**
- Consumes: `AppDependencies`（Task 1）
- Produces: 12 个 ViewModel 的构造函数接受具体依赖而非读全局

- [ ] **Step 1: 逐个改造 ViewModel**

模式：

```kotlin
// 改前
class BoardsViewModel : ViewModel() {
    private val repo = AppContainer.platform()
}

// 改后
class BoardsViewModel(
    private val repo: PlatformRepository,
) : ViewModel()
```

`viewModel()` 调用点需要工厂：

```kotlin
// 在 Screen 里
val deps = LocalAppDependencies.current
val vm: BoardsViewModel = viewModel { BoardsViewModel(deps.platform) }
```

（`viewModel { }` 是 lifecycle-viewmodel-compose 的 lambda 重载）

- [ ] **Step 2: 建立 LocalAppDependencies**

```kotlin
// shared/.../data/LocalAppDependencies.kt
val LocalAppDependencies = staticCompositionLocalOf<AppDependencies> {
    error("AppDependencies not provided")
}
```

在 `AppNav` 的 `CompositionLocalProvider` 里提供（Android 用 `AppContainer.dependencies()`，桌面用自己的）。

- [ ] **Step 3: 全量验证 + 提交**

Expected: 423 全绿、Roborazzi 基线不变。

---

### Task 3: 下沉导航层

**Files:**
- Move: `navgation/Route.kt`、`navgation/LocalNavController.kt` → `shared/src/commonMain/kotlin/top/cyixlq/cymusic/navgation/`
- Modify: `navgation/AppNav.kt`（拆出平台专属部分）

**Interfaces:**
- Consumes: 无（`Route` 只依赖 `NavKey`）
- Produces: `Route` / `LocalNavController` 在 shared 可用

- [ ] **Step 1: 搬 Route 与 LocalNavController**

两个文件零改动搬迁（依赖只有 `NavKey` + `@Serializable`）。
Android 侧改为 `import top.cyixlq.cymusic.navgation.Route`（包名相同，不用改）。

- [ ] **Step 2: AppNav 拆分**

`AppNav.kt` 的 Android 特化部分：
- `android.content.Context` / `Intent` / `Uri` — 用于「打开更新链接」
- `UpdateChecker.check(...)` — 检查更新

抽成切口：

```kotlin
// shared/.../navgation/AppNavHost.kt
interface AppNavPlatformHooks {
    /** 启动时检查更新；返回 null 表示不提示。 */
    suspend fun checkUpdate(): UpdateCheckResult?
    /** 跳转更新链接。 */
    fun openUpdateUrl(url: String): Boolean
}
```

`AppNav` 改为 `AppNav(hooks: AppNavPlatformHooks)`，Android 传实实现，桌面传 `null` 实现（不检查更新）。

- [ ] **Step 3: 全量验证 + 提交**

---

### Task 4: 迁移 14 个零阻碍 Screen

**Files:**
- Move: 14 个 Screen 到 `shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/`

**清单**（实测无 android 特化 import）：
```
BoardsPage            BoardDetailScreen      PlaylistsPage
PlaylistDetailScreen  SearchScreen           SongFilterScreen
AboutScreen           DesktopLyricSettingsScreen
AddToPlaylistScreen   MyPlaylistDetailScreen  MinePage
BatchSongsScreen      BatchSwitchScreen       HomeScreen(*)
```
(*) `HomeScreen` 有 `android.annotation.SuppressLint`，删掉该注解即可（那个注解只是抑制 Scaffold padding 的 lint）。

### 前置改造：UiStrings 从枚举改为字符串 key（必做，Task 4 之前完成）

**实测数据**：17 个 Screen + 7 个 widget 共用到 **207 个字符串 + 32 个图标**。

现有 `UiStrings.Key` 是枚举，207 个常量不可维护。改为字符串 key：

```kotlin
// shared/.../ui/res/UiStrings.kt
object UiStrings {
    /** 字符串 key = Android 的 R.string 名称，两端按同名查找。 */
    fun interface StringTable {
        @Composable fun string(name: String): String
    }
    fun interface IconTable {
        @Composable fun icon(name: String): Painter
    }
}

@Composable
fun uiString(name: String): String = LocalStringTable.current.string(name)

@Composable
fun uiIcon(name: String): Painter = LocalIconTable.current.icon(name)
```

**Android 实现**用反射或手写 when 映射（推荐手写，R8 友好）：

```kotlin
object AndroidStringTable : UiStrings.StringTable {
    @Composable
    override fun string(name: String): String = stringResource(
        when (name) {
            "back" -> R.string.back
            "cancel" -> R.string.cancel
            // ... 207 项，由迁移过程逐步补充
            else -> error("未映射的字符串: $name")
        }
    )
}
```

**桌面实现**用 Compose Resources：

```kotlin
object ComposeResourcesStringTable : UiStrings.StringTable {
    @Composable
    override fun string(name: String): String = when (name) {
        "back" -> stringResource(Res.string.back)
        "cancel" -> stringResource(Res.string.cancel)
        else -> error("未映射: $name")
    }
}
```

**注意 `else -> error(...)`**：不要静默返回 key 本身，否则漏映射会在真机上显示 "xxx_yyy" 而测试全绿。宁可崩溃。

**为什么不用 Compose Resources 统一**：已实测验证——`composeResources` 能编译，但**资源不进 Android APK**（`unzip -l` 查 APK 内 `composeResources` 条目数为 0），运行时 `MissingResourceException`。这是 AGP 9 KMP 库插件的已知缺口，阶段 2 已记录，本次复核仍然成立。

### 迁移步骤

- [ ] **Step 1: 分批迁移（每批 3-4 个，每批跑一次验证）**

每批步骤：
1. `git mv` 到 shared 对应目录
2. `stringResource(R.string.x)` → `uiString("x")`（字符串 key 直接用 R.string 的名字）
3. `painterResource(R.drawable.x)` → `uiIcon("x")`
4. 在两端 StringTable/IconTable 里补对应的映射项
5. 编译 + 测试

**这个改法的好处**：Screen 里的调用点用字符串字面量，两端映射是机械补充，不需要维护一个大枚举。
**代价**：漏映射只有运行时才暴露（`error()` 会崩，不会静默）。迁移时可用脚本核对：从 Screen 里提取所有 `uiString("...")` 的 key，与两端 StringTable 的 when 分支比对。

- [ ] **Step 2: 每批结束后提交**

- [ ] **Step 2: 每批结束后提交**

---

### Task 5: 三个重阻碍 Screen 的平台切口

**Files:**
- Create: `shared/.../ui/plat/AppPlatformHooks.kt`（4 个切口）
- Modify: `LocalMusicScreen`、`PlayerScreen`、`SettingsScreen`
- Create: `app/.../ui/plat/AndroidPlatformHooks.kt`
- Create: `desktop/.../ui/plat/DesktopPlatformHooks.kt`

- [ ] **Step 1: 定义四个切口**

```kotlin
fun interface LocalMusicPermissionRequester {
    fun request(onResult: (Boolean) -> Unit)
}

fun interface ImmersiveModeController {
    fun setImmersiveMode(enabled: Boolean, lightStatusBar: Boolean)
}

fun interface PaletteExtractor {
    suspend fun extract(imageBytes: ByteArray): ArtworkPalette
}

fun interface SystemSettingsLauncher {
    fun openAppNotificationSettings()
}
```

- [ ] **Step 2: Android 实现**

- `LocalMusicPermissionRequester`：包 `rememberLauncherForActivityResult`（注意它必须在 Composable 里用，实现要写成 `@Composable fun rememberRequester(): LocalMusicPermissionRequester`）
- `ImmersiveModeController`：用 `WindowCompat` + `WindowInsetsControllerCompat`
- `PaletteExtractor`：用 `androidx.palette`
- `SystemSettingsLauncher`：`Intent(ACTION_APP_NOTIFICATION_SETTINGS)`

- [ ] **Step 3: 桌面实现**

- 权限：直接 `onResult(true)`（桌面无运行时权限）
- 沉浸式：空实现
- 取色：用 coil 的 `ImageRequest` 解码后自写简单取色（或先返回固定色，阶段 8 再做）
- 系统设置：空实现

- [ ] **Step 4: 迁移三个 Screen + 验证**

---

### Task 6: 迁移剩余 7 个 widget

**Files:**
- Move: `SongListItem`、`LyricUI`、`CollapsingCoverHeader`、`PlayerCard`、`PlayerScaffold`、`RefreshSongList`、`PlayListSheet` → `shared/.../ui/widget/`

- [ ] **Step 1: 先迁 `Utils.kt` 的动画扩展**

`LyricUI` 依赖 `materialSharedAxisXIn` / `materialSharedAxisXOut`（在 `app/.../utils/Utils.kt`）。
把这两个扩展函数搬到 `shared/.../ui/util/Animation.kt`。

- [ ] **Step 2: 逐个迁移 widget**

`SongListItem`（336 行）依赖 `PlaybackRepository` → 改为注入 `PlaybackCoordinator`。
`PlaybackRepository` 是 Android 门面，shared 里用 `PlaybackCoordinator`。

- [ ] **Step 3: 迁移后 `PlaybackRepository` 的引用点全部改为 `PlaybackCoordinator`**

这会涉及到已经迁入 shared 的 Screen——它们现在调 `PlaybackRepository.xxx`，要改为从 `LocalPlayback`（一个新的 CompositionLocal）取 `PlaybackCoordinator`。

- [ ] **Step 4: 全量验证 + 提交**

---

### Task 7: 桌面端接入完整 UI

**Files:**
- Rewrite: `desktop/.../Main.kt`
- Create: `desktop/.../DesktopDependencies.kt`

- [ ] **Step 1: 桌面组装 AppDependencies**

Room 接口用内存实现（阶段 7 再换真库）：

```kotlin
class InMemoryLibraryStore : LibraryStore { /* 用 MutableStateFlow 存 */ }
class InMemoryDownloadStore : DownloadStoreApi { /* 空实现 */ }
class InMemoryLocalMusicStore : LocalMusicStoreApi { /* 空实现 */ }
```

- [ ] **Step 2: Main.kt 改用共享的 AppNav**

```kotlin
fun main() = application {
    installDesktopWiring()
    Window(...) {
        DesktopTheme {
            CompositionLocalProvider(
                LocalAppDependencies provides deps,
                LocalStringTable provides ...,
                LocalIconTable provides ...,
            ) {
                AppNav(hooks = DesktopNavHooks)
            }
        }
    }
}
```

- [ ] **Step 3: 验收**

```bash
./gradlew.bat :desktop:run
```
手工：浏览歌单 → 进详情 → 点歌 → 播放 → 搜索 → 设置，全流程可用。

- [ ] **Step 4: 提交**

```bash
git commit -m "feat(desktop): 接入共享 AppNav，桌面端拥有完整 UI"
```

---

## 自检

**Spec 覆盖**

| 要求 | Task |
|---|---|
| 导航层下沉 | Task 3 |
| 17 个 Screen 共享 | Task 4（14 个）+ Task 5（3 个） |
| 7 个 widget 共享 | Task 6 |
| AppDependencies 构造注入 | Task 1 + Task 2 |
| Room 先抽接口 | Task 1 |
| 桌面端完整可用 | Task 7 |

**占位符扫描**：Task 4 的「批量补 UiStrings」与 Task 6 的「逐个迁移」没有逐行代码——源文件 5399 行，全量贴出会让计划失焦。改为给执行方法 + 验证节奏。

**风险**

1. **Task 4 的 UiStrings 膨胀**：14 个 Screen 会用到 150+ 个字符串。`UiStrings` 的枚举会变得很大，需要考虑分组（按 feature）或改用 key 字符串。
2. **Task 2 改 12 个 ViewModel**：每个都要改构造函数 + 调用点，容易漏。
3. **Task 6 的 `PlaybackRepository` → `PlaybackCoordinator` 替换**：这是全局性替换，涉及已迁入 shared 的 Screen。
4. **桌面端 Room 内存实现**：功能不完整（重启丢数据），但阶段 7 会补上。

---

## 执行记录（2026-12-03）

计划里的「零阻碍 Screen」清单是按 `android.*` import 判断的，实测不够——真正的阻碍
出现在共享组件层。执行中修正如下：

### 已完成的缝隙

| 缝隙 | 原因 | 落点 |
|---|---|---|
| `PlayerScaffoldHost` | `io.github.kyant0:backdrop` 只发布 AAR，无 KMP 变体 | `ui/widget/PlayerScaffold.kt` |
| `MiniPlayerScaffoldHost` | 首页/搜索页自建 Scaffold，backdrop 必须由外壳持有 | `ui/widget/MiniPlayerScaffold.kt` |
| `PlaybackUi` | 编排层要等服务连上才存在，状态流在连接前就要可读 | `ui/PlaybackUi.kt` |
| `Toaster` / `AppCapabilities` / `DownloadEnqueuer` | Toast、渠道开关、下载调度都是平台实现 | `ui/AppUiServices.kt` |
| `SongActionHost` | 下载/换源/加入歌单三个功能页迁移在后 | `ui/SongActionHost.kt` |
| `UiServices` 重载 | ViewModel 读不到 CompositionLocal，但需要提示与播放 | `ui/AppViewModel.kt` |

### 已迁到 shared 的界面（15 个 Screen）

首页、搜索、歌单列表/详情、榜单列表/详情、我的、自建歌单详情、加入歌单、歌曲筛选、
关于、批量多选、批量换源、评论、换源、桌面歌词设置（待）。

### 第二批：平台服务缝隙（已完成）

用 `ServicePlatforms.kt` 里的四个接口把剩余 6 个文件全部迁完：

| 接口 | 覆盖的能力 | 迁掉的界面 |
|---|---|---|
| `PlayerPlatform` | 横屏判定、沉浸式系统栏、封面解码取色 | `PlayerScreen` |
| `SettingsPlatform` | 缓存额度/淘汰、悬浮窗与预览、悬浮窗权限 | `SettingsScreen`、`DesktopLyricSettingsScreen` |
| `DownloadPlatform` | 按音质入队、重试、任务存活、删文件 | `DownloadQualitySheet`、`DownloadTaskList` |
| `LocalMusicPlatform` | 运行时权限、媒体库扫描、删本地文件 | `LocalMusicScreen` |

取色里的数学部分（WCAG 对比度、压暗、可读色）下沉 shared，
替掉 Android 专有的 `ColorUtils`；两端共用同一套颜色行为。

### backdrop 升级到 2.0.2（用户提供线索）

2.0.2 发布了 jvm（桌面）变体，液态玻璃可以进 commonMain。原先为它而设的
两层 seam 因此全部拆除：

- `PlayerScaffoldHost` / `LocalPlayerScaffoldHost` / `AndroidPlayerScaffoldHost`
- `MiniPlayerScaffoldHost` / `LocalMiniPlayerScaffoldHost` / `AndroidMiniPlayerScaffoldHost`
- `PlayerCard` 迁入 shared，两端跑同一份玻璃实现
- `Build.VERSION.SDK_INT` 判断删除：2.x 的 blur/lens 内部按平台能力自行降级

`backdrop` 依赖从 `:app` 移到 `:shared` commonMain。

### 最终状态

- `shared/ui`：76 文件 / 12720 行
- `app/ui`：6 文件 / 332 行，全部是平台实现（`platform/Android*Platform.kt`
  + `AndroidSongActionHost`）

### 验证方式

每个批次都跑：`423 / 197 / 20` 单测 + `verifyRoborazziProDebug` 截图基线。
映射表用脚本做「共享代码字符串字面量 ∩ R 资源名」的机械 diff，不再靠人工点数。
