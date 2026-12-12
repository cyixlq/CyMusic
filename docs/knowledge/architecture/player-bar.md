---
id: architecture-player-bar
title: 全局迷你播放卡片
category: architecture
tags: [player, mini-bar, shell, backdrop]
sources:
  - AGENTS.md#全局迷你播放卡片
updated: 2026-12-12
status: current
---

# 全局迷你播放卡片

## 渲染位置

卡片是**全局唯一**的一份，由 `AppNav` 壳层渲染在 `NavigationSuiteScaffold` 的内容区里
（因此不会盖住左侧 rail / 底部导航栏）。

## 页面如何预留高度

页面按 `LocalGlobalPlayerBar.current` 给列表底部预留可滚动空间（无歌播放、播放页时为 0dp）。
三种既有写法：

1. 直接用 `PlayerScaffold` / `MiniPlayerScaffold` 的默认 `contentBottomPadding`；
2. 像 `BatchSongsScreen` / `AddToPlaylistScreen` 那样自己读这个局部；
3. 或像 `PlaylistsPage` / `BoardsPage` / `MinePage` 做成 `bottomContentPadding` 参数
   （默认值 `PLAYER_CARD_RESERVED_HEIGHT` 只服务于单独渲染一页的截图与测试），
   由 `HomeScreen` 传入当前实际的 `LocalGlobalPlayerBar.current`。

## 可见条件

`currentPlayInfo != null && 栈顶 !is Route.Player`。
它与「页面要预留多高」取自同一个判断，不能各算各的。

## backdrop

backdrop 也归壳层：`layerBackdrop` 包住 `HomeTopBar + NavDisplay`，玻璃折射的是真实内容
（顶栏 + 三栏）。页面自持的 backdrop 只能折射自己那一屏。

## 展开形态 vs 紧凑形态

展开形态（≥600dp）比紧凑形态多出「添加到歌单 / 评论 / 播放模式 / 上一首 / 下一首」。
进度**只有封面外圈的环**，没有可拖动进度条——要拖进度进播放页。

## 历史决策

`DesktopPlayerBar` 已删除，桌面不再有第二条播放条；`AppCapabilities.hostProvidesPlayerBar`
也一并删掉了。两端只有一条路径（播放条只存在于壳层这一份）。

---

相关条目：[三栏导航](navigation.md) · [播放链路](playback.md)

约束见 [`AGENTS.md#全局迷你播放卡片`](../../../AGENTS.md#全局迷你播放卡片)。
