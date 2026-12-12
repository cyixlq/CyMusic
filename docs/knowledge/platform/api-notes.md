---
id: platform-api-notes
title: 五平台接口知识
category: platform
tags: [platform-api, kw, wy, tx, mg, kg, live-smoke]
sources:
  - AGENTS.md#平台数据层注意事项
  - AGENTS.md#实网测试开关
updated: 2026-12-12
status: current
---

# 五平台接口知识

平台接口是**非官方接口**，字段与格式可能随时变化。各平台候选音质都必须经
`availableQualitiesOf()` 过滤（`flac24bit` 本期不参与候选）。
分页参数 `pn` 从 0 开始；界面页码从 1 开始，转换在平台层完成。

## 酷我（kw）

- 图片字段返回 `http://`，而 `targetSdk 36` 默认禁止明文流量，数据层统一改写为 `https://`；
  `img*.kwcdn.kuwo.cn` 证书不匹配，改写为 `img1.kuwo.cn` 同路径。
- 歌单详情接口一次返回整单（`rn=1000`），`pn` 翻页无数据；`KwPlatformApi` 整单取回后在内存分页。
- 歌词是三层编码：zlib 压缩 → base64 → `yeelion` 循环异或（`platform/kw/KwLyricDecoder`）。
- `getTagPlayList` 带 `order=new/hot` 返回**完全相同**的列表（标签下不吃排序）。

## 网易云（wy）

- `api/cloudsearch/pc` 的歌曲结构与 `api/v3/playlist/detail` 一致（`al`/`ar`/`dt`/`privilege`）。
- **`playlist/detail` 的 `tracks` 会被截断**（实测 `n=1000` 被忽略：111 首的歌单只返回 10 首），
  `trackIds` 才是完整的。按 `trackIds` 每批 100 首调 `song/detail`
  （一次 200 个 ID 实测可行，500 会 HTTP 400），`song/detail` 的 privileges 与 songs 一一对应。
- 热门评论固定 15 条、不可分页。
- 标签接口写死 `order=hot`。

## QQ 音乐（tx）

- 搜索走无需签名的 `client_search_cp`（结果含 `songid`，写入 `extra.songId`）。
- 歌单详情先取 `cdinfo` 的 `cdlist[0]`，`subcode=4000`（隐私拒绝）时回退 `uniform_get_Dissinfo`
  （与对标 `tx/songList.js` 一致，维护方已确认）。
- 歌词优先老接口的 Base64 LRC；QRC 接口的 `lyric` 是 3DES 加密，本期不解密。
- `get_category_content` 里 `titleid` 既是分类又是标签、两者互斥（标签下不吃排序）。

## 咪咕（mg）

- 搜索结果里歌曲 ID 在 `id` 字段（**不是** `songId`），评论与歌词接口要求这个数字 ID；
  `copyrightId` 另外放进 `extra`。
- 歌单广场用 `MIGUM2.0/v2.0/content/getMusicData.do`。
- 封面可能是相对路径 `/data/oss/...`，需补全为 `https://d.musicapp.migu.cn`。
- 歌词取 `lrcUrl` 或 `lyricUrl`，均是标准 LRC。
- 标签只有推荐（不吃排序）。

## 酷狗（kg）

- 歌单列表用 `yueku/v9/special/getSpecial` 的 `t` 参数（6 最热、7 最新），不需要 `infSign` 签名库。
  该接口与评论接口**只在 HTTP 上可用**（HTTPS 证书不匹配），是唯一使用明文地址的平台。
- 评论 `replys` 可能是 `""` 而非数组，必须用 `JsonElement` 接收。
- 歌词 KRC 需 `KgLyricDecoder`（去 4 字节头 → 16 字节 key 异或 → zlib → 时间标签转换）。
- **唯一能在标签下再分最新/最热的平台**：`getSpecial?c=标签&t=6/7`。
  实测 `{kw=false, kg=true, tx=false}`（守卫见 `PlaylistTagLiveSmokeTest`）。

## 歌单分类标签的共性结论

多数平台「不吃排序」，因此界面把分类做成**独立页签**（`PlaylistTab.Tags`），
不挂在「最新 / 最热」下面假装是子集。分类页签**不提供「全部」**：
不带标签的列表与「最新」是同一份数据。

## 实际可用性（2026-11-16 真机实测，fish_music v1.9.0）

五个平台 `kw`/`kg`/`tx`/`wy`/`mg` 的 `musicUrl` 均可解析并起播
（`wy`/`mg` 在旧「独家音源 v7」私有后端下曾稳定返回 `get music url failed`，
换成直连各平台的 fish_music 后已恢复）；`flac24bit` 全平台不可用（后端 502）。

可切换平台以 `PlatformRegistry.playable` 为唯一来源（当前为全部五个平台）。
若某平台日后再次无法解析地址，把它从 `playable` 移除即可；
`SettingsStore.platform()` 会把历史设置里不可播放的值回退到酷我。

## 实网测试

平台层的冒烟测试默认跳过（`assumeTrue`），需显式开启 `KW_LIVE_SMOKE` / `LIVE_SMOKE`。
`KwLiveSmokeTest` 覆盖歌单列表、歌单歌曲、榜单、搜索、歌词（含真实解码）；
`LiveSmokeTest` 覆盖其余四个平台的六类接口（歌单、歌单歌曲、榜单、搜索、歌词、评论）。

---

相关条目：[模块划分](../architecture/overview.md) · [音源插件运行时](../runtime/source-plugin.md)

约束见 [`AGENTS.md#平台数据层注意事项`](../../../AGENTS.md#平台数据层注意事项)。
