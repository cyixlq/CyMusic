---
id: architecture-overview
title: 模块划分、入口流程与技术栈
category: architecture
tags: [module, entry-flow, tech-stack, kotlin-multiplatform]
sources:
  - AGENTS.md#架构
updated: 2026-12-12
status: current
---

# 模块划分、入口流程与技术栈

CyMusic 是 Kotlin Multiplatform 音乐应用，三个 Gradle 模块：

| 模块 | 职责 |
|---|---|
| `:app` | Android 应用壳、平台数据层、播放服务 |
| `:shared` | commonMain 数据与 Compose UI，Android + JVM/desktop 双目标 |
| `:desktop` | 桌面端入口与 vlcj 播放 |

技术栈：Kotlin + Jetpack/Compose Multiplatform、Navigation 3、Media3/ExoPlayer、Room、
QuickJS（运行 lx 音源插件）。

## 入口流程

`CyMusicApp` → `MainActivity` → `navgation/AppNav.kt`（NavDisplay + `rememberNavBackStack`，
路由定义在 `Route.kt`）。`CyMusicApp.onCreate` 初始化 `data/AppContainer`（Room 与平台仓库）
与 `utils/PlaybackRepository`。

## 包职责

- `model/bean/` — 公用实体：`Platform`、`Quality`、`Song`、`PlaylistSummary`、`Board`、
  `PageResult`、`PlayListItemInfo`。**UI 与播放只依赖这些类型，不引用平台 DTO。**
- `platform/` — 平台数据层。`PlatformApi` 定义统一接口（歌单、歌单歌曲、榜单、搜索、歌词、评论）；
  `PlatformRegistry` 注册五个平台的实现；`PlatformHttp` 是公共 HTTP 执行器；
  `CommentTime` 是公共评论时间格式化。子包：`kw`、`wy`、`tx`、`mg`、`kg`，各含 DTO、映射与平台 API。
- `source/` — 音源插件运行时。`SourceEngine` 在独立线程运行 QuickJS，
  加载 `assets/script/user-api-preload.js` 与 `res/raw/lx_music_source_fish.js`
  （fish_music v1.9.0，标准 lx 用户 API 音源，直连各平台），负责 `musicUrl` 解析；
  `SourceHttp` 代插件发 HTTP（含 gzip 与默认请求头处理）；`LxCrypto` 提供插件所需的 AES/RSA 原语；
  `LxResponse` 是回包实体。详见 [runtime/source-plugin.md](../runtime/source-plugin.md)。
- `data/local/` — Room：`CyMusicDatabase`（`cymusic.db` v1）、`PlaylistEntity`、`PlaylistSongEntity`、
  `PlaylistDao`。schema 导出到 `app/schemas/` 并纳入版本控制。
- `data/repository/` — `PlatformRepository`（平台数据 + 60 分钟列表缓存）、
  `LibraryRepository`（自建歌单增删改查、`Song` ↔ 实体转换）、`ListCache`。
- `ui/` — 按功能划分：`home`（三个页签的横向分页；导航栏与顶栏在 `navgation/AppNav`）、
  `playlists`（歌单列表/详情）、`boards`（榜单）、`mylist`（我的、自建歌单详情、收藏弹窗）、
  `search`、`player`、`widget`。各自持有 ViewModel，使用 `MutableStateFlow`（不引入状态管理库）。
- `MusicPlayerService` — Media3 `MediaSessionService`，播放核心。播放地址在加载时由
  `ResolvingDataSource` 通过 `SourceEngine` 解析；播放/暂停/队列逻辑走 `utils/PlaybackRepository.kt`。

## 相关条目

- [三栏导航](navigation.md) · [播放链路](playback.md) · [桌面播放](desktop.md)
- [音源插件运行时](../runtime/source-plugin.md) · [平台接口知识](../platform/api-notes.md)

约束见 [`AGENTS.md`](../../../AGENTS.md)。
