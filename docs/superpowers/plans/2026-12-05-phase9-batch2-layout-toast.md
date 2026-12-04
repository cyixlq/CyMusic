# 阶段 9 第二批：三栏布局 / 全局卡片 / Sonner 提示 实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**目标：** 把大屏布局改成真正的三栏（导航区 / 内容页 / 第三栏），把迷你播放卡片上移为全局组件（真液态玻璃折射 + 大屏更多元素），并把提示系统换成 Sonner、ViewModel 不再弹提示。

**架构：** `AppNav` 从 `SupportingPaneSceneStrategy` 换成 `ListDetailSceneStrategy`（`listPane` 带 `detailPlaceholder`），壳层用一个 `layerBackdrop` 包住 `NavDisplay` 供全局卡片折射；`LocalNavController` 增加 `openAsDetail`（替换第三栏）/ `openAsChild`（第三栏内入栈）两个入口；`PlayerCard` 从各页面移除、上移到壳层；`MineViewModel` 去掉 `Toaster`，改暴露 `UiMessage` 流，由 Sonner 在壳层展示。

**技术栈：** Navigation 3 + `material3-adaptive-navigation3`（`ListDetailSceneStrategy`）、`com.kyant.backdrop` 2.0.2（液态玻璃）、`io.github.dokar3:sonner:0.3.9`（提示）

**Spec:** `docs/superpowers/specs/2026-12-04-phase9-refinement-design.md`（§4.5、§4.7、§4.9、§5.2、§5.3、§5.7.2、§7）

## Global Constraints

- Windows 环境，命令一律 `./gradlew.bat`（Git Bash）；JDK 17+：`export JAVA_HOME="C:/Program Files/Android/Android Studio Rabbit/jbr"`
- 每个 Task 结束都要：`assembleDebug` 通过 + `:app:testProDebugUnitTest` + `:app:testStdDebugUnitTest` + `:shared:desktopTest` + `:desktop:desktopTest` 全绿
- 截图基线随代码提交；UI 改动后跑 `:app:verifyRoborazziProDebug`，**基线变化必须在提交信息里说明原因**
- 自适应必须走 Navigation 3 `SceneStrategy`，**不用** `ListDetailPaneScaffold` / `SupportingPaneScaffold`（adaptive skill 的硬规则）
- 双窗格下详情页**不显示返回箭头**
- Compose 依赖一律显式坐标（`libs.compose.multiplatform.*`），不用已废弃的 `compose.material3` DSL
- 新依赖进 `gradle/libs.versions.toml`，不内联版本号；首次引入不能加 `--offline`
- 文案/图标一律 `stringResource(Res.string.x)` / `painterResource(Res.drawable.x)`；资源访问器是 `Res` 的扩展属性，**必须按名 import**（`import top.cyixlq.cymusic.resources.x`）；`painterResource` 用 `org.jetbrains.compose.resources` 的那个
- 新文案只加在 `shared/src/commonMain/composeResources/values/strings.xml`；格式化只认 `%1$s`/`%1$d`，**不认 `%%`**
- 中文注释与周围保持一致；包名 `top.cyixlq.cymusic`

## Review Focus

按 spec §5.2 / §5.3 / §5.7.2 与 §7 推导，第二批最容易被忽略、出错代价最高的五处：

1. **手机单栏被三栏改造带崩**：`ListDetailSceneStrategy` 在 `paneCount <= 1` 时返回 null（源码 `ListDetailSceneStrategy.kt:191-195`），窄屏因此走普通单页。若误把 `shouldHandleSinglePaneLayout` 设成 true，手机端会变成 Material3 scaffold 接管单栏，返回栈语义与现在完全不同。Task 2 必须验证手机窄屏行为不变。
2. **卡片玻璃失去折射源**：`drawBackdrop` 需要 `layerBackdrop` 作用域里真的画了内容才有东西可折射。把 `PlayerCard` 上移后，若壳层只包了背景色，玻璃会退化成纯磨砂。Task 4 必须目视确认能看到列表内容透过卡片。
3. **卡片遮住导航区**：卡片必须落在 `NavigationSuiteScaffold` 的**内容区**内，不能覆盖左侧 rail / 底部栏。Task 4 的宽窗口截图必须看卡片左边缘与 rail 的关系。
4. **`UiMessage` 的 id 冲突**：`MineViewModel` 用自增 id 还是时间戳决定 Sonner 的去重行为。用重复 id 会让新消息覆盖旧消息；id 不单调会让 `consumeMessage(id)` 删错条目。Task 6 必须有测试锁定「两条相同文案的提示是两条」。
5. **`openAsDetail` 把搜索页弹掉**：从搜索结果点歌单必须走 `openAsChild`（保留搜索页），从首页点歌单才走 `openAsDetail`。Task 3 的调用点清单必须逐处对照，写错一处就是「返回时搜索词丢失」。

---

## 文件结构

**新增**

| 文件 | 职责 |
|---|---|
| `shared/.../ui/UiMessage.kt` | 提示消息模型（id / StringResource / args / type） |
| `shared/.../ui/SonnerToaster.kt` | `Toaster` 的 Sonner 实现（持有 `ToasterState` + 进程级 scope） |
| `shared/.../ui/widget/DetailPlaceholder.kt` | 第三栏空态占位 |

**修改**

| 文件 | 改动 |
|---|---|
| `shared/.../navgation/AppNav.kt` | SceneStrategy 替换、壳层 backdrop、全局卡片、Sonner 宿主、导航区条件 |
| `shared/.../navgation/LocalNavController.kt` | 加 `openAsDetail` / `openAsChild` |
| `shared/.../navgation/Route.kt` | 删除 `isFullScreen()`（被新条件取代） |
| `shared/.../ui/home/HomeScreen.kt` | 移除 `PlayerCard`，改用 `openAsDetail` |
| `shared/.../ui/widget/PlayerCard.kt` | 展开态元素：添加歌单 + 评论 + 上一首 + 下一首 |
| `shared/.../ui/widget/{MiniPlayerScaffold,PlayerScaffold}.kt` | 移除卡片渲染与预留高度 |
| `shared/.../ui/search/SearchScreen.kt` | 去掉 `MiniPlayerScaffold`，改 `openAsChild` |
| `shared/.../ui/mylist/MineViewModel.kt` | 去 `Toaster`，暴露 `messages: StateFlow<List<UiMessage>>` |
| `shared/.../ui/mylist/MinePage.kt` | 订阅 `messages` 交 Sonner |
| `shared/.../ui/AppUiServices.kt` | 删除 `UiServices`；`Toaster` 改收 `StringResource`（第一批已改，确认无 `UiServices` 残留） |
| `shared/.../ui/AppViewModel.kt` | 删除 `(AppDependencies, UiServices)` 重载 |
| `app/.../AndroidApp.kt` | 删除 `Toast.makeText` 实现，改注入 `SonnerToaster` |
| `desktop/.../Main.kt` | 删除 `DesktopPlayerBar` 调用，注入 `SonnerToaster` |
| `desktop/.../ui/DesktopPlayerBar.kt` | **删除**（被全局卡片取代） |
| `gradle/libs.versions.toml`、`NOTICE` | `sonner` 0.3.9 |

---

### Task 1: 引入 Sonner 并建立提示模型

**Files:**
- Modify: `gradle/libs.versions.toml`
- Modify: `NOTICE`
- Create: `shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/UiMessage.kt`
- Test: `shared/src/commonTest/kotlin/top/cyixlq/cymusic/ui/UiMessageTest.kt`

**Interfaces:**
- Produces:
  - `data class UiMessage(val id: Long, val res: StringResource, val args: List<Any> = emptyList(), val type: MessageType = MessageType.NORMAL)`
  - `enum class MessageType { NORMAL, SUCCESS, INFO, WARNING, ERROR }`
  - `fun UiMessage.toToast(): Toast`（Sonner 的 `Toast` 类型）

- [ ] **Step 1: 加依赖**

`gradle/libs.versions.toml`：
```toml
[versions]
sonner = "0.3.9"

[libraries]
sonner = { module = "io.github.dokar3:sonner", version.ref = "sonner" }
```

`shared/build.gradle.kts` 的 `commonMain.dependencies` 加：
```kotlin
implementation(libs.sonner)
```

**必须锁 0.3.9**：0.4.0/0.5.0 由 Kotlin 2.4.x 编译，与项目 2.3.10 有元数据兼容风险。

`NOTICE` 追加：
```
Compose Sonner
Copyright 2024 dokar3
Licensed under the Apache License, Version 2.0.
https://github.com/dokar3/compose-sonner
```

- [ ] **Step 2: 写失败测试**

```kotlin
package top.cyixlq.cymusic.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.import_done
import top.cyixlq.cymusic.resources.import_playlist_failed

class UiMessageTest {

    @Test
    fun messagesWithDifferentIdsAreDistinct() {
        // 两条相同文案的提示必须是两条，不能被去重成一条
        val a = UiMessage(id = 1L, res = Res.string.import_done, args = listOf(3))
        val b = UiMessage(id = 2L, res = Res.string.import_done, args = listOf(3))
        assertNotEquals(a, b)
    }

    @Test
    fun messageCarriesResourceAndArgs() {
        val m = UiMessage(id = 7L, res = Res.string.import_playlist_failed)
        assertEquals(Res.string.import_playlist_failed, m.res)
        assertEquals(emptyList(), m.args)
        assertEquals(MessageType.NORMAL, m.type)
    }
}
```

- [ ] **Step 3: 运行确认失败**

Run: `./gradlew.bat :shared:desktopTest --tests "top.cyixlq.cymusic.ui.UiMessageTest" --console=plain`
Expected: FAIL，`unresolved reference: UiMessage`

- [ ] **Step 4: 实现 `UiMessage.kt`**

```kotlin
package top.cyixlq.cymusic.ui

import org.jetbrains.compose.resources.StringResource
import top.cyixlq.cymusic.ui.res.MessageType

/**
 * 一条待展示的提示。
 *
 * ViewModel 只负责「产生」提示，不负责「弹出」——`StringResource` 是普通对象，
 * ViewModel 可以安全持有；真正的解析（`getString`，挂起函数）与展示由 UI 层的
 * Sonner 完成。
 *
 * [id] 必须唯一且单调递增：Sonner 用它做去重与 dismiss 定位，重复 id 会让
 * 新消息覆盖旧消息，`consumeMessage(id)` 也会删错条目。
 */
data class UiMessage(
    val id: Long,
    val res: StringResource,
    val args: List<Any> = emptyList(),
    val type: MessageType = MessageType.NORMAL,
)
```

`MessageType` 放在 `top.cyixlq.cymusic.ui.res` 包（与 `ResourceLabels` 同包，避免 `ui` 包过载）：
```kotlin
package top.cyixlq.cymusic.ui.res

/** 提示的语义类型，映射到 Sonner 的 `ToastType`。 */
enum class MessageType { NORMAL, SUCCESS, INFO, WARNING, ERROR }
```

- [ ] **Step 5: 运行确认通过**

Run: `./gradlew.bat :shared:desktopTest --tests "top.cyixlq.cymusic.ui.UiMessageTest" --console=plain`
Expected: PASS（2 tests）

- [ ] **Step 6: 提交**

```bash
git add gradle/libs.versions.toml NOTICE shared/build.gradle.kts \
        shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/UiMessage.kt \
        shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/res/MessageType.kt \
        shared/src/commonTest/kotlin/top/cyixlq/cymusic/ui/UiMessageTest.kt
git commit -m "feat(ui): 引入 compose-sonner 0.3.9 与 UiMessage 提示模型"
```

---

### Task 2: 三栏 SceneStrategy + 常驻占位哨兵

**为什么不能用 `detailPlaceholder`（已实测源码，必须知道）**

`ListDetailSceneStrategy.calculateScene` 在 `scene.currentScaffoldValue.paneCount <= 1`
时直接返回 null（`ListDetailSceneStrategy.kt:191-195`），而 `paneCount` 只统计
**非 Hidden** 的窗格（`ListDetailSceneStrategyKt.paneCount`）。只有 `[Home]` 时
List 映射到 Secondary（展开）、Detail 映射到 Primary（**Hidden**），`paneCount == 1`
→ 策略返回 null → `ListDetailContent` 根本不组合 → `detailPlaceholder` 永远不渲染。

**结论：占位不能靠 `detailPlaceholder`，必须让第三栏始终有一个真实条目。**

**Files:**
- Modify: `shared/.../navgation/AppNav.kt`
- Modify: `shared/.../navgation/Route.kt`（加 `DetailPlaceholder` 路由）
- Create: `shared/.../ui/widget/DetailPlaceholder.kt`
- Modify: `shared/src/commonMain/composeResources/values/strings.xml`

**Interfaces:**
- Produces:
  - `Route.DetailPlaceholder`（`data object`，序列化需注册进 `routeSavedStateConfiguration`）
  - `@Composable fun DetailPlaceholder(modifier: Modifier = Modifier)`
  - `AppNav` 内 `rememberListDetailSceneStrategy<NavKey>(backNavigationBehavior = BackNavigationBehavior.PopUntilContentChange)`
  - 字符串 `detail_placeholder_title`

- [ ] **Step 1: 加占位文案**

`shared/src/commonMain/composeResources/values/strings.xml`：
```xml
<string name="detail_placeholder_title">从左侧选择一个歌单或榜单</string>
```

- [ ] **Step 2: 加占位路由**

`Route.kt` 追加：
```kotlin
    /**
     * 第三栏的空态哨兵。
     *
     * 宽屏下它常驻在首页之上，保证第三栏永远有内容可渲染——
     * `ListDetailSceneStrategy` 在只有一个窗格时返回 null，没有它占位永远不会显示。
     * 窄屏时由壳层移除（否则会变成一个空白整页）。
     */
    @Serializable
    data object DetailPlaceholder : Route()
```
并在 `AppNav.kt` 的 `routeSavedStateConfiguration` 里注册：
```kotlin
                subclass(Route.DetailPlaceholder::class, Route.DetailPlaceholder.serializer())
```

- [ ] **Step 3: 写占位组件**

`shared/.../ui/widget/DetailPlaceholder.kt`：
```kotlin
package top.cyixlq.cymusic.ui.widget

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.detail_placeholder_title
import top.cyixlq.cymusic.resources.outline_playlist_play_24

/** 第三栏的空态：没有选中任何歌单/榜单时显示。 */
@Composable
fun DetailPlaceholder(modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                painter = painterResource(Res.drawable.outline_playlist_play_24),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.size(56.dp),
            )
            Text(
                text = stringResource(Res.string.detail_placeholder_title),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
```

- [ ] **Step 4: 替换 SceneStrategy 并固定返回行为**

```kotlin
    // `PopUntilContentChange` 不能换成默认值 `PopUntilScaffoldValueChange`：
    // 后者按「窗格值是否变化」判断返回落点，而 [Home, Search] 与 [Home, Search, X]
    // 的窗格值相同（都是 Primary+Secondary 展开），于是一次返回会连弹两个条目，
    // 把搜索页连同查询词一起丢掉——正是 §4.5 要避免的。
    val listDetailStrategy = rememberListDetailSceneStrategy<NavKey>(
        backNavigationBehavior = BackNavigationBehavior.PopUntilContentChange,
    )
```

`Route.Home` 用 `listPane()`（`detailPlaceholder` 传占位组件，作为兜底）：
```kotlin
                    is Route.Home -> NavEntry(
                        key = key,
                        metadata = ListDetailSceneStrategy.listPane(
                            detailPlaceholder = { DetailPlaceholder() },
                        ),
                    ) { HomeScreen(tab = key.tab, onTabChange = onTabChange) }
```
`Route.DetailPlaceholder` 用 `detailPane()`：
```kotlin
                    is Route.DetailPlaceholder -> NavEntry(
                        key = key,
                        metadata = ListDetailSceneStrategy.detailPane(),
                    ) { DetailPlaceholder() }
```
`PlaylistDetail` / `MyPlaylistDetail` / `BoardDetail` / `Search` / `Settings` / `LocalMusic` /
`SongFilter` / `AddToPlaylist` / `BatchSongs` / `BatchSwitch` / `About` / `DesktopLyricSettings`
一律 `ListDetailSceneStrategy.detailPane()`。`Route.Player` 保持无 metadata。

- [ ] **Step 5: 壳层维护哨兵不变量**

`AppNav` 外层已有 `BoxWithConstraints`（Task 4 会加；本 Task 先加）：
```kotlin
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWide = maxWidth >= 840.dp   // Expanded 断点，与 Material3 双窗格阈值一致

        // 宽屏：保证首页之上至少有一个 detail 条目，否则策略返回 null、占位不显示。
        // 窄屏：移除哨兵，否则它会作为普通整页渲染成一片空白。
        // 只增删哨兵本身，绝不触碰其它条目。
        LaunchedEffect(isWide) {
            val hasDetail = backStack.any { it !is Route.Home && it !is Route.DetailPlaceholder }
            if (isWide && !hasDetail && backStack.none { it is Route.DetailPlaceholder }) {
                backStack.add(Route.DetailPlaceholder)
            } else if (!isWide) {
                while (backStack.lastOrNull() is Route.DetailPlaceholder) backStack.removeAt(backStack.lastIndex)
            }
        }
        ...
    }
```

**注意**：转屏/改窗口宽度时 `isWide` 变化触发该 effect。窄→宽且无选中：插入哨兵；
宽→窄且栈顶是哨兵：移除；宽→窄且栈顶是详情：保留详情（手机上它就是整页）。

- [ ] **Step 6: 编译 + 手机行为检查**

```powershell
./gradlew.bat :app:assembleDebug :shared:compileKotlinDesktop --console=plain
./gradlew.bat :app:testProDebugUnitTest --console=plain
./gradlew.bat :app:verifyRoborazziProDebug --console=plain
```
Expected: 编译通过、测试全绿。

**注意**：现有 `HomeScreenFormFactorScreenshotTest` **只渲染 `PlaylistsPage`，不渲染 `AppNav`**
（其 KDoc 自己写明），所以它的基线**证明不了**三栏行为。这个 Task 的布局正确性只能靠
Task 4 的桌面目视验证。不要在报告里写「基线零变化 ⇒ 三栏正确」。

- [ ] **Step 7: 提交**

```bash
git add shared/src/commonMain/kotlin/top/cyixlq/cymusic/navgation/ \
        shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/widget/DetailPlaceholder.kt \
        shared/src/commonMain/composeResources/values/strings.xml
git commit -m "feat(nav): 三栏改用 ListDetailSceneStrategy，用常驻占位哨兵保证第三栏不塌陷

detailPlaceholder 在只有 List 窗格时不可达（策略在 paneCount<=1 时返回 null），
因此改为在宽屏栈里常驻 Route.DetailPlaceholder。返回行为固定为
PopUntilContentChange，避免一次返回连弹两个条目。"
```

---

### Task 3: `openAsDetail` / `openAsChild` 与调用点

**Files:**
- Modify: `shared/.../navgation/LocalNavController.kt`
- Modify: `shared/.../navgation/AppNav.kt`（清掉 `isFullScreen`）
- Modify: `shared/.../ui/home/HomeScreen.kt:65-70,132-134`
- Modify: `shared/.../ui/search/SearchScreen.kt:240`
- Modify: `shared/.../ui/mylist/AddToPlaylistScreen.kt:68`
- Modify: `shared/.../ui/batch/BatchSongLauncher.kt:55`
- Modify: `shared/.../ui/widget/PlayerCard.kt:242`
- Test: `shared/src/commonTest/kotlin/top/cyixlq/cymusic/navgation/OpenPaneTest.kt`

**Interfaces:**
- Consumes: `LocalNavController`
- Produces:
  - `fun NavBackStack<NavKey>.openAsDetail(route: NavKey)` — 弹掉所有非 Home 条目后压入
  - `fun NavBackStack<NavKey>.openAsChild(route: NavKey)` — 弹掉所有整页路由（`Player`）后压入，保留其余
  - `LocalNavController.openAsDetail(route)` / `openAsChild(route)` 便捷入口（空栈安全）

- [ ] **Step 1: 写失败测试**

```kotlin
package top.cyixlq.cymusic.navgation

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import kotlin.test.Test
import kotlin.test.assertEquals

class OpenPaneTest {

    // NavBackStack 1.2.0 有 vararg 构造器：`NavBackStack(vararg T)`（已核实）。
    private fun stackOf(vararg keys: NavKey): NavBackStack<NavKey> = NavBackStack(*keys)

    @Test
    fun openAsDetailReplacesEverythingAboveHome() {
        val stack = stackOf(Route.Home(0), Route.PlaylistDetail("kw", "1"))
        stack.openAsDetail(Route.Settings)
        assertEquals(listOf(Route.Home(0), Route.Settings), stack.toList())
    }

    @Test
    fun openAsDetailAlsoClearsPlaceholderSentinel() {
        val stack = stackOf(Route.Home(0), Route.DetailPlaceholder)
        stack.openAsDetail(Route.PlaylistDetail("kw", "1"))
        assertEquals(listOf(Route.Home(0), Route.PlaylistDetail("kw", "1")), stack.toList())
    }

    @Test
    fun openAsChildKeepsCurrentDetail() {
        val stack = stackOf(Route.Home(0), Route.Search, Route.PlaylistDetail("kw", "1"))
        stack.openAsChild(Route.About)
        // 保留 Search 与 PlaylistDetail，只在其上压入
        assertEquals(4, stack.size)
        assertEquals(Route.About, stack.last())
    }

    @Test
    fun openAsChildPopsFullScreenPlayerFirst() {
        val stack = stackOf(Route.Home(0), Route.Player)
        stack.openAsChild(Route.AddToPlaylist)
        assertEquals(listOf(Route.Home(0), Route.AddToPlaylist), stack.toList())
    }
}
```

`NavBackStack` 1.2.0 的实际构造器（已核实 `navigation3-runtime-desktop-1.2.0.jar`）：
`NavBackStack()`, `NavBackStack(T...)`, `NavBackStack(SnapshotStateList<T>)`。
它实现 `java.util.List` + `KMutableList`，所以 `removeAt` / `add` / `last()` 都可用。

- [ ] **Step 2: 运行确认失败**

Run: `./gradlew.bat :shared:desktopTest --tests "top.cyixlq.cymusic.navgation.OpenPaneTest" --console=plain`
Expected: FAIL，`unresolved reference: openAsDetail`

- [ ] **Step 3: 实现**

`LocalNavController.kt`：
```kotlin
package top.cyixlq.cymusic.navgation

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey

/**
 * 全局导航栈。
 *
 * 两个入口的差别是本批次的核心语义（见 spec §4.5）：
 * - [openAsDetail]：从**内容页**（首页）点出来的页面 → **替换第三栏**。
 * - [openAsChild]：从**第三栏页面内部**再点出来的页面 → 在第三栏内**入栈**。
 *
 * 为什么由调用方声明而不是按路由类型自动判断：搜索页是第三栏内容，在搜索结果里
 * 点歌单若按「PlaylistDetail 是根级」就替换，会把搜索页连同查询词一起弹掉。
 * 语义取决于**点击发生在哪一层**，只有调用方知道。
 */
object LocalNavController {

    private var navBackStack: NavBackStack<NavKey>? = null

    fun set(backStack: NavBackStack<NavKey>) {
        navBackStack = backStack
    }

    fun get(): NavBackStack<NavKey>? = navBackStack

    /** 替换第三栏：先清掉首页之上的所有条目，再压入。 */
    fun openAsDetail(route: NavKey) {
        navBackStack?.openAsDetail(route)
    }

    /** 第三栏内入栈：保留当前第三栏内容，只清掉整页覆盖的路由。 */
    fun openAsChild(route: NavKey) {
        navBackStack?.openAsChild(route)
    }
}

/**
 * 替换第三栏。
 *
 * 从后往前找最后一个 `Route.Home`，删掉它之后的全部条目，再压入 [route]。
 * 栈里没有 Home（理论上不会发生）时退化为直接追加。
 *
 * **不要保留 `Route.DetailPlaceholder`**：宽屏下的哨兵由壳层的 `LaunchedEffect(isWide)`
 * 统一维护（Task 2 Step 5）。这里若把哨兵留着再压详情，第三栏会显示详情、
 * 返回后回到哨兵，语义正确但栈里多一条，`PopUntilContentChange` 的判定也跟着变复杂。
 * 统一让「替换 = 清空到 Home，只留新详情」，哨兵由壳层在需要时补回来。
 */
fun NavBackStack<NavKey>.openAsDetail(route: NavKey) {
    val homeIndex = indexOfLast { it is Route.Home }
    if (homeIndex >= 0) {
        while (size > homeIndex + 1) removeAt(lastIndex)
    }
    add(route)
}

/**
 * 第三栏内入栈。
 *
 * 只弹掉整页路由（当前只有 [Route.Player]）：从播放页打开任何页面都要先退出播放页，
 * 否则导航栈里会带着一个无窗格元数据的条目，场景计算不稳定。
 */
fun NavBackStack<NavKey>.openAsChild(route: NavKey) {
    while (lastOrNull() is Route.Player) removeAt(lastIndex)
    add(route)
}
```

- [ ] **Step 4: 改调用点**

| 文件:行 | 原 | 改 | 理由 |
|---|---|---|---|
| `HomeScreen.kt:67` | `nav?.add(Route.PlaylistDetail(...))` | `openAsDetail` | 内容页点出 |
| `HomeScreen.kt:70` | `nav?.add(Route.BoardDetail(...))` | `openAsDetail` | 内容页点出 |
| `HomeScreen.kt:132` | `nav?.add(Route.MyPlaylistDetail(id))` | `openAsDetail` | 内容页点出 |
| `HomeScreen.kt:133` | `nav?.add(Route.Settings)` | `openAsDetail` | 内容页点出 |
| `HomeScreen.kt:134` | `nav?.add(Route.LocalMusic)` | `openAsDetail` | 内容页点出 |
| `SearchScreen.kt:240` | `nav?.add(Route.PlaylistDetail(...))` | **`openAsChild`** | 搜索页在第三栏，必须保留查询词 |
| `AddToPlaylistScreen.kt:68` | `add(Route.AddToPlaylist)` | `openAsChild` | 从「我的」进的是内容页… |
| `BatchSongLauncher.kt:55` | `add(Route.BatchSongs(...))` | 按调用方区分 | 见下 |
| `SongFilterScreen.kt:65` | `openSongFilter(...)` 内部 `add` | `openAsChild` | 第三栏内部 |
| `BatchSongsScreen.kt:183` | 批量换源 `add` | `openAsChild` | 第三栏内部 |

**`BatchSongLauncher` 有两个入口**：从内容页（歌单操作行）进批量多选 → `openAsDetail`；
从第三栏详情页进 → `openAsChild`。实现时给 `openBatchSongs(...)` 加一个
`asChild: Boolean = false` 参数，或拆成两个函数——**不要**沿用同一个默认值，
否则其中一个入口的行为一定是错的。

**`AddToPlaylistScreen.kt:68` 需要先确认**：`AddToPlaylistScreen` 自己的返回按钮在
`onBack` 里 `add(Route.AddToPlaylist)`——这是从**歌曲菜单**（可能在任何层）打开「添加到歌单」
的辅助页。用 `openAsChild` 更安全：从内容页打开时栈是 `[Home]`，`openAsChild` 退化为
「直接 add」，与 `openAsDetail` 结果相同；从第三栏打开时正确保留上下文。

**注意** `HomeScreen.kt:133/134` 是「我的」页签里的入口——`MinePage` 是内容页（第一栏）的一部分，所以走 `openAsDetail`。

- [ ] **Step 5: `Player` 的打开语义**

`PlayerCard` 点卡片进播放页：播放页是整页路由，不是第三栏内容。`openAsChild` 会先弹掉栈顶的 `Player`（若已存在），再压入——语义正确。但更简单的是直接 `add(Route.Player)`，因为播放页自身没有窗格 metadata，不影响第三栏。

**裁决**：`PlayerCard` 保持 `add(Route.Player)` 不变（它是全屏推入，与第三栏无关）。只有「从播放页打开别的页面」才需要 `openAsChild` 的弹 Player 逻辑。

- [ ] **Step 6: 清掉 `isFullScreen` 并直接落最终条件**

删除 `AppNav.kt` 的 `private fun Route.isFullScreen()`，`showNavigation` 一步到位改成最终形态：

```kotlin
    // 只有播放页整页覆盖；其余页面都在三栏壳里，导航区常驻。
    // 窄屏同样适用——设置/关于/本地音乐不再是独占整页，只是被压在第三栏。
    val showNavigation =
        backStack.any { it is Route.Home } && backStack.lastOrNull() !is Route.Player
```

**不要**在中间提交里留下「播放页也显示导航区」的退化状态——Task 4 的桌面目视会在这之上叠加卡片，
带着两个缺陷一起排查。Task 5 的 Step 1 只需确认这里没有被改回去。

- [ ] **Step 7: 跑测试**

Run:
```powershell
./gradlew.bat :shared:desktopTest --tests "top.cyixlq.cymusic.navgation.OpenPaneTest" --console=plain
./gradlew.bat :app:testProDebugUnitTest :app:testStdDebugUnitTest --console=plain
```

Expected: 新测试 PASS；既有测试全绿。

- [ ] **Step 8: 提交**

```bash
git add shared/src/commonMain/kotlin/top/cyixlq/cymusic/navgation/ \
        shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/home/HomeScreen.kt \
        shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/search/SearchScreen.kt \
        shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/mylist/AddToPlaylistScreen.kt \
        shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/batch/BatchSongLauncher.kt \
        shared/src/commonTest/kotlin/top/cyixlq/cymusic/navgation/OpenPaneTest.kt
git commit -m "feat(nav): 用 openAsDetail/openAsChild 表达第三栏的替换与入栈"
```

---

### Task 4: 壳层重构 + 全局卡片

**Files:**
- Modify: `shared/.../navgation/AppNav.kt`（壳层 Column → Box + layerBackdrop + 全局卡片）
- Modify: `shared/.../ui/widget/PlayerCard.kt`（展开态元素）
- Modify: `shared/.../ui/widget/{MiniPlayerScaffold,PlayerScaffold}.kt`（移除卡片）
- Modify: `shared/.../ui/home/HomeScreen.kt`（移除卡片）
- Modify: `shared/.../ui/search/SearchScreen.kt`（去 MiniPlayerScaffold）
- Modify: `desktop/.../Main.kt`（删除 `DesktopPlayerBar`）
- Delete: `desktop/.../ui/DesktopPlayerBar.kt`

**Interfaces:**
- Consumes: `DetailPlaceholder`、`openAsDetail`/`openAsChild`（Task 2/3）
- Produces:
  - `LocalGlobalPlayerBar`（`staticCompositionLocalOf<Dp>`，值 = 卡片实际占高，无歌时为 `0.dp`）
  - `PlayerCard(backdrop: Backdrop, compact: Boolean, modifier: Modifier)`（加 `compact` 参数）

- [ ] **Step 1: `PlayerCard` 加 `compact` 与展开态元素**

`PlayerCard` 当前固定一行：封面 + 歌名/歌手 + 播放 + 队列。改为：

```kotlin
@Composable
fun PlayerCard(
    backdrop: Backdrop,
    compact: Boolean,
    modifier: Modifier = Modifier,
)
```

`compact == true`（< 600dp）：保持现状（封面环形进度 + 歌名/歌手 + 播放 + 队列）。
`compact == false`：顺序照 spec §5.3 与参考图 1：

```
[封面(环形进度)] [歌名/歌手] [添加到歌单] [评论] ——弹性空隙—— [播放模式] [上一首] [播放/暂停] [下一首] [队列]
```

- **进度：不加滑块，用封面那一圈的环形进度**（`PlayerArtworkWithProgress` 已有，保持）。
  用户明确要求与 Android 端一致，不做可拖动进度条。
- 播放模式按钮：`PlayModeToggleButton(mode = state.playMode, onClick = playbackUi::togglePlaybackMode)`
  ——删除 `DesktopPlayerBar` 后这是桌面端唯一常驻的模式入口。
- 添加到歌单：`LocalSongActionHost.current.openAddToPlaylist(listOf(song))`
- 评论：打开共享 `CommentSheet(song, onDismiss)`
- 上一首/下一首：`playbackUi.skipToPrevious()` / `skipToNext()`
- 图标：`Res.drawable.baseline_add_circle_outline_24`、`Res.drawable.ic_comment_24`、
  `Res.drawable.previous`、`Res.drawable.next`
- **不做**点赞/收藏；不做数字计数

评论弹层放在 `PlayerCardContent` 内部：
```kotlin
var showComments by remember { mutableStateOf(false) }
...
if (showComments && currentSong != null) {
    CommentSheet(song = currentSong, onDismiss = { showComments = false })
}
```

- [ ] **Step 2: 壳层重构**

`AppNav` 的 `NavigationSuiteScaffold { Column { HomeTopBar; NavDisplay } }` 改为：

```kotlin
    // 内容层要能被全局播放卡片的玻璃折射，所以 backdrop 必须包住 NavDisplay。
    // 这是把卡片从各页面提上来的核心收益：页面里的 backdrop 只能折射自己那一屏。
    val backgroundColor = MaterialTheme.colorScheme.background
    val backdrop = rememberLayerBackdrop {
        drawRect(backgroundColor)
        drawContent()
    }
    val playbackState by LocalPlaybackUi.current.state.collectAsStateWithLifecycle()
    val currentPlayInfo = playbackState.currentPlayInfo

    NavigationSuiteScaffold(
        modifier = Modifier.fillMaxSize(),
        state = navState,
        navigationItems = { /* 不变 */ },
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(backdrop),
            ) {
                if (showNavigation) {
                    HomeTopBar(tab = currentTab, onSearch = { LocalNavController.openAsChild(Route.Search) })
                }
                NavDisplay<NavKey>( /* 不变 */ )
            }
            // 全局唯一的迷你播放卡片：叠在内容之上，能折射列表内容。
            // 播放页整页覆盖时不显示（它自己有完整控件）。
            if (currentPlayInfo != null && backStack.lastOrNull() !is Route.Player) {
                PlayerCard(
                    backdrop = backdrop,
                    compact = !isWideWindow(),  // 见 Step 3
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                )
            }
        }
    }
```

- [ ] **Step 3: 宽度判定**

在 `AppNav` 外层用 `BoxWithConstraints` 取 `maxWidth`，`maxWidth < 600.dp` 即 compact：

```kotlin
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val compact = maxWidth < 600.dp
        NavigationSuiteScaffold(...) {
            Box(...) {
                ...
                PlayerCard(backdrop = backdrop, compact = compact, ...)
            }
        }
    }
```

- [ ] **Step 4: 页面侧不再渲染卡片**

- `HomeScreen.kt`：删除 `PlayerCard(...)` 调用与相关 import；`bottomBarHeight` 改为读 `LocalGlobalPlayerBar.current`。
- `MiniPlayerScaffold.kt`：删除 `bottomBar` 里的 `PlayerCard` 与 `playerNavigationBarInsets` 参数；`SearchScreen` 的调用点一并改。
- `PlayerScaffold.kt`：两处 `PlayerCard(...)` 删除；`contentBottomPadding` 默认值改为 `LocalGlobalPlayerBar.current`。
- `FloatingToolbarPlayerScaffold`：同上。

**`LocalGlobalPlayerBar` 定义**（放 `PlayerScaffold.kt` 顶部）：
```kotlin
/**
 * 全局播放卡片当前占用的高度；没有歌在播时为 0dp。
 *
 * 页面用它给自己列表的底部预留空间，避免最后一项被卡片盖住。
 * 由 `AppNav` 壳层提供——页面不再自己知道卡片是否存在。
 */
val LocalGlobalPlayerBar = staticCompositionLocalOf { 0.dp }
```

`AppNav` 里 provide：
```kotlin
val playerBarHeight = if (currentPlayInfo != null && backStack.lastOrNull() !is Route.Player) {
    PLAYER_CARD_RESERVED_HEIGHT
} else 0.dp
CompositionLocalProvider(LocalGlobalPlayerBar provides playerBarHeight) { ... }
```

- [ ] **Step 5: 删除桌面 `DesktopPlayerBar`**

`Main.kt`：删除 `DesktopPlayerBar(...)` 调用与 import；`AppCapabilities.hostProvidesPlayerBar` 改为 `false`（全局卡片由共享壳层渲染）。
删除文件 `desktop/.../ui/DesktopPlayerBar.kt`。
`AppUiServices.kt` 的 `hostProvidesPlayerBar` KDoc 更新为「已由全局卡片取代，恒 false，字段保留一个版本后删除」。

**能力对账（删除前后必须逐项确认）**

| `DesktopPlayerBar` 提供 | 删除后由谁提供 |
|---|---|
| 曲目信息 + 点击进播放页 | 卡片（已有） |
| 上一首 / 播放暂停 / 下一首 | 卡片展开态（Task 4 Step 1） |
| 进度 | **环形进度**（封面一圈，与 Android 一致；不可拖动） |
| 播放模式 | 卡片展开态（`PlayModeToggleButton`） |
| 播放列表弹层 | 卡片现有队列按钮 → `PlayListSheet` |
| `startupError` 行 | **Sonner 提示**（见下） |

**`startupError` 的落地**：`DesktopPlaybackHost.startupError` 不再画在播放条里，
改为由桌面入口观察到后 `toaster.show(...)`。去重规则按用户要求：

```kotlin
// 一首歌播放失败只弹一次；自动切歌后下一首仍失败则再弹一次；播放成功不弹。
// key 用 songKey（平台:ID），播放成功时清空，因此同一首歌重播失败会再弹。
var lastErrorSongKey: String? = null
LaunchedEffect(state.currentPlayInfo?.songKey, state.errorMessage, startupError) {
    val message = startupError ?: state.errorMessage?.takeIf { it.isNotBlank() }
    val key = state.currentPlayInfo?.songKey
    if (message != null && key != null && key != lastErrorSongKey) {
        lastErrorSongKey = key
        LocalToaster.current.show(message)
    } else if (message == null && state.isPlaying) {
        lastErrorSongKey = null   // 播放成功：重置，允许下次再提示
    }
}
```

`startupError`（VLC 加载失败）没有 songKey，用固定 key `"__startup__"` 走同一套逻辑，
保证只弹一次。

**注意**：删掉 `DesktopPlayerBar` 后桌面端靠全局卡片提供播放控件——Task 4 的验证必须包含桌面启动目视。

- [ ] **Step 6: 跑测试与基线**

Run:
```powershell
./gradlew.bat :app:testProDebugUnitTest :app:testStdDebugUnitTest :shared:desktopTest :desktop:desktopTest --console=plain
./gradlew.bat :app:verifyRoborazziProDebug --console=plain
```

Expected: 全绿。**基线必然变化**（卡片换了容器与位置），逐张确认后 `recordRoborazziProDebug` 重新录制，并在提交信息里写明「全局卡片上移导致布局变化」。

- [ ] **Step 7: 桌面目视**

Run: `./gradlew.bat :desktop:run`，确认：
1. 卡片出现在窗口底部、**不覆盖左侧导航 rail**
2. 卡片能看到列表内容透过（液态玻璃折射）
3. 播放控制可用（`DesktopPlayerBar` 删除后靠卡片）
4. 宽窗口下卡片有添加歌单/评论/上一首/下一首

- [ ] **Step 8: 提交**

```bash
git add -A
git commit -m "feat(ui): 迷你播放卡片上移为全局组件，桌面删除 DesktopPlayerBar

卡片由 AppNav 壳层唯一渲染，backdrop 包住整个 NavDisplay 供液态玻璃折射。
宽窗口（>=600dp）展示添加歌单/评论/上一首/下一首；窄屏保持原布局。
Roborazzi 基线更新：卡片容器与位置变化。"
```

---

### Task 5: 导航区条件与搜索页收尾

**Files:**
- Modify: `shared/.../navgation/AppNav.kt`
- Modify: `shared/.../ui/search/SearchScreen.kt`

**Interfaces:**
- Consumes: Task 2/3/4 的成果
- Produces: 无新接口

- [ ] **Step 1: 导航区条件收敛**

`AppNav` 里 `showNavigation` 改为：

```kotlin
    // 只有播放页是整页覆盖；其余页面都在三栏壳里。
    // 窄屏同样适用——设置/关于/本地音乐不再是「独占整页」，它们只是被压在第三栏，
    // 导航区常驻让用户随时能切页签（这是有意的产品一致化，见 spec §5.2）。
    val showNavigation = backStack.any { it is Route.Home } && backStack.lastOrNull() !is Route.Player
```

- [ ] **Step 2: 搜索页去掉全屏痕迹**

`SearchScreen.kt`：
- 去掉 `MiniPlayerScaffold` 包裹（Task 4 已改，确认无残留）
- 返回按钮：`isDetailPane()` 为真时不显示（与歌单详情一致）
```kotlin
    AppToolBar(
        title = ...,
        onBack = onBack,
        showBackButton = !isDetailPane(),
    )
```
若搜索页用的是自绘顶栏（当前是自绘 `Row` + `IconButton`），则把返回按钮改成条件渲染：
```kotlin
    if (!isDetailPane()) {
        IconButton(onClick = onBack) { /* 返回图标 */ }
    }
```

- [ ] **Step 3: 详情页返回箭头复核**

三个详情页（`PlaylistDetailScreen` / `MyPlaylistDetailScreen` / `BoardDetailScreen`）已有
`showBackButton = !isDetailPane()`，`DetailPlaceholder` 无返回。新进第三栏的
设置类页面也要加同样的判断——`SettingsScreen`、`AboutScreen`、`LocalMusicScreen`、
`DesktopLyricSettingsScreen`、`AddToPlaylistScreen`、`BatchSongsScreen`、`BatchSwitchScreen`、
`SongFilterScreen`。

**裁决**：这些页面的 `AppToolBar` 都改成 `showBackButton = !isDetailPane()`。
`isDetailPane()` 读的是 `LocalListDetailSceneScope`，在 `ListDetailSceneStrategy` 下同样可用。

- [ ] **Step 4: 跑测试**

Run:
```powershell
./gradlew.bat :app:testProDebugUnitTest :app:testStdDebugUnitTest :shared:desktopTest :desktop:desktopTest --console=plain
./gradlew.bat :app:verifyRoborazziProDebug --console=plain
```

Expected: 全绿；基线可能因返回箭头消失而变化，逐张确认。

- [ ] **Step 5: 提交**

```bash
git add -A
git commit -m "feat(nav): 导航区常驻、第三栏页面不显示返回箭头

只有播放页整页覆盖。窄屏同样常驻导航区——设置等页面不再独占整页，
只是被压在第三栏。"
```

---

### Task 6: `MineViewModel` 去 `Toaster`，接 Sonner

**Files:**
- Modify: `shared/.../ui/mylist/MineViewModel.kt`
- Modify: `shared/.../ui/mylist/MinePage.kt`
- Create: `shared/.../ui/SonnerToaster.kt`
- Modify: `shared/.../ui/AppUiServices.kt`（删 `UiServices`）
- Modify: `shared/.../ui/AppViewModel.kt`（删双参重载）
- Modify: `app/.../AndroidApp.kt`
- Modify: `desktop/.../Main.kt`
- Modify: `shared/.../navgation/AppNav.kt`（挂 `Toaster`）
- Test: `shared/src/commonTest/kotlin/top/cyixlq/cymusic/ui/mylist/MineViewModelMessagesTest.kt`

**Interfaces:**
- Consumes: `UiMessage`（Task 1）
- Produces:
  - `MineViewModel.messages: StateFlow<List<UiMessage>>`
  - `MineViewModel.consumeMessage(id: Long)`
  - `@Composable fun SonnerToaster(modifier: Modifier = Modifier)` — 渲染 `Toaster` 并内部 provide `LocalToaster`

- [ ] **Step 1: 写失败测试**

```kotlin
package top.cyixlq.cymusic.ui.mylist

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MineViewModelMessagesTest {

    @Test
    fun failedImportEmitsOneMessage() = runTest {
        val vm = MineViewModel(
            library = FakeLibrary(),
            importer = FakeImporter(fails = true),
        )
        vm.importPlaylist("bad-link") { }
        assertEquals(1, vm.messages.value.size)
    }

    @Test
    fun consumingByIdRemovesOnlyThatMessage() = runTest {
        val vm = MineViewModel(library = FakeLibrary(), importer = FakeImporter(fails = true))
        vm.importPlaylist("bad") { }
        vm.importPlaylist("bad2") { }
        val first = vm.messages.value.first().id
        vm.consumeMessage(first)
        assertEquals(1, vm.messages.value.size)
        assertTrue(vm.messages.value.none { it.id == first })
    }
}
```

`FakeLibrary` / `FakeImporter`：按 `LibraryStore` / `PlaylistImporter` 接口实现最小桩，
失败分支让 `fetchAllSongs` 返回空列表。

- [ ] **Step 2: 运行确认失败**

Run: `./gradlew.bat :shared:desktopTest --tests "top.cyixlq.cymusic.ui.mylist.MineViewModelMessagesTest" --console=plain`
Expected: FAIL，`unresolved reference: messages`

- [ ] **Step 3: 改 `MineViewModel`**

- 删除 `private val toaster: Toaster = NoopToaster` 构造参数。
- 增加：
```kotlin
    private val _messages = MutableStateFlow<List<UiMessage>>(emptyList())
    /** 待展示的提示。UI 层订阅后交给 Sonner，展示完回调 [consumeMessage]。 */
    val messages: StateFlow<List<UiMessage>> = _messages.asStateFlow()

    private val nextMessageId = atomicLong(0L)

    private fun emit(res: StringResource, vararg args: Any) {
        _messages.update { it + UiMessage(id = nextMessageId.incrementAndGet(), res = res, args = args.toList()) }
    }

    fun consumeMessage(id: Long) {
        _messages.update { list -> list.filterNot { it.id == id } }
    }
```
`atomicLong` 用 `kotlinx.atomicfu` 或 `java.util.concurrent.atomic.AtomicLong`——**shared 是 KMP**，
`AtomicLong` 在 commonMain 不可用。**裁决**：用 `MutableStateFlow` 的 `update` 保证线程安全，
id 用 `_messages.value.size` 加时间无关的单调计数改成一个 `var` 由 `update` 内部读改写：
```kotlin
    private var nextId = 0L
    private fun emit(res: StringResource, vararg args: Any) {
        _messages.update { list ->
            nextId += 1
            list + UiMessage(id = nextId, res = res, args = args.toList())
        }
    }
```
`update` 是 CAS 循环，`nextId` 的读改写在闭包内不保证原子——**更稳的写法**：
```kotlin
    private val _nextId = MutableStateFlow(0L)
    private fun emit(res: StringResource, vararg args: Any) {
        val id = _nextId.value + 1
        _nextId.value = id
        _messages.update { it + UiMessage(id = id, res = res, args = args.toList()) }
    }
```
`emit` 只在 `viewModelScope` 内调用，单线程（Main），无并发。

- 4 处 `toaster.showResource(...)` 改成 `emit(Res.string.xxx, ...)`：
  `import_playlist_invalid`、`import_playlist_failed`（两处）、`import_done`。

- [ ] **Step 4: 改 `MinePage`**

```kotlin
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val toaster = LocalToaster.current

    // Sonner 的去重与 dismiss 都按 id；展示完回调 consumeMessage 把消息移出列表。
    // `getString` 是挂起函数（读 .cvr 走 IO），在 LaunchedEffect 里调用。
    LaunchedEffect(messages) {
        messages.forEach { message ->
            toaster.showRes(message.res, *message.args.toTypedArray())
            viewModel.consumeMessage(message.id)
        }
    }
```

**`LocalResourceEnvironment` 在 compose-resources 1.13.0 里不存在**（已核实 jar：
只有 `LocalComposeEnvironment`，类型是 `ComposeEnvironment`，不是 `ResourceEnvironment`）。
所以不要在 UI 层自己调 `getString(environment, …)`——直接用 `Toaster.showRes`，
它内部的 `getString(res, *args)` 走默认环境（`ResourceEnvironmentKt.getString` 的
单参重载），这一条已在第一批 Task 9 验证过可用。

- [ ] **Step 5: `SonnerToaster`**

**sonner 0.3.9 的实际 API（已从 `sonner-desktop-0.3.9.jar` 核实）**：

- 包名是 **`com.dokar.sonner`**，不是 `dev.dokar3.sonner`。
- `ToasterState(scope: CoroutineScope, onDismissed: ((Toast) -> Unit)? = null)` —— 构造时要作用域。
- `state.show(message: String, …)` / `state.show(toast: Toast)` / `state.dismiss(id)`。
- `rememberToasterState()` 在 `ToasterKt` 里（`javap` 未列出，按 README 的用法直接调用；
  若不可用就 `remember { ToasterState(scope) }`）。

```kotlin
package top.cyixlq.cymusic.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dokar.sonner.Toaster
import com.dokar.sonner.ToasterState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString

/**
 * Sonner 提示宿主。
 *
 * 放在 `AppNav` 壳层、与全局播放卡片同层，因此任何页面（含第三栏）都能看到提示。
 * 底部预留全局卡片的高度，避免提示被卡片盖住。
 *
 * **作用域必须是进程级**：`Toaster` 会被 ViewModel 长期持有（`MineViewModel` 在
 * Activity 的 ViewModelStore 里），`rememberCoroutineScope()` 会在转屏后取消，
 * 导致提示静默消失——第一批 Task 9 踩过这个坑。
 */
@Composable
fun SonnerToaster(
    playerBarHeight: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
) {
    val scope = remember { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }
    val state = remember(scope) { ToasterState(scope) }
    val toaster = remember(state, scope) {
        object : Toaster {
            // 注意：这里的 `Toaster` 是本项目 `top.cyixlq.cymusic.ui.Toaster` 接口，
            // 与 sonner 的 `com.dokar.sonner.Toaster` composable 同名——不要混淆。
            override fun show(message: String) = state.show(message)
            override fun showRes(res: StringResource, vararg args: Any) {
                scope.launch { state.show(getString(res, *args)) }
            }
        }
    }
    CompositionLocalProvider(LocalToaster provides toaster) {
        Toaster(
            state = state,
            modifier = modifier.padding(bottom = playerBarHeight),
            alignment = Alignment.BottomCenter,
        )
    }
}
```

**命名冲突提醒**：项目自己的 `Toaster` 接口（`ui/AppUiServices.kt`）与 sonner 的
`Toaster` composable 同名。`SonnerToaster.kt` 里必须 `import com.dokar.sonner.Toaster as SonnerToasterUi`
别名导入，否则匿名对象与 composable 调用会解析到错误的类型。

- [ ] **Step 6: 删除 `UiServices` 与双参 `appViewModel`**

- `AppUiServices.kt`：删除 `data class UiServices`（`playback` 字段无任何使用）。
- `AppViewModel.kt`：删除 `(AppDependencies, UiServices)` 重载与 `LocalToaster` 的读取。
- `MinePage` 的 `appViewModel { deps, ui -> ... }` 改成 `appViewModel { deps -> MineViewModel(deps.library, deps.playlistImporter) }`。

- [ ] **Step 7: 两端注入**

`AndroidApp.kt`：删除 `Toast.makeText` 的 `Toaster` 实现与 `ToastScope`，
改为在 `AppNav` 外层调用 `SonnerToaster()`（或在 `AppNav` 内部统一挂——见 Step 8）。
`Main.kt`：同上；桌面端原本没有 `Toaster`，现在由 `SonnerToaster` 提供。

**裁决**：`SonnerToaster()` 放在 `AppNav` 内部（壳层顶部），两端入口不需要各自挂——
这样 Android 与桌面自动一致，`LocalToaster` 的 provide 也收在共享层。

- [ ] **Step 8: 挂载**

**渲染位置很重要（reviewer 指出的真问题）**：`Toaster` 的 UI 若画在
`NavigationSuiteScaffold` **外层**，会落在窗口底部、压住底部导航栏。
`NavigationSuiteScaffold` 把内容区收缩到导航栏之上，所以提示面必须画在**内容区内部**，
与全局卡片同层。

因此拆成两半：

1. **Provider 在壳层根部**（`LocalToaster` 必须是 `NavDisplay` 的祖先）：
```kotlin
    SonnerToasterProvider(playerBarHeight = ...) {
        BoxWithConstraints { ... NavigationSuiteScaffold(...) { Box { Column{...}; PlayerCard(...) } } }
    }
```
2. **渲染面在内容 `Box` 里**，与 `PlayerCard` 并列：
```kotlin
        Box(modifier = Modifier.fillMaxSize()) {
            Column(...) { HomeTopBar; NavDisplay }
            PlayerCard(...)
            SonnerToasterSurface(modifier = Modifier.align(Alignment.BottomCenter))
        }
```

`SonnerToasterSurface` 通过 `LocalSonnerState`（壳层 provide）拿到 `ToasterState`，
用 `com.dokar.sonner.Toaster(state = …)` 渲染。这样：
- `LocalToaster` 对所有页面可见（祖先链完整）
- 提示面不盖导航栏（在收缩后的内容区里）
- 提示面在卡片之上还是之下由 `align` 与绘制顺序决定——放在 `PlayerCard` **之后**，
  因此提示浮在卡片上方（视觉上更合适，卡片是常驻而提示是瞬时的）

**若实现者发现 `Toaster` 的 `alignment` 与内容区收缩叠加后仍有偏移**，
退路是把 `SonnerToasterSurface` 也放进 `Column` 的 content 区并用 `Box` 叠层，
但不要在 `NavigationSuiteScaffold` 外层渲染它。

- [ ] **Step 9: 跑测试**

Run:
```powershell
./gradlew.bat :app:testProDebugUnitTest :app:testStdDebugUnitTest :shared:desktopTest :desktop:desktopTest --console=plain
```

Expected: 全绿。`MineViewModelMessagesTest` 通过；既有 `MineViewModel` 相关测试若因构造参数变化失败，一并修改（去掉 `toaster` 实参）。

- [ ] **Step 10: 提交**

```bash
git add -A
git commit -m "feat(ui): 提示改用 Sonner，ViewModel 不再直接弹 Toast

MineViewModel 去 Toaster 构造参数，改暴露 UiMessage 流；UI 层订阅后交 Sonner。
删除 UiServices（唯一消费者已改）与 Android 的 Toast.makeText 实现。
两端统一由 AppNav 壳层的 SonnerToaster 提供。"
```

---

### Task 7: 文案与文档收尾

**Files:**
- Modify: `AGENTS.md`
- Modify: `docs/superpowers/specs/2026-12-04-phase9-refinement-design.md`

**Interfaces:**
- Consumes: Task 1–6
- Produces: 无

- [ ] **Step 1: 更新 AGENTS.md**

在「架构」下补一段：
```markdown
### 导航与三栏（阶段 9 批次 2）

- 大屏用 `ListDetailSceneStrategy` 三栏：导航区 / 内容页 / 第三栏。
- 第三栏无内容时显示 `DetailPlaceholder`（由 `listPane(detailPlaceholder = …)` 提供）。
- **替换 vs 入栈由调用方声明**：内容页点出的用 `LocalNavController.openAsDetail`
  （清空第三栏再压入），第三栏内部点出的用 `openAsChild`（保留当前内容）。
  不要按路由类型自动判断——搜索页在第三栏里点歌单必须入栈，否则查询词会丢。
- 只有播放页整页覆盖；其余页面都在三栏壳里，导航区常驻。
- 迷你播放卡片是**全局唯一**的，由 `AppNav` 壳层渲染；页面不要自己再画，
  底部留白读 `LocalGlobalPlayerBar`。
- 提示统一走 Sonner（`SonnerToaster` 在壳层）。**ViewModel 不要弹提示**：
  暴露 `UiMessage` 流，由 UI 层订阅。
```

- [ ] **Step 2: spec 补记**

在 §5.2 / §5.3 / §5.7.2 末尾各补一段「完成情况」，记录：
- 三栏实际用的 strategy 与占位实现
- 卡片上移后 backdrop 的位置
- Sonner 的版本与 `UiMessage` 的形态

- [ ] **Step 3: 提交**

```bash
git add AGENTS.md docs/superpowers/specs/2026-12-04-phase9-refinement-design.md
git commit -m "docs: 记录三栏导航、全局卡片与 Sonner 提示的约定"
```

---

## 自检记录

**Spec 覆盖**：§5.2 三栏 → Task 2/3/5；§5.3 全局卡片 → Task 4；§5.7.2 Sonner → Task 1/6；§4.5 替换/入栈 → Task 3；§4.7 卡片可见性 → Task 4 Step 2 的 `currentPlayInfo != null && last !is Player`；§4.9 批次划分 → 本文件。

**类型一致性**：`UiMessage` 在 Task 1 定义，Task 6 消费；`LocalGlobalPlayerBar` 在 Task 4 定义并在 Task 4/6 使用；`openAsDetail`/`openAsChild` 在 Task 3 定义，Task 4/5 使用。

**Review Focus 对应**：第 1 条 → Task 2 Step 4；第 2/3 条 → Task 4 Step 7 的桌面目视；第 4 条 → Task 6 Step 1 的第二个测试；第 5 条 → Task 3 Step 4 的调用点表。

**已知不确定项（留给实现者，都在对应 Step 写了退路）**：
- `NavBackStack` 能否在纯单测里构造（Task 3 Step 1 有退路：改测纯函数）
- `LocalResourceEnvironment` 是否可用于动态解析（Task 6 Step 4 有退路）
- `rememberToasterState` / `Toaster` 的确切包名（sonner 0.3.9；实现者按实际 import 调整）
