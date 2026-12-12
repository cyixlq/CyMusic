---
id: architecture-toast
title: Sonner 轻提示体系
category: architecture
tags: [toast, sonner, ui-message, error-seq]
sources:
  - AGENTS.md#提示sonner
updated: 2026-12-12
status: current
---

# Sonner 轻提示体系

## 为什么是 Sonner 0.3.9

轻提示统一走 Sonner（`io.github.dokar3:sonner` 0.3.9，代码里的包名是 `com.dokar.sonner`）。
**必须锁 0.3.9**：0.4/0.5 由 Kotlin 2.4.x 编译，与项目的 2.3.x 有元数据兼容风险。

## 提供与绘制必须分离

`LocalToaster` 由 `SonnerToasterProvider` 提供，必须是 `NavDisplay` 的**祖先**（`AppNav` 根部）；
渲染面 `SonnerToasterSurface` 画在 `NavigationSuiteScaffold` 收缩后的内容区里、全局卡片之后，
底部让出卡片高度。

**提供与绘制不能合并到一处**：放外面页面读不到 `LocalToaster`；
放根部又会压住底部导航栏。观察 `LocalToaster` 的组件（如 `PlaybackErrorToasts`）同样要在
provider 之内，否则读到的是 `NoopToaster`，提示静默丢弃。

## ViewModel 不弹提示：`UiMessage` 模式

需要提示的 ViewModel 暴露 `StateFlow<List<UiMessage>>`，
UI 层订阅后交给 `LocalToaster`，再回调 `consumeMessage(id)` 移除。

`UiMessage(id, res: StringResource, args, type)`：`StringResource` 是普通对象可以跨层，
解析（挂起的 `getString`）在 UI 层完成。id 必须唯一且单调递增，不能用时间戳（会撞号被去重）。

## 播放失败提示为什么只认 `errorSeq`

播放失败提示只认 `PlaybackState.errorSeq`，**不按错误文案去重**：`StateFlow` 对相同值不重发，
且 VLC 对每次失败都发同一句文案。

`engineErrorsAreFinal` 桌面为 `true`、Android 为 `false`：
Media3 的中间失败会被音质降级救回，弹出来就是「其实播出来了却提示失败」。
libVLC 对同一个坏媒体会连发多次 `error`，由 `engineErrorCountedForCurrentTrack` 吸收成一次。

---

相关条目：[播放链路](playback.md) · [桌面播放](desktop.md)

约束见 [`AGENTS.md#提示sonner`](../../../AGENTS.md#提示sonner)。
