---
id: architecture-navigation
title: 三栏导航与返回语义
category: architecture
tags: [navigation, adaptive, back-stack, list-detail]
sources:
  - AGENTS.md#导航与三栏
updated: 2026-12-12
status: current
---

# 三栏导航与返回语义

## 三栏布局

大屏用 `ListDetailSceneStrategy`：导航区 / 内容页（首页，`listPane`）/ 第三栏（`detailPane`）。

## 返回行为为什么固定为 `PopUntilContentChange`

返回行为固定为 `BackNavigationBehavior.PopUntilContentChange`。**不能换回默认的
`PopUntilScaffoldValueChange`**：`[Home, Search]` 与 `[Home, Search, X]` 的窗格值相同，
一次返回会连弹两个条目，把搜索页连同查询词一起丢掉。

## 单栏回退

`shouldHandleSinglePaneLayout` 保持默认 `false`：窄屏必须回退到 `NavDisplay` 的单页场景，
由它接管返回栈。打开后 Material3 scaffold 会接管单栏，返回语义与现有实现完全不同。

## 第三栏空态：哨兵机制

空态有两层：宽屏且没有别的 detail 条目时，栈里会补一个 `Route.DetailPlaceholder` 哨兵；
`listPane(detailPlaceholder = { DetailPlaceholder() })` 是兜底（策略在宽屏下确实会渲染它，
实测 adaptive 1.3.0 / 1280dp / 栈只有 `[Home]` 时占位可见，但 `paneCount` 的算法属于实现细节，
不保证跨版本）。

哨兵**只由** `maintainDetailSentinel(backStack, isWide)` 在**宽度变化**时维护
（`LaunchedEffect(isWide)`）。不要在每次栈变化时补哨兵：返回弹掉哨兵、effect 又加回来，
会形成退不出去的循环。`openAsDetail` 之后栈里没有哨兵是**对的**。

窄屏要删掉**全部**哨兵，不能只弹栈顶那个——宽屏下压入详情后哨兵会被埋在中间。

## 替换 vs 入栈

**由调用方声明，不按路由类型判断**：

| 场景 | API | 语义 |
|---|---|---|
| 内容页（首页）点出 | `LocalNavController.openAsDetail` | 删掉 `Home` 之上的全部条目再压入 |
| 第三栏页面内部点出 | `openAsChild` | 只弹掉连续在栈顶的 `Player` 再压入 |

搜索页在第三栏里点歌单**必须** `openAsChild`，否则查询词连整页结果一起被弹掉；
从播放页打开任何页面都要先弹掉 `Player`，否则会拼出空窗格。

## 整页路由与导航区

只有 `Route.Player` 是整页路由（竖滑转场、无窗格元数据）；其余路由一律 `detailPane()`，
窄屏下占满一栏、宽屏下与首页并排。

导航区的条件是「栈里还有 `Home` 且栈顶不是 `Player`」，**不是**「栈顶是不是 `Home`」——
栈顶是详情时首页仍作为列表窗格显示着，隐藏导航区用户就困住了。

## 返回箭头

`isDetailPane()` 在 `navgation/PaneMode.kt`，读 Material3 自己算出的窗格状态，不手写宽度断点；
无 scene 作用域（窄屏单栏）时恒为 `false`，箭头照常显示。

`AddToPlaylistScreen`（取消）、`BatchSongsScreen` / `BatchSwitchScreen`（关闭）用的是文字按钮，
**有意保留**：桌面没有系统返回键，隐藏后这三页无法退出。

---

相关条目：[模块划分](overview.md)

约束见 [`AGENTS.md#导航与三栏`](../../../AGENTS.md#导航与三栏)。
