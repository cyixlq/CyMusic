# 阶段 9 第一批：资源统一 实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**目标：** 把 `:app` 与 `:shared` 的两份文案/图标资源合并为一份（Compose Resources），删除 `StringTable` / `IconTable` 运行时中间层，全部 UI 代码直接使用 `Res.string.*` / `Res.drawable.*`。

**架构：** 先在 `:shared` 打开 AGP 的 KMP 资源开关做探针，确认 `:app` 能在编译期引用 `Res` 且 Robolectric 能读到资源；通过后把 9 处动态 key 收敛为返回 `StringResource` / `DrawableResource` 的纯函数，再按目录逐批把 47 个文件的调用点替换掉，最后删除中间层与 app 副本资源。

**技术栈：** Kotlin 2.3.10 / Compose Multiplatform 1.13.0 / AGP 9.5.3 / Compose Resources（`org.jetbrains.compose.components:components-resources`）

**Spec:** `docs/superpowers/specs/2026-12-04-phase9-refinement-design.md`（§4.1、§4.9、§5.1）

## Global Constraints

- Windows 环境，命令一律用 `.\gradlew.bat`
- Gradle 需要 JDK 17+：`$env:JAVA_HOME="C:\Program Files\Android\Android Studio Rabbit\jbr"`
- Compose 依赖一律显式坐标（`libs.compose.multiplatform.*`），不用 `compose.material3` 等已废弃 DSL
- 新依赖进 `gradle/libs.versions.toml`，不内联版本号；首次引入新依赖不能加 `--offline`
- 每个 Task 结束都要：`assembleDebug` 通过 + `:app:testProDebugUnitTest` + `:app:testStdDebugUnitTest` + `:shared:desktopTest` + `:desktop:desktopTest` 全绿
- 截图基线随代码提交；UI 改动后跑 `:app:verifyRoborazziProDebug`，基线变化必须在提交信息里说明原因
- 中文注释与周围保持一致；包名 `top.cyixlq.cymusic`

## Review Focus

按设计文档 §5.1 与 §7 推导，第一批最容易被忽略、且出错代价高的五处：

1. **Robolectric 读不到 Compose Resources**：删掉 `AndroidStringTable` 后，`stringResource(Res.string.x)` 在 Robolectric 下要从 APK assets 读 `.cvr`。若读不到，`assertTextEquals("确定删除吗？")` 这类测试会全红，但编译完全通过。Task 1 的探针必须先用一个现有测试验证这一条。
2. **`%%` 转义退化**：`value_percent` 与 `download_status_running` 用 `%1$d%%`，Compose Resources 的 formatter 不认 `%%`，会显示成 `50%%`。Task 2 先修，否则迁移后两处文案静默变错。
3. **Android 侧误用 `androidx.compose.ui.res.painterResource`**：它只接受 `Int`（R.drawable）。接受 `DrawableResource` 的是 `org.jetbrains.compose.resources.painterResource`。两个同名函数并存，IDE 补全极易选错，编译期报 `type mismatch` 才发现。
4. **遗漏的动态 key 走运行期崩溃**：`uiString(x)` 的 `x` 若不是字面量（如 `uiString(platformLabel(p))`），机械替换会漏掉，编译通过但运行期取不到。Task 2 把 9 处收敛点全部改成返回资源对象，让编译器接管。
5. **删除 app 资源时误删系统资源**：`app_name`（AndroidManifest 引用）与通知权限的 6 条、`AndroidPlaybackHost` 用 `Context.getString` 的 5 条 `play_error*` 必须保留在 `:app`，它们是 Android 系统通道资源，不经 Compose Resources。

---

## 文件结构

**新增**

| 文件 | 职责 |
|---|---|
| `shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/res/ResourceLabels.kt` | 9 个动态 key 收敛函数，穷尽 `when` 返回 `StringResource` / `DrawableResource` |

**删除**

| 文件 | 原因 |
|---|---|
| `shared/.../ui/res/UiStrings.kt` | 中间层本体 |
| `shared/src/desktopMain/.../ui/res/ComposeResourcesStringTable.kt` | 中间层的桌面实现 |
| `app/.../AndroidUiStrings.kt` | 中间层的 Android 实现 |
| `app/src/test/.../TestUiStrings.kt` | 测试桩，不再需要 |
| `shared/.../ui/probe/ResProbe.kt` | 探针文件 |
| `app/src/main/res/drawable/`（39 个 xml） | 与 shared 重复 |
| `app/src/main/res/values/strings.xml`（缩减到 12 条） | 与 shared 重复，保留系统例外 |

**修改**

- `shared/build.gradle.kts`（KMP 资源开关）
- `app/build.gradle.kts`（如探针需要 android 资源配合）
- 47 个 UI 文件的调用点（按目录分 6 批）
- `app/.../AndroidApp.kt`、`desktop/.../Main.kt`（去掉 `UiStringsProvider.install`）
- `gradle/libs.versions.toml`（如需要）

---

### Task 1: KMP 资源开关探针（Gate）

**Files:**
- Modify: `shared/build.gradle.kts:25-34`
- Test: `app/src/test/java/top/cyixlq/cymusic/ui/player/PlayerScreenScreenshotTest.kt`（现有，用来验证 Robolectric 读取）

**Interfaces:**
- Produces: `androidResources.enable = true` 的生效结论；若失败，本计划终止并转方案 B（`:app` 改 KMP application），不在本计划内继续。

- [ ] **Step 1: 打开 KMP 资源开关**

在 `shared/build.gradle.kts` 的 `kotlin { android { … } }` 块内、`compilerOptions` 之前加：

```kotlin
    android {
        namespace = "top.cyixlq.cymusic.shared"
        compileSdk {
            version = release(37) { minorApiLevel = 2 }
        }
        minSdk = 26
        // Compose Resources 要在 Android 目标可用，必须显式开启；
        // 默认关闭时生成的 Res 只在 commonMainResourceAccessors，Android 目标解析不到。
        androidResources {
            enable = true
        }
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }
    }
```

- [ ] **Step 2: 在 :app 里写一行跨模块引用**

在 `app/src/main/java/top/cyixlq/cymusic/AndroidApp.kt` 顶部加一个**临时**私有常量（Task 10 删除）：

```kotlin
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.play_all_songs

// 探针：验证 :app 能在编译期引用 :shared 生成的 Res（Task 10 删除）
private val resourceProbe = Res.string.play_all_songs
```

- [ ] **Step 3: 构建并检查 APK 内 .cvr**

Run:
```powershell
.\gradlew.bat :app:assembleDebug --console=plain
```

然后解包检查（路径按实际产物名调整）：
```powershell
$apk = Get-ChildItem app/build/outputs/apk/debug/*.apk | Select-Object -First 1
Add-Type -AssemblyName System.IO.Compression.FileSystem
$a = [System.IO.Compression.ZipFile]::OpenRead($apk.FullName)
($a.Entries | Where-Object { $_.FullName -like "*.cvr" }).Count
$a.Dispose()
```

Expected: 输出 **大于 0**（当前基线是 0）。若为 0，说明资源没被打包进 assets，停下来报告，不要继续后面的 Task。

- [ ] **Step 4: 写一个真正走 Compose Resources 的探针测试**

**注意**：现有测试都经 `AndroidStringTable` 读 app 的 `R`，**不会**碰 Compose Resources，
拿它们当探针是假通过。新建一个只依赖 `Res` 的最小测试：

新建 `app/src/test/java/top/cyixlq/cymusic/ComposeResourcesProbeTest.kt`：

```kotlin
package top.cyixlq.cymusic

import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import org.jetbrains.compose.resources.stringResource
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.play_all

/**
 * 探针：Robolectric 能否从 APK assets 读到 Compose Resources 的 .cvr。
 *
 * 不经过 AndroidStringTable（那条路读的是 app 的 R，证明不了 .cvr 可用）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ComposeResourcesProbeTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun composeResourcesStringIsReadableUnderRobolectric() {
        composeTestRule.setContent {
            Text(stringResource(Res.string.play_all))
        }
        composeTestRule.onNodeWithText("播放全部").assertIsDisplayed()
    }
}
```

- [ ] **Step 5: 运行探针确认 Robolectric 可读**

Run:
```powershell
.\gradlew.bat :app:testProDebugUnitTest --tests "top.cyixlq.cymusic.ComposeResourcesProbeTest" --console=plain
```

Expected: PASS。

若 FAIL 且错误是 `MissingResourceException` / `IllegalStateException: .cvr` / 找不到被测文本，
说明 Robolectric 读不到 Compose Resources——这是本批次的**硬阻塞**。停下来报告实测输出，
不要用反射改 Reader、不要在测试里塞桩绕过。若确认阻塞，回到设计文档走方案 B（`:app` 改 KMP application）。

- [ ] **Step 6: 提交**

```bash
git add shared/build.gradle.kts \
        app/src/main/java/top/cyixlq/cymusic/AndroidApp.kt \
        app/src/test/java/top/cyixlq/cymusic/ComposeResourcesProbeTest.kt
git commit -m "build(shared): 开启 KMP Android 目标的 Compose Resources 并验证打包

探针结论：APK 内 .cvr 数量 > 0，:app 可编译期引用 Res，Robolectric 可读取。"
```

说明：`ComposeResourcesProbeTest` 是常驻测试而非一次性脚手架——它守着
「资源能被打包且能被 Robolectric 读到」这条链路，后续任何人改构建配置破坏了它都会被拦下。
`AndroidApp.kt` 里的 `resourceProbe` 常量在 Task 10 删除。

---

### Task 2: 修 `%%` 转义 + 动态 key 收敛

**Files:**
- Modify: `shared/src/commonMain/composeResources/values/strings.xml:140,191`
- Create: `shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/res/ResourceLabels.kt`
- Modify: `shared/.../ui/settings/SettingsScreen.kt:314-327`（删除本地 `qualityLabel` / `platformLabel`）
- Modify: `shared/.../ui/download/DownloadQualitySheet.kt:125-129`（删除本地 `qualityLabel`）
- Modify: `shared/.../ui/switchsource/SourceCandidatePicker.kt:218-226`（删除 `platformLabelKey`）
- Modify: `shared/.../ui/playlists/PlaylistsPage.kt:469-474`（删除 `sortLabel`）
- Modify: `shared/.../ui/home/HomeScreen.kt:41-46`（`titleKey` 改返回类型）
- Test: `shared/src/commonTest/kotlin/top/cyixlq/cymusic/ui/res/ResourceLabelsTest.kt`（新建）

**Interfaces:**
- Produces:
  - `fun qualityLabelOf(quality: Quality): StringResource`
  - `fun platformLabelOf(platform: Platform): StringResource`
  - `fun playlistSortLabelOf(sort: PlaylistSort): StringResource`
  - `fun homeTabTitleOf(tab: Int): StringResource`
  - `fun playModeIconOf(mode: Int): DrawableResource`
  - 后续 Task 的迁移模式：`uiString("x")` → `stringResource(Res.string.x)`；`uiIcon("x")` → `painterResource(Res.drawable.x)`（**必须** import `org.jetbrains.compose.resources.painterResource`）

- [ ] **Step 1: 修 `%%` 两条文案**

`shared/src/commonMain/composeResources/values/strings.xml`：

```xml
    <string name="value_percent">%1$d%</string>
    <string name="download_status_running">下载中 %1$d%</string>
```

理由：Compose Resources 的 formatter 只处理 `%N$d` / `%N$s`，不把 `%%` 当转义。
改成单 `%` 后两端显示一致（Android 侧字符串在 Task 10 删除，不再受 `String.format` 影响）。

- [ ] **Step 2: 写失败测试**

新建 `shared/src/commonTest/kotlin/top/cyixlq/cymusic/ui/res/ResourceLabelsTest.kt`：

```kotlin
package top.cyixlq.cymusic.ui.res

import kotlin.test.Test
import kotlin.test.assertEquals
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.quality_320k
import top.cyixlq.cymusic.resources.quality_128k
import top.cyixlq.cymusic.resources.quality_flac
import top.cyixlq.cymusic.resources.platform_kw
import top.cyixlq.cymusic.resources.tab_playlists

class ResourceLabelsTest {

    @Test
    fun qualityMapsToDistinctResources() {
        assertEquals(Res.string.quality_320k, qualityLabelOf(Quality.K320))
        assertEquals(Res.string.quality_128k, qualityLabelOf(Quality.K128))
        assertEquals(Res.string.quality_flac, qualityLabelOf(Quality.FLAC))
        assertEquals(Res.string.quality_flac, qualityLabelOf(Quality.FLAC24))
    }

    @Test
    fun platformMapsToItsOwnResource() {
        assertEquals(Res.string.platform_kw, platformLabelOf(Platform.KW))
    }

    @Test
    fun unknownTabFallsBackToPlaylists() {
        assertEquals(Res.string.tab_playlists, homeTabTitleOf(999))
    }
}
```

- [ ] **Step 3: 运行测试确认失败**

Run:
```powershell
.\gradlew.bat :shared:desktopTest --tests "top.cyixlq.cymusic.ui.res.ResourceLabelsTest" --console=plain
```

Expected: FAIL，`unresolved reference: qualityLabelOf`

- [ ] **Step 4: 实现 ResourceLabels.kt**

```kotlin
package top.cyixlq.cymusic.ui.res

import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import top.cyixlq.cymusic.model.PlayMode
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.PlaylistSort
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.resources.Res
// 访问器是 Res 的扩展属性，必须按名字 import 才能使用 Res.string.x
import top.cyixlq.cymusic.resources.quality_flac
import top.cyixlq.cymusic.resources.quality_320k
import top.cyixlq.cymusic.resources.quality_128k
import top.cyixlq.cymusic.resources.local_music
import top.cyixlq.cymusic.resources.platform_kw
import top.cyixlq.cymusic.resources.platform_kg
import top.cyixlq.cymusic.resources.platform_tx
import top.cyixlq.cymusic.resources.platform_wy
import top.cyixlq.cymusic.resources.platform_mg
import top.cyixlq.cymusic.resources.sort_latest
import top.cyixlq.cymusic.resources.sort_hot
import top.cyixlq.cymusic.resources.sort_recommend
import top.cyixlq.cymusic.resources.tab_boards
import top.cyixlq.cymusic.resources.tab_mine
import top.cyixlq.cymusic.resources.tab_playlists
import top.cyixlq.cymusic.resources.outline_reorder_24
import top.cyixlq.cymusic.resources.outline_repeat_24
import top.cyixlq.cymusic.resources.outline_repeat_one_24
import top.cyixlq.cymusic.resources.outline_shuffle_24
import top.cyixlq.cymusic.ui.home.HomeTab

/**
 * 可变的资源 key 收敛点。
 *
 * 以前这些函数返回 `String`（资源名），交给 `uiString(name)` 在运行期查表——
 * 漏一个 key 只在真机上炸。现在直接返回 [StringResource] / [DrawableResource]：
 * 资源是编译期常量，新增枚举值时 `when` 不穷尽会直接编译失败。
 *
 * `Res.string.x` / `Res.drawable.x` 是 Compose Resources 生成器按资源名产出的属性。
 */

fun qualityLabelOf(quality: Quality): StringResource = when (quality) {
    Quality.FLAC24, Quality.FLAC -> Res.string.quality_flac
    Quality.K320 -> Res.string.quality_320k
    Quality.K128 -> Res.string.quality_128k
}

fun platformLabelOf(platform: Platform): StringResource = when (platform) {
    // 本地不是可选音源，进不了设置页的可选项；这里仅为穷尽分支。
    Platform.LOCAL -> Res.string.local_music
    Platform.KW -> Res.string.platform_kw
    Platform.KG -> Res.string.platform_kg
    Platform.TX -> Res.string.platform_tx
    Platform.WY -> Res.string.platform_wy
    Platform.MG -> Res.string.platform_mg
}

fun playlistSortLabelOf(sort: PlaylistSort): StringResource = when (sort) {
    PlaylistSort.NEW -> Res.string.sort_latest
    PlaylistSort.HOT -> Res.string.sort_hot
    PlaylistSort.RECOMMEND -> Res.string.sort_recommend
}

fun homeTabTitleOf(tab: Int): StringResource = when (tab) {
    HomeTab.BOARDS -> Res.string.tab_boards
    HomeTab.MINE -> Res.string.tab_mine
    else -> Res.string.tab_playlists
}

fun playModeIconOf(mode: Int): DrawableResource = when (mode) {
    PlayMode.SEQUENTIAL_ORDER -> Res.drawable.outline_reorder_24
    PlayMode.REPEAT_ALL_ORDER -> Res.drawable.outline_repeat_24
    PlayMode.REPEAT_ONE_ORDER -> Res.drawable.outline_repeat_one_24
    PlayMode.SHUFFLE_ORDER -> Res.drawable.outline_shuffle_24
    else -> Res.drawable.outline_reorder_24
}
```

注：`HomeTab` 是 `top.cyixlq.cymusic.ui.home` 包的对象（`HomeScreen.kt:35`）；
`PlaylistSort` 在 `top.cyixlq.cymusic.model.bean.Platform.kt:27`。
已确认 `ResourcesLabelsTest` 引用的 `quality_320k` / `quality_128k` / `quality_flac` /
`platform_kw` / `tab_playlists` 与 `playModeIconOf` 引用的 4 个 drawable
（`outline_reorder_24` / `outline_repeat_24` / `outline_repeat_one_24` / `outline_shuffle_24`）
在 `composeResources` 里都存在。

- [ ] **Step 5: 删除旧的 4 个本地辅助函数，并同步改它们的调用点**

删除 `SettingsScreen.kt` 的 `qualityLabel` 与 `platformLabel`、`DownloadQualitySheet.kt` 的 `qualityLabel`、
`SourceCandidatePicker.kt` 的 `platformLabelKey`、`PlaylistsPage.kt` 的 `sortLabel`。
`HomeScreen.kt` 的 `HomeTab.titleKey` 改成委托：`fun titleOf(tab: Int) = homeTabTitleOf(tab)`（或直接删除，调用方改用 `homeTabTitleOf`）。

**删 helper 必须同批改调用点，否则编译中断。** 只改下列几处，同文件其余 `uiString` 调用留给 Task 5/7/8：

| 文件 | 原写法 | 改后 |
|---|---|---|
| `SettingsScreen.kt` | `uiString(qualityLabel(state.quality))` | `stringResource(qualityLabelOf(state.quality))` |
| `SettingsScreen.kt` | `uiString(platformLabel(state.platform))` | `stringResource(platformLabelOf(state.platform))` |
| `SettingsScreen.kt` | `.map { it to uiString(qualityLabel(it)) }` | `.map { it to stringResource(qualityLabelOf(it)) }` |
| `SettingsScreen.kt` | `.map { it to uiString(platformLabel(it)) }` | `.map { it to stringResource(platformLabelOf(it)) }` |
| `DownloadQualitySheet.kt` | `uiString(qualityLabel(quality))` | `stringResource(qualityLabelOf(quality))` |
| `SourceCandidatePicker.kt` | `uiString(platformLabelKey(platform))` | `stringResource(platformLabelOf(platform))` |
| `PlaylistsPage.kt` | `uiString(sortLabel(tab.sort))` | `stringResource(playlistSortLabelOf(tab.sort))` |
| `AppNav.kt` | `uiString(HomeTab.titleKey(tab))` | `stringResource(homeTabTitleOf(tab))` |
| `HomeScreen.kt` | `HomeTab.titleKey(...)` | 改调 `homeTabTitleOf(...)` |

`BatchSwitchScreen.kt` 与 `CommentSheet.kt` 等其它位置不在本步范围（Task 6/8 处理）。

- [ ] **Step 6: 运行测试确认通过**

Run:
```powershell
.\gradlew.bat :shared:desktopTest --tests "top.cyixlq.cymusic.ui.res.ResourceLabelsTest" --console=plain
```

Expected: PASS

- [ ] **Step 7: 提交**

```bash
git add shared/src/commonMain/composeResources/values/strings.xml \
        shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/res/ResourceLabels.kt \
        shared/src/commonTest/kotlin/top/cyixlq/cymusic/ui/res/ResourceLabelsTest.kt \
        shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/settings/SettingsScreen.kt \
        shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/download/DownloadQualitySheet.kt \
        shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/switchsource/SourceCandidatePicker.kt \
        shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/playlists/PlaylistsPage.kt \
        shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/home/HomeScreen.kt
git commit -m "refactor(ui): 动态资源 key 收敛为 StringResource/DrawableResource

同时修正 value_percent 与 download_status_running 的 %% 转义：
Compose Resources 的 formatter 不认 %%，迁移后会显示成 50%%。"
```

---

### Task 3: 迁移 widget 层（17 个文件）

**Files:**
- Modify: `shared/.../ui/widget/SongListItem.kt`(15)、`PlayerCard.kt`(7)、`DeleteConfirmDialog.kt`(5)、
  `SongListActions.kt`(4)、`RefreshSongList.kt`(4)、`SongCard.kt`(3)、`SearchInput.kt`(3)、
  `LyricUI.kt`(3)、`CollapsingCoverHeader.kt`(3)、`PlayModeToggleButton.kt`(2)、
  `PlayListSheet.kt`(2)、`PlayListItem.kt`(2)、`PlayAllAction.kt`(2)、`LyricComponent.kt`(2)、
  `AppToolBar.kt`(2)、`LocalStateMessage.kt`(1)

**Interfaces:**
- Consumes: Task 2 的 `ResourceLabels.kt` 与迁移模式
- Produces:
  - `LocalStateMessage(text: String, modifier, icon: DrawableResource? = null)`
  - `PlayModeToggleButton` 内部改用 `playModeIconOf(mode)`
  - 其余 widget 公开签名不变

- [ ] **Step 1: 机械替换调用点**

按 Task 2 Interfaces 里的模式逐文件替换。要点：

- `uiIcon("x")` → `painterResource(Res.drawable.x)`
  - **import `org.jetbrains.compose.resources.painterResource`**，
    不要用 `androidx.compose.ui.res.painterResource`（后者只收 `Int`）
  - **同时要 `import top.cyixlq.cymusic.resources.x`**——`Res.drawable.x` 是扩展属性，
    不 import 资源名编译不过（见账本 Ruling 2）
- `LocalStateMessage(iconName = "baseline_download_24")` → `icon = Res.drawable.baseline_download_24`
  （签名改成 `icon: DrawableResource? = null`，调用方一路改）
- `PlayModeToggleButton` 的 `when(mode)` 整段删除，改用 `playModeIconOf(mode)`
- `SongListItem.kt` 里的 `LocalToaster` 调用**保持不动**（Task 9 处理）

- [ ] **Step 2: 全仓搜索确认没有漏网**

Run:
```bash
grep -rn 'uiIcon(\|uiString(' shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/widget/
```

Expected: 无输出（`ui/res/ResourceLabels.kt` 与 `UiStrings.kt` 不在此目录）

- [ ] **Step 3: 编译 + 跑桌面测试**

Run:
```powershell
.\gradlew.bat :shared:compileKotlinDesktop :shared:compileDebugKotlinAndroid :shared:desktopTest --console=plain
```

Expected: BUILD SUCCESSFUL

- [ ] **Step 4: 跑 Android 测试与截图基线**

Run:
```powershell
.\gradlew.bat :app:testProDebugUnitTest :app:verifyRoborazziProDebug --console=plain
```

Expected: 全绿，基线**零变化**。若有变化，说明替换改变了渲染（多半是图标取错），停下来逐张看 diff。

- [ ] **Step 5: 提交**

```bash
git add shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/widget/
git commit -m "refactor(ui): widget 层改用 Compose Resources 直接取文案/图标"
```

---

### Task 4: 迁移播放页（PlayerScreen + PlayerPlatform）

**Files:**
- Modify: `shared/.../ui/player/PlayerScreen.kt`(41)
- Modify: `shared/.../ui/PlayerPlatform.kt`(4)

**Interfaces:**
- Consumes: Task 2 的迁移模式
- Produces: `CircleIconButton(icon: DrawableResource, contentDesc: String, onClick: () -> Unit)`（私有，签名变更）

- [ ] **Step 1: 替换调用点**

要点：
- `CircleIconButton(iconRes = "outline_arrow_back_24", …)` → `icon = Res.drawable.outline_arrow_back_24`
- 播放/暂停图标的三元选择：`painterResource(if (isPlaying) Res.drawable.ic_pause_circle_fill else Res.drawable.ic_play_circle_fill)`
- 文案三元选择同理，选的是 `StringResource` 对象
- `PlayerPlatform.kt` 的 `uiIcon("ic_thumb_placeholder")` 与 `uiString("song_cover")` 同样替换

- [ ] **Step 2: 确认无残留**

Run:
```bash
grep -rn 'uiIcon(\|uiString(' shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/player/ shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/PlayerPlatform.kt
```

Expected: 无输出

- [ ] **Step 3: 跑截图基线**

Run:
```powershell
.\gradlew.bat :app:verifyRoborazziProDebug --console=plain
```

Expected: 全绿，基线零变化（`PlayerScreenScreenshotTest` 的四个用例覆盖紧凑/展开两种布局）。

- [ ] **Step 4: 提交**

```bash
git add shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/player/PlayerScreen.kt \
        shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/PlayerPlatform.kt
git commit -m "refactor(player): 播放页改用 Compose Resources 直接取文案/图标"
```

---

### Task 5: 迁移设置相关（3 个文件）

**Files:**
- Modify: `shared/.../ui/settings/SettingsScreen.kt`(37)
- Modify: `shared/.../ui/settings/DesktopLyricSettingsScreen.kt`(14)
- Modify: `shared/.../ui/settings/AboutScreen.kt`(7)

**Interfaces:**
- Consumes: Task 2 的 `qualityLabelOf` / `platformLabelOf` / `playlistSortLabelOf`
- Produces: 无签名变更（`cacheLimitLabel` 保持 `@Composable (…) -> String`，因为它拼接 `formatBytes`）

- [ ] **Step 1: 替换调用点**

要点：
- `uiString(qualityLabel(state.quality))` → `stringResource(qualityLabelOf(state.quality))`
- `uiString(platformLabel(state.platform))` → `stringResource(platformLabelOf(state.platform))`
- `CacheLimit.entries.map { it to uiString(...) }` 里每个分支单独换
- `cacheLimitLabel` 内部 `when` 的每个 `uiString("cache_limit_*")` 换成 `stringResource(Res.string.cache_limit_*)`
- `CUSTOM` 分支的字符串模板 `"${uiString(…)} · ${formatBytes(…)}"` 保持模板，内层换 `stringResource`

- [ ] **Step 2: 确认无残留**

Run:
```bash
grep -rn 'uiIcon(\|uiString(' shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/settings/
```

Expected: 无输出

- [ ] **Step 3: 跑截图基线**

Run:
```powershell
.\gradlew.bat :app:verifyRoborazziProDebug --console=plain
```

Expected: 全绿（`AboutScreenScreenshotTest` 覆盖关于页）。

- [ ] **Step 4: 提交**

```bash
git add shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/settings/
git commit -m "refactor(settings): 设置系列改用 Compose Resources 直接取文案"
```

---

### Task 6: 迁移批量操作与我的歌单（6 个文件）

**Files:**
- Modify: `shared/.../ui/batch/BatchSwitchScreen.kt`(29)、`BatchSongsScreen.kt`(12)
- Modify: `shared/.../ui/mylist/MinePage.kt`(21)、`MyPlaylistDetailScreen.kt`(18)、
  `AddToPlaylistScreen.kt`(11)、`ImportPlaylistDialog.kt`(5)

**Interfaces:**
- Consumes: Task 2 的 `platformLabelOf`
- Produces: 无签名变更

- [ ] **Step 1: 替换调用点**

要点：
- `uiString(platformLabelKey(platform))` → `stringResource(platformLabelOf(platform))`
- `uiString(if (allSelected) "batch_select_none" else "batch_select_all")` →
  `stringResource(if (allSelected) Res.string.batch_select_none else Res.string.batch_select_all)`
- `MinePage.kt` 的 `toaster.showResource("…")` **保持不动**（Task 9 处理）

- [ ] **Step 2: 确认无残留**

Run:
```bash
grep -rn 'uiIcon(\|uiString(' shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/batch/ shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/mylist/
```

Expected: 无输出

- [ ] **Step 3: 编译 + 测试**

Run:
```powershell
.\gradlew.bat :shared:compileKotlinDesktop :app:testProDebugUnitTest :app:verifyRoborazziProDebug --console=plain
```

Expected: BUILD SUCCESSFUL，基线零变化。

- [ ] **Step 4: 提交**

```bash
git add shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/batch/ \
        shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/mylist/
git commit -m "refactor(batch,myList): 批量与我的歌单改用 Compose Resources"
```

---

### Task 7: 迁移本地音乐、下载、歌单、榜单

**Files:**
- Modify: `shared/.../ui/localmusic/LocalMusicScreen.kt`(17)
- Modify: `shared/.../ui/download/DownloadTaskList.kt`(9)、`DownloadQualitySheet.kt`(4，去掉 Task 2 已删的 `qualityLabel` 后剩余)
- Modify: `shared/.../ui/playlists/PlaylistsPage.kt`(12)、`PlaylistDetailScreen.kt`(3)
- Modify: `shared/.../ui/boards/BoardsPage.kt`(4)、`BoardDetailScreen.kt`(2)

**Interfaces:**
- Consumes: Task 2 的 `qualityLabelOf` / `playlistSortLabelOf`
- Produces: `statusTextOf(task)` 保持 `@Composable () -> String`（带格式化参数，不返回资源对象）

- [ ] **Step 1: 替换调用点**

要点：
- `uiString(sortLabel(tab.sort))` → `stringResource(playlistSortLabelOf(tab.sort))`
- `uiString(qualityLabel(quality))` → `stringResource(qualityLabelOf(quality))`
- `statusTextOf` 内部四个分支改成 `stringResource(Res.string.download_status_*)`，
  `RUNNING` 分支 `stringResource(Res.string.download_status_running, task.progress)`
- `toaster.showResource(…)` 保持不动

- [ ] **Step 2: 确认无残留**

Run:
```bash
grep -rn 'uiIcon(\|uiString(' shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/localmusic/ shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/download/ shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/playlists/ shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/boards/
```

Expected: 无输出

- [ ] **Step 3: 跑测试与基线**

Run:
```powershell
.\gradlew.bat :app:testProDebugUnitTest :app:verifyRoborazziProDebug --console=plain
```

Expected: 全绿；`LocalSongsTabTest` 两个用例与 `PlaylistsTagScreenshotTest` 三个用例覆盖本批。

- [ ] **Step 4: 提交**

```bash
git add shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/localmusic/ \
        shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/download/ \
        shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/playlists/ \
        shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/boards/
git commit -m "refactor(library): 本地/下载/歌单/榜单改用 Compose Resources"
```

---

### Task 8: 迁移搜索、评论、换源、筛选、更新、导航

**Files:**
- Modify: `shared/.../ui/search/SearchHistoryPanel.kt`(9)、`SearchScreen.kt`(4)、
  `SearchPlaylistResults.kt`(5)、`SearchSuggestionPanel.kt`(2)、`SearchSongResults.kt`(1)、`HotSearchPanel.kt`(1)
- Modify: `shared/.../ui/comment/CommentSheet.kt`(7)
- Modify: `shared/.../ui/switchsource/SwitchSourceSheet.kt`(6)、`SourceCandidatePicker.kt`(4)
- Modify: `shared/.../ui/songfilter/SongFilterScreen.kt`(5)
- Modify: `shared/.../update/UpdateCheckDialog.kt`(7)
- Modify: `shared/.../navgation/AppNav.kt`(5)

**Interfaces:**
- Consumes: Task 2 的 `homeTabTitleOf` / `platformLabelOf`
- Produces: 无签名变更

- [ ] **Step 1: 替换调用点**

要点：
- `AppNav.kt`：`uiString(HomeTab.titleKey(tab))` → `stringResource(homeTabTitleOf(tab))`；
  `HomeTabItem` 的 `icon: String` 参数改成 `icon: DrawableResource`，`labelKey: String` 改成 `label: StringResource`
- `CommentSheet.kt` 的 `uiString(if (kind == CommentKind.HOT) "comments_hot" else "comments_latest")` → 选 `StringResource`
- `SearchHistoryPanel.kt` 的展开/收起三元同理
- `UpdateCheckDialog.kt` 在 `:shared` 的 `update` 包，不在 `ui` 下，一并处理

- [ ] **Step 2: 确认全仓无残留**

Run:
```bash
grep -rn 'uiIcon(\|uiString(' shared/src/commonMain/kotlin/ | grep -v 'ui/res/'
```

Expected: 无输出（只剩 `ui/res/UiStrings.kt` 的定义本身，Task 10 删除）

- [ ] **Step 3: 跑全量测试**

Run:
```powershell
.\gradlew.bat :app:testProDebugUnitTest :app:testStdDebugUnitTest :shared:desktopTest :desktop:desktopTest :app:verifyRoborazziProDebug --console=plain
```

Expected: 全绿（427 / 427 / 209 / 28），基线零变化。

- [ ] **Step 4: 提交**

```bash
git add shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/search/ \
        shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/comment/ \
        shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/switchsource/ \
        shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/songfilter/ \
        shared/src/commonMain/kotlin/top/cyixlq/cymusic/update/ \
        shared/src/commonMain/kotlin/top/cyixlq/cymusic/navgation/AppNav.kt
git commit -m "refactor(ui): 搜索/评论/换源/筛选/更新/导航改用 Compose Resources"
```

---

### Task 9: `Toaster` 改收 `StringResource`（跨模块）

**Files:**
- Modify: `shared/.../ui/AppUiServices.kt`（`Toaster` 接口）
- Modify: `app/.../AndroidApp.kt`（实现）
- Modify: `shared/.../ui/mylist/MineViewModel.kt`（构造参数类型不变，调用形态变）
- Modify: 14 个 Screen 的 `toaster.showResource(…)` 调用点

**Interfaces:**
- Consumes: Task 1–8 已迁移的 `Res`
- Produces:
  - `interface Toaster { fun show(message: String); fun showRes(res: StringResource, vararg args: Any) }`
  - `showResource(name: String)` 删除

- [ ] **Step 1: 改接口**

```kotlin
interface Toaster {
    fun show(message: String)
    fun showRes(res: StringResource, vararg args: Any)
}
```

`NoopToaster` 补 `override fun showRes(res: StringResource, vararg args: Any) = Unit`。

- [ ] **Step 2: 改 Android 实现**

`AndroidApp.kt` 里删除 `AndroidStringTable` 依赖，改用挂起 `getString`：

```kotlin
val scope = rememberCoroutineScope()
val toaster = remember(context, scope) {
    object : Toaster {
        override fun show(message: String) {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
        override fun showRes(res: StringResource, vararg args: Any) {
            // getString 是挂起函数（读 .cvr 是 IO），必须在协程里取完再弹。
            scope.launch { show(getString(res, *args)) }
        }
    }
}
```

import：`org.jetbrains.compose.resources.StringResource`、`org.jetbrains.compose.resources.getString`、
`androidx.compose.runtime.rememberCoroutineScope`、`kotlinx.coroutines.launch`。

- [ ] **Step 3: 改调用点**

全部 `toaster.showResource("x")` → `toaster.showRes(Res.string.x)`；
带参数的 `toaster.showResource("x", a)` → `toaster.showRes(Res.string.x, a)`。

涉及文件：`BatchSongsScreen`、`BatchSwitchScreen`、`DownloadQualitySheet`、`DownloadTaskList`、
`LocalMusicScreen`、`AddToPlaylistScreen`、`MyPlaylistDetailScreen`、`SettingsScreen`、
`DesktopLyricSettingsScreen`、`SwitchSourceSheet`、`RefreshSongList`、`SongListItem`、`MineViewModel`。

- [ ] **Step 4: 确认无残留**

Run:
```bash
grep -rn 'showResource(' shared/src app/src desktop/src --include=*.kt
```

Expected: 无输出

- [ ] **Step 5: 跑测试**

Run:
```powershell
.\gradlew.bat :app:testProDebugUnitTest :app:testStdDebugUnitTest --console=plain
```

Expected: 全绿。若 `TestUiStrings` 相关测试失败，正常——Task 10 会删掉它；
本 Step 先确认失败只来自 `LocalStringTable` 未 provide，不是别的原因。

- [ ] **Step 6: 提交**

```bash
git add shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/AppUiServices.kt \
        app/src/main/java/top/cyixlq/cymusic/AndroidApp.kt \
        shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/
git commit -m "refactor(ui): Toaster 改收 StringResource，移除字符串 key 入口"
```

---

### Task 10: 删除中间层与 app 副本资源

**Files:**
- Delete: `shared/.../ui/res/UiStrings.kt`、`shared/src/desktopMain/.../ComposeResourcesStringTable.kt`、
  `app/.../AndroidUiStrings.kt`、`app/src/test/.../TestUiStrings.kt`、`shared/.../ui/probe/ResProbe.kt`
- Delete: `app/src/main/res/drawable/`（39 个）、`app/src/main/res/values/strings.xml` 缩减到 12 条
- Modify: `app/.../AndroidApp.kt`（删 `LocalStringTable` / `LocalIconTable` provide）
- Modify: `desktop/.../Main.kt`（删 `UiStringsProvider.install`）
- Modify: `desktop/.../ui/DesktopTray.kt`（删 `uiString` import，`ComposeResourcesIconTable.icon` 改 `painterResource`）

**Interfaces:**
- Consumes: Task 1–9 全部完成
- Produces: `grep -rn "uiString\|uiIcon\|StringTable\|IconTable"` 归零

- [ ] **Step 1: 删除中间层文件**

```bash
git rm shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/res/UiStrings.kt
git rm shared/src/desktopMain/kotlin/top/cyixlq/cymusic/ui/res/ComposeResourcesStringTable.kt
git rm app/src/main/java/top/cyixlq/cymusic/AndroidUiStrings.kt
git rm app/src/test/java/top/cyixlq/cymusic/TestUiStrings.kt
git rm shared/src/commonMain/kotlin/top/cyixlq/cymusic/ui/probe/ResProbe.kt
```

- [ ] **Step 2: 删 app 副本资源，保留系统例外**

先确认例外集合（这 12 条 key 必须留在 `:app`）：

```
app_name
tip
request_permission
go_setting_notification
need_notification_permission
reject_notification_permission_forever
go_setting_notification_error
play_error
play_error_quality
play_error_quality_skip
play_error_file_removed
play_error_file_removed_skip
```

`app/src/main/res/values/strings.xml` 重写成只含这 12 条；`app/src/main/res/drawable/` 整个删除。

- [ ] **Step 3: 清理注入点**

- `AndroidApp.kt`：删除 `LocalStringTable provides AndroidStringTable` 与
  `LocalIconTable provides AndroidIconTable`，以及对应的 import
- `Main.kt`：`installDesktopWiring()` 里删除 `UiStringsProvider.install(...)`
- `DesktopTray.kt`：`ComposeResourcesIconTable.icon("ic_app_logo")` 改
  `painterResource(Res.drawable.ic_app_logo)`，删 `ComposeResourcesIconTable` 与 `uiString` 的 import
- **`HomeScreenFormFactorScreenshotTest.kt`**：删除 `WithTestUiStrings { … }` 包裹
  （`import top.cyixlq.cymusic.WithTestUiStrings` 一并删除）。删掉 `TestUiStrings.kt` 后
  这里会编译失败；去掉包裹后 `PlaylistsPage` 直接读 `Res`，Robolectric 能读到 `.cvr`（Task 1 已验证）。
  这是**唯一**引用该桩的测试文件，改完 `grep -rn "WithTestUiStrings" app/src/test` 应无输出。

- [ ] **Step 3b: 加固探针测试，消除「同值误导」**

Task 1 的 `ComposeResourcesProbeTest` 断言的 `"播放全部"` 与 app `R.string.play_all` 同值。
探针本身走 `Res`，今天是对的；但将来有人看到它变红，可能改成读 app `R` 从而假绿。
Task 10 删掉 app 的 `play_all` 之后这个隐患自然消失，但要留一条断言防止回退：

在 `ComposeResourcesProbeTest` 里追加两个用例：

1. 断言一个**只存在于 shared** 的文案（任选一条 shared 有、app 没有的 key；
   Task 10 之后除 12 条例外集外都是）。实现者选一条具体的 key 并写进断言。
2. **百分号格式化回归**：`stringResource(Res.string.value_percent, 50)` 必须渲染成 `50%`，
   不能是 `50%%`。Task 2 把 `%%` 改成 `%` 修好了这个问题，但当前没有任何测试守着它；
   `strings.xml` 一旦被改回 `%%`，只有真机渲染才发现。

同时在该测试的 KDoc 里写明：「本测试必须经 `Res` 取资源；改成 app `R` 会让它失去意义」。

- [ ] **Step 4: 全仓确认归零**

Run:
```bash
grep -rn 'uiString(\|uiIcon(\|StringTable\|IconTable\|UiStringsProvider' shared/src app/src desktop/src --include=*.kt
```

Expected: 无输出

- [ ] **Step 5: 全量验证**

Run:
```powershell
.\gradlew.bat :app:testProDebugUnitTest :app:testStdDebugUnitTest :shared:desktopTest :desktop:desktopTest --console=plain
.\gradlew.bat :app:verifyRoborazziProDebug --console=plain
.\gradlew.bat :app:assembleRelease --console=plain
```

Expected: 全绿；`assembleRelease` 通过（含 R8 与 `verifyReleasePlugin`）。

- [ ] **Step 6: 提交**

```bash
git add -A
git commit -m "refactor(res): 删除 StringTable/IconTable 中间层与 app 副本资源

文案与图标单一来源：Compose Resources。
app 只保留 Android 系统通道所需的 12 条字符串与启动图标。"
```

---

### Task 11: 收尾与文档

**Files:**
- Modify: `AGENTS.md`（新增「资源」章节）
- Modify: `docs/superpowers/specs/2026-12-04-phase9-refinement-design.md`（补记探针结论）

**Interfaces:**
- Consumes: Task 1–10
- Produces: 后续批次可遵循的资源使用规则

- [ ] **Step 1: 更新 AGENTS.md**

在「编码约定」下新增：

```markdown
## 资源（文案 / 图标）

- 文案与图标单一来源：`shared/src/commonMain/composeResources/`
- UI 代码直接用 `stringResource(Res.string.x)` / `painterResource(Res.drawable.x)`
- `painterResource` 必须 import `org.jetbrains.compose.resources.painterResource`，
  不是 `androidx.compose.ui.res.painterResource`（后者只收 `Int`）
- 需要按枚举选资源时，写返回 `StringResource` / `DrawableResource` 的穷尽 `when`
  （见 `ui/res/ResourceLabels.kt`），不要返回字符串 key
- `:app` 只保留 Android 系统通道资源（`app_name`、通知权限提示、`play_error*`、启动图标）
```

- [ ] **Step 2: 补记探针结论**

在 spec 的 §5.1 末尾追加实测结果（APK 内 `.cvr` 数量、Robolectric 是否可读、是否退回方案 B）。

- [ ] **Step 3: 提交**

```bash
git add AGENTS.md docs/superpowers/specs/2026-12-04-phase9-refinement-design.md
git commit -m "docs: 记录资源单一来源的用法与探针结论"
```

---

## 自检记录

**Spec 覆盖**：§5.1 全部落点（探针 → 删副本 → 删中间层 → 285+85 调用点 → 动态 key 收敛）分别由 Task 1 / 10 / 10 / 3–8 / 2 覆盖；§7 的资源验收（APK `.cvr` > 0、`uiString` 归零）在 Task 1 Step 3 / Step 5 与 Task 10 Step 4 有机械检查。

**Task 1 的探针逻辑已修正**：初稿让现有截图测试充当探针是假通过——那些测试经
`AndroidStringTable` 读 app 的 `R`，不碰 Compose Resources。现在改成新建
`ComposeResourcesProbeTest`，只依赖 `Res`，能真正验证 `.cvr` 在 Robolectric 下可读。

**类型一致性**：`qualityLabelOf` / `platformLabelOf` / `playlistSortLabelOf` / `homeTabTitleOf` /
`playModeIconOf` 在 Task 2 定义，Task 5/6/7/8 引用的名字与返回类型一致；`Toaster.showRes`
在 Task 9 定义并使用，无旧名残留。

**比例**：计划 11 个 Task，其中 6 个是机械替换（每批一个提交），无代码转写。

**Review Focus 对应**：第 1 条在 Task 1 Step 4；第 2 条在 Task 2 Step 1；第 3 条写在 Task 3 Step 1 与 AGENTS.md；第 4 条在 Task 2 的整体设计（返回资源对象）；第 5 条在 Task 10 Step 2 的 12 条例外清单。
