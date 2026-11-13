# UI 设计说明：多源音乐与界面重构

| 项目 | 内容 |
|---|---|
| 状态 | v1.3，设计稿已交付并对照 M1/M2 数据层代码核对（v1.3：回应开发专家 7 问——`MyPlaylist.id` 改 `Long`、本地列表 `localVariant` 状态、收藏弹窗勾选只读、重命名用对话框、M3 菜单 4 项不含下载、底部导航由开发 M3 补上；v1.2：修正搜索封面规则 `web_albumpic_short`；v1.1：确认自建歌单封面/收藏量/榜单分组） |
| 日期 | 2026-11-02 |
| 依据 | `多源音乐与界面重构需求文档.md`（v0.4，R3/R4/R5/R6、Q19–Q23）；`多源音乐与界面重构技术方案.md`（6.2 能力矩阵、6.3 分页、附录 B 实测）；HEAD（`2747312`）现有代码 |
| 机器可读产物 | `doc/ui-spec/ui-spec.json`（组件规格、状态机、实体字段、路由、文案，供开发专家 Agent 直接消费） |

## 0. 设计思路与关键决策（30 秒版）

沿用现有 Material 3 动态取色体系与液态玻璃迷你播放器，不引入新视觉语言；改版集中在**信息结构**（三分页 + 详情页）与**数据驱动的降级态**。三个关键决策：

1. **封面策略统一为"数据层给最终值，UI 只消费 `cover` 字段"**：歌单卡片用歌单顶层 `pic`（可用）；歌单单曲回退链 `albumpic` → 歌单顶层 `pic`（`albumpic` 非空比例 12/20、15/17，少数为空；歌单单曲 DTO 无 `web_albumpic_short` 字段，回退链不含该层）；**搜索结果用数据层返回的 `web_albumpic_short` 真实封面**（v1.2 修正：早期 `MVPIC` 全空的实测结论已过时，数据层已提供真实封面）。所有场景 `cover` 为空或加载失败时显示占位图 `ic_thumb_placeholder`。
2. **榜单详情不建页面**（Q22）：榜单列表正常展示，点击弹 Toast「榜单详情暂不可用」，不进入详情页、不留死路由。
3. **所有列表统一四态状态机**（loading / empty / error / success），错误态带重试按钮，空态与错误态文案分离（R3 需求 9）。

## 1. 目标用户与场景

- 目标用户：个人手机音乐用户，单设备、无账号（本期无登录与云同步），使用频率高（每日多次打开）。
- 核心任务：找歌（搜索 / 歌单 / 榜单）→ 播放 → 收藏到自建歌单 → 下载。
- 设备：Android 手机为主（minSdk 24），竖屏单栏布局；不设计平板/横屏专属布局（播放器现有 600dp 断点逻辑保留，不在本期改动范围）。
- 认知负担控制：主流程（首页 → 详情 → 播放）三步内完成；平台切换、缓存、音质等低频操作全部收进设置页。

## 2. 核心流程

```mermaid
flowchart TD
    A[首页·歌单（默认落地页）] -->|点击歌单卡片| B[歌单详情]
    A -->|底部导航| C[首页·榜单]
    A -->|底部导航| D[首页·我的]
    A -->|顶部搜索图标| E[搜索页]
    C -->|点击榜单卡片| F[Toast：榜单详情暂不可用]
    D -->|点击自建歌单| G[自建歌单详情]
    D -->|设置入口| H[设置页]
    B -->|播放全部 / 点击歌曲| I[播放器]
    E -->|点击歌曲| I
    G -->|播放全部 / 点击歌曲| I
    I -->|收藏按钮| J[歌单选择框]
    I -->|评论按钮| K[评论面板]
    B -->|歌曲条目菜单| J
    B -->|歌曲条目菜单| L[下载（选音质）]
```

主流程无断点：任何列表页都能到达播放器；榜单页是唯一"半断点"，用 Toast 明确告知而非静默无响应。

## 3. 信息架构

```
首页（Scaffold：TopAppBar + 内容区 + 迷你播放器 + NavigationBar）
├─ 歌单（默认页）
│   ├─ 页签：最新 / 最热（kw、kg、tx）；最热（wy）；推荐（mg）
│   └─ 歌单卡片列表（每页 30，滚动加载）
│       └─ 歌单详情（信息头 + 播放全部/加入播放队列 + 歌曲列表每页 50）
├─ 榜单
│   └─ 榜单卡片列表（动态树，31 个 source=1 节点，按树分组节点做分组标题，不分页）
│       └─ 点击 → Toast「榜单详情暂不可用」（Q22，不建页面）
└─ 我的
    ├─ 自建歌单列表（Room）
    │   └─ 自建歌单详情（歌曲列表 + 播放全部 + 移除歌曲 + 重命名/删除）
    └─ 设置入口 → 设置页（R5 六项）
搜索页（独立路由，仅歌曲搜索，Q23 不展示歌单搜索入口）
播放器（全屏，新增收藏、评论按钮）
```

## 4. 设计令牌（Design Tokens）

### 4.1 颜色

沿用 `CyMusicTheme` 的 Material 3 动态取色（Android 12+ 取系统主题色，回退色板为现有 `Color.kt` 的 Purple 系）。**不新增品牌色**，全部语义色取自 `MaterialTheme.colorScheme`：

| 令牌 | 取值（colorScheme 角色） | 用途 |
|---|---|---|
| `text.primary` | `onBackground` | 标题、歌曲名 |
| `text.secondary` | `onSurfaceVariant` | 歌手、作者、副标题 |
| `text.tertiary` | `onSurfaceVariant` + 54% 不透明度 | 播放量、时长、更新说明 |
| `surface.card` | `surfaceVariant` | 歌曲条目、榜单卡片背景（沿用 `SongListItem` 现状） |
| `surface.page` | `background` | 页面底色 |
| `accent.primary` | `primary` | 选中页签、主按钮、选中态 |
| `accent.onPrimary` | `onPrimary` | 主按钮文字 |
| `outline.default` | `outline` | 描边按钮、分割线 |
| `state.error` | `error` | 错误态图标与文字 |
| `state.disabled` | `onSurface` + 38% 不透明度 | 置灰音质项（Q10） |

对比度：`text.primary`/`surface.page` 与 `text.secondary`/`surface.page` 在 M3 默认色板下均满足 WCAG AA（≥4.5:1）；`text.tertiary` 仅用于非关键信息（播放量、时长），允许 AA 大字号标准（≥3:1）。

### 4.2 字体

沿用 `Typography`（`FontFamily.Default`），本期使用的样式：

| 令牌 | 字号/字重/行高 | 用途 |
|---|---|---|
| `text.title` | 22sp / Bold / 28sp | 顶栏标题、详情页歌单名 |
| `text.itemTitle` | 16sp / Medium / 24sp | 歌曲名、歌单卡片名、榜单名 |
| `text.body` | 14sp / Normal / 20sp | 歌手、作者、简介 |
| `text.caption` | 12sp / Normal / 16sp | 播放量、时长、歌曲数、更新说明 |
| `text.label` | 14sp / Medium / 20sp | 按钮文字、页签、菜单项 |

### 4.3 间距与圆角

基准 4dp，全部取 4 的倍数：

| 令牌 | 值 | 用途 |
|---|---|---|
| `space.xs` | 4dp | 图标与文字间距 |
| `space.sm` | 8dp | 卡片内元素紧凑间距 |
| `space.md` | 12dp | 列表项内边距（横向） |
| `space.lg` | 16dp | 页面边距、区块间距 |
| `space.xl` | 24dp | 详情页头部区块间距 |
| `radius.cover` | 12dp | 方形封面（卡片、条目） |
| `radius.card` | 16dp | 歌单卡片、榜单卡片 |
| `radius.item` | 18dp | 歌曲条目（沿用 `SongListItem` 现状） |
| `radius.button` | 20dp | 按钮（M3 默认 FullRounded 沿用） |

### 4.4 图标与触控

- 图标：Material Symbols，24dp；触控目标统一 48×48dp（`IconButton` 默认）。
- 底部导航：M3 `NavigationBar` 默认高度 80dp。

## 5. 组件规格

### 5.1 首页框架（HomeScreen 改造）

| 区域 | 规格 | 行为 |
|---|---|---|
| 顶栏 | M3 `TopAppBar`；标题 = 当前页名（歌单/榜单/我的），`text.title`；右侧搜索 `IconButton`（`search` 图标，现有资源） | 点击搜索 → 路由 `search` |
| 内容区 | `HorizontalPager` 三页（歌单/榜单/我的），保留现有 `layerBackdrop` 液态玻璃效果 | 与底部导航双向同步；返回后停留在原页原 Tab（R3 验收 1） |
| 迷你播放器 | 保留现有 `PlayerCard`，不改动 | — |
| 底部导航 | M3 `NavigationBar` 三项：歌单（`library_music`）、榜单（`leaderboard`）、我的（`person`）；图标 + 文字标签 | 默认选中"歌单"（Q19） |

### 5.2 歌单页（PlaylistsPage）

| 元素 | 规格 | 数据依据 |
|---|---|---|
| 页签 | M3 `PrimaryTabRow`，`text.label`；页签集合由平台能力决定：kw/kg/tx = [最新, 最热]；wy = [最热]；mg = [推荐]（技术方案 6.2、D1） | 切换页签 = 重新请求第 1 页 |
| 卡片网格 | 两列 `LazyVerticalGrid`，列间距 12dp、行间距 16dp，页面左右边距 16dp | 每页 30 条（技术方案 6.3），滚动到底加载下一页 |
| 加载/空/错误 | 统一四态状态机（§7） | R3 需求 9 |

**歌单卡片（PlaylistCard）**

| 元素 | 规格 | 数据来源 |
|---|---|---|
| 封面 | 1:1 正方形，`radius.cover` 12dp，`ContentScale.Crop`，Coil 加载；加载中与失败均显示占位图 `ic_thumb_placeholder`（现有资源） | **歌单顶层 `pic`（附录 B：可用，作为歌单卡片封面）** |
| 名称 | `text.itemTitle`，最多 2 行，超出省略 | `name` |
| 作者 | `text.body`，1 行省略 | `uname` |
| 播放量 | `text.caption`，`text.tertiary`；格式：`play_count_format`（<1万 原值；≥1万 `x.x万`；≥1亿 `x.x亿`） | `listencnt` |
| 整卡 | `radius.card` 16dp，背景 `surface.card`，内边距 8dp（封面外圈） | 点击 → 路由 `playlist_detail/{platform}/{id}` |

### 5.3 歌单详情（PlaylistDetailScreen）

| 区域 | 规格 |
|---|---|
| 头部 | 左：封面 100×100dp（`radius.cover`）；右：名称 `text.title`（2 行省略）、作者 `text.body`、`收藏 {favorcnt 格式化} · {total} 首`（`text.caption`）、简介 `text.body`（最多 3 行，可展开） |
| 操作行 | 「播放全部」M3 `Button`（`ic_play_circle_fill` + 文字，`weight=1`）；「加入播放队列」M3 `OutlinedButton`（`outline_playlist_add_24` + 文字，`weight=1`）；沿用 `SongCollectionActions` 布局，**文案按 Q18 改为"加入播放队列"** |
| 歌曲列表 | `SongListItem`（§5.6），每页 50 条（技术方案 6.3），滚动加载 |
| 歌曲封面 | 回退链 `albumpic` → 歌单顶层 `pic`（`albumpic` 非空比例 12/20、15/17，少数为空需回退；回退链由数据层实现，UI 只消费最终 `cover` 字段，为空时显示占位图） |

### 5.4 榜单页（BoardsPage）

| 元素 | 规格 | 数据依据 |
|---|---|---|
| 列表 | 单列 `LazyColumn`，**按动态树的分组节点做分组标题**（v1.1 确认）：每组一个分组标题 + 该组下的榜单卡片；组内行间距 8dp，页面边距 16dp | 动态树 `qukudata`，仅 `source=1` 的 31 个节点（附录 B），**不分页**（一次性列表） |
| 分组标题 | `text.caption`，`text.tertiary`，左内边距 16dp、上 16dp、下 8dp；`group` 为空的节点归入默认组（组名由数据层给定，如「全部」） | 分组名来自动态树父节点；数据层在 `Board` 实体上提供 `group` 字段 |
| 榜单卡片（BoardCard） | 横向：封面 72×72dp（`radius.cover`，Coil，失败占位）；名称 `text.itemTitle` 1 行；更新说明 `text.caption` `text.tertiary` 1 行省略；整行背景 `surface.card`，`radius.card`，内边距 12dp | 封面、名称、更新说明来自榜单实体 |
| 点击行为 | **不进入详情页**：弹 Toast「榜单详情暂不可用」（`board_detail_unavailable`），短显 2s（Q22） | 加密规则阻塞（附录 B），后续接入后改为路由 `board_detail/{platform}/{id}`，页面结构与歌单详情一致（R3 需求 5） |

### 5.5 我的页（MinePage）

| 元素 | 规格 |
|---|---|
| 头部行 | 标题「自建歌单」`text.title` + 右侧「新建」`TextButton`（`add` 图标 + 文字）→ 弹新建歌单对话框（输入名称，确认创建，Q9） |
| 歌单列表 | 单列，行高 72dp：封面 56×56dp（`radius.cover`；**自建歌单封面 = 第一首歌的封面，无歌曲时用占位图**）、名称 `text.itemTitle`、`{n} 首` `text.caption`；点击 → 自建歌单详情。**本地 Room 列表用 `localVariant` 状态策略（v1.3）：省略首屏 loading 转圈，直接渲染，无数据 → 空态，DB 异常 → 错误兜底** |
| 空态 | 插画位（占位图 64dp）+「还没有歌单，点右上角新建」`text.body` `text.secondary` |
| 设置入口 | 列表底部独立行：`settings` 图标 + 「设置」`text.itemTitle`，点击 → 路由 `settings` |

**自建歌单详情（MyPlaylistDetailScreen）**：头部（名称**点击弹重命名对话框**——预填当前名称、空名称禁用确认按钮，v1.3 明确为对话框形态而非行内输入框；`{n} 首`）+ 操作行（「播放全部」+ 右侧 `IconButton` 删除，删除需确认对话框）+ 歌曲列表（条目菜单含「移除」，R4/Q9；本地列表用 `localVariant`）。

### 5.6 歌曲条目（SongListItem，改造现有组件）

| 元素 | 规格 | 说明 |
|---|---|---|
| 封面 | 62×62dp，`radius` 14dp（沿用现状）；加载中/失败/无数据 → 占位图 `ic_thumb_placeholder` | 各场景封面来源见 `coverPolicy`（搜索结果用 `web_albumpic_short`，§5.8） |
| 名称 | `text.itemTitle` 1 行省略 | — |
| 副行 | 歌手 · 专辑（有专辑名时）`text.body` `text.secondary` 1 行省略 | — |
| 时长 | `text.caption` `text.tertiary`，`m:ss` 格式，右对齐 | 公用实体 `duration` |
| 菜单按钮 | `more_vert` `IconButton`（48dp 触控） | 见 §5.7 |
| 整条 | 背景 `surface.card`，`radius.item` 18dp，内边距 10dp，上下间距 3dp（沿用现状） | 点击 = 播放 |

### 5.7 歌曲菜单（SongOverflowMenu，改造）

菜单项顺序（图标 + 文字，`text.label`）：

| 顺序 | 菜单项 | 图标 | 行为 | 里程碑 |
|---|---|---|---|---|
| 1 | 播放 | `play_arrow` | 立即播放 | M3 |
| 2 | 下一首播放 | `skip_next` | 插入当前曲目之后（现有逻辑） | M3 |
| 3 | 加入播放队列 | `playlist_add` | 追加队尾，不自动播放（Q18/Q20）；Toast「已加入播放队列」 | M3 |
| 4 | 添加到歌单 | `favorite_border` | 弹歌单选择框（§5.9） | M3 |
| 5 | 下载 | `download` | 弹音质选择框（§5.10） | M4/M6 |

**M3 交付范围（v1.3 确认）**：菜单交付前 4 项（播放、下一首、加入队列、添加到歌单），**下载项 M3 不出现**（属 M4/M6，下载入口 M2 已移除）。

自建歌单详情内的条目菜单将第 1–3 项替换为「移除」（`delete`，M3），保留下载（M4/M6）。

### 5.8 搜索页（SearchScreen，改造）

| 元素 | 规格 | 数据依据 |
|---|---|---|
| 输入行 | 返回 `IconButton` + 输入框（M3 `OutlinedTextField`，无占位提示文字，`text.body`）+ 清空 `IconButton`（有内容时显示） | — |
| 结果操作行 | 「播放全部」「加入播放队列」（同 §5.3 操作行） | — |
| 结果列表 | `SongListItem`，每页 30 条（技术方案 6.3），滚动加载 | — |
| **封面** | 使用数据层返回的 `web_albumpic_short` 真实封面，Coil 正常加载；`cover` 为空或加载失败时显示占位图 `ic_thumb_placeholder` | **v1.2 修正**：早期附录 B 中 `MVPIC` 全空的实测结论已过时，数据层现以 `web_albumpic_short` 提供真实封面；UI 正常加载封面，不再恒为占位图 |
| 空态 | 「没有搜索结果~~~」（现有 `no_result` 文案保留） | — |
| 错误态 | 「搜索异常啦~~~」+「重试」`TextButton`（现有 `search_error` 文案保留，补重试按钮） | R3 需求 9 |
| 歌单搜索入口 | **不展示**（Q23：接口 `TOTAL=0`，待恢复后再接入） | 附录 B |

### 5.9 歌单选择框（PlaylistPickerSheet，新增）

底部 `ModalBottomSheet`：

| 元素 | 规格 |
|---|---|
| 标题 | 「添加到歌单」`text.title` |
| 列表 | 自建歌单行：名称 `text.itemTitle` + `{n} 首` `text.caption`；已包含该歌曲的歌单行尾显示 `check` 图标（`accent.primary`）。**勾选为只读指示，不可点击取消（v1.3 确认）**：本弹窗职责为"添加收藏"，取消收藏走自建歌单详情的"移除"；已收藏行点击仅 Toast「已在该歌单中」，不切换状态（唯一键 = 平台 + 歌曲 ID，同单不重复，R4 需求 2） |
| 勾选数据源 | `LibraryRepository.observeMembership(song): Flow<Set<Long>>`，行勾选 = 该歌单 `id` ∈ 集合（v1.3 确认） |
| 新增入口 | 列表首行「新建歌单」（`add` 图标）→ 行内变为输入框 + 确认，创建后直接收藏（与"我的"页的新建对话框形态不同，见 §10 决议 6） |
| 空态 | 「还没有歌单」+ 新建入口 |

### 5.10 下载音质选择框（DownloadQualitySheet，新增）

底部 `ModalBottomSheet`：

| 元素 | 规格 |
|---|---|
| 标题 | 「选择音质」`text.title`；副行：歌曲名 - 歌手 `text.body` `text.secondary` |
| 音质行 | 候选 = 插件 `inited` 声明 ∩ 本期可用（`flac`、`320k`、`128k`，技术方案 4.3），顺序固定 `flac24bit → flac → 320k → 128k` 中取交集；每行：音质名 `text.itemTitle` + 说明（`flac` = 「无损」，`320k`/`128k` = 「MP3」）；**不可选音质置灰**（`state.disabled`，Q10） |
| 下载中 | 选中行变为进度条（M3 `LinearProgressIndicator`，百分比文字 `text.caption`）；完成 → Toast「已下载到公共音乐目录」；失败 → 行内错误文字 `state.error` +「重试」（R4 需求 5，不静默换音质） |
| 文件命名 | 「歌名 - 歌手」（技术方案 D6），UI 不展示，仅约束数据层 |

### 5.11 播放器（PlayerScreen，增量改造）

| 元素 | 规格 |
|---|---|
| 收藏按钮 | 控制行新增 `IconButton`：未收藏 `favorite_border`，已收藏（在任一自建歌单中）`favorite` 填充 + `accent.primary`；点击 → 歌单选择框（§5.9）（R6 需求 1） |
| 评论按钮 | 控制行新增 `IconButton`：`mode_comment`；点击 → 评论面板（§5.12） |
| 下载 | 现有下载按钮改为打开下载音质选择框（§5.10），移除浏览器下载入口（Q10） |
| 其余 | 封面、歌词、进度、模式切换、队列入口均不改动 |

### 5.12 评论面板（CommentSheet，新增）

`ModalBottomSheet`（可拖高至 90% 屏高）：

| 元素 | 规格 |
|---|---|
| 页签 | 「热门评论」「最新评论」M3 `PrimaryTabRow`（R6 需求 2） |
| 评论条目 | 头像 40dp 圆形（失败占位）+ 用户名 `text.body` `text.secondary` + 内容 `text.body`（最多 4 行，可展开）+ 时间 `text.caption` `text.tertiary` |
| 加载 | 每页 20 条（技术方案 6.3）；底部「加载更多」；wy 最新 / mg 最新仅支持顺序加载（技术方案 6.4），UI 统一为"加载更多"，不提供跳页 |
| 状态 | 加载中（居中 `CircularProgressIndicator`）；空态「暂无评论」；错误态「加载失败」+「重试」 |
| 切歌 | 切换歌曲时清空面板状态并重新加载，不显示上一首歌的评论（R6 验收 3） |

### 5.13 设置页（SettingsScreen，新增）

单列 `LazyColumn`，分组卡片（组标题 `text.caption` `text.tertiary`，行高 56dp，图标 24dp + 标题 `text.itemTitle` + 右侧控件）：

| 分组 | 行 | 控件 | 说明 |
|---|---|---|---|
| 播放 | 播放时自动缓存 | M3 `Switch` | 默认开（R5） |
| 播放 | 自动缓存上限 | 点击弹单选框：不缓存 / 500MB / 1GB / 2GB / 4GB / 8GB（默认）/ 自定义上限；自定义弹输入框，范围 500MB–64GB（技术方案 8.2） | 行尾显示当前值 `text.body` `text.secondary` |
| 播放 | 清除缓存 | 点击执行，二次确认对话框；行尾显示当前占用 `text.body` `text.secondary` | 仅清自动缓存，不影响下载文件（Q11） |
| 播放 | 默认播放音质 | 单选框：插件声明 ∩ 本期可用（`flac`、`320k`、`128k`） | 只影响之后加入队列的歌曲（D3） |
| 数据源 | 当前音乐源平台 | 单选框：酷我 / 酷狗 / QQ 音乐 / 网易云音乐 / 咪咕 | 切换后歌单与榜单按新平台刷新（R3 需求 10） |
| 显示 | 桌面歌词 | M3 `Switch` | 未授权悬浮窗时点击 → 系统设置引导；拒绝后保持关闭（Q12） |
| 关于 | 使用声明 | 点击弹对话框：数据来源为非官方接口、风险自负（Q17） | — |

## 6. 交互与状态定义

### 6.1 列表四态状态机（所有列表统一：歌单、榜单、歌单详情歌曲、搜索、自建歌单、评论）

```mermaid
stateDiagram-v2
    [*] --> loading
    loading --> success: 返回非空
    loading --> empty: 返回空
    loading --> error: 异常/断网
    empty --> loading: 重试/刷新/切页签
    error --> loading: 点击重试
    success --> loading: 下拉刷新 / 滚动加载下一页（仅底部局部 loading，不重置列表）
```

| 状态 | 视觉 | 实现复杂度 |
|---|---|---|
| loading（首屏） | 居中 `CircularProgressIndicator`（24dp） | 常规 |
| loading（翻页） | 列表底部行：`CircularProgressIndicator`（20dp）居中，高 48dp | 常规 |
| empty | 占位图 64dp + 文案 `text.body` `text.secondary`，垂直居中 | 常规 |
| error | 警告图标 48dp（`state.error`）+ 文案 + 「重试」`TextButton`，垂直居中 | 常规 |
| success | 正常列表 | 常规 |

**本地列表变体（`localVariant`，v1.3 确认）**：适用于本地 Room 列表（"我的"页歌单列表、自建歌单详情歌曲列表）。数据经 `Flow` 响应式更新、首屏为本地查询无网络往返，**省略首屏 loading 转圈**（避免毫秒级闪烁），直接渲染列表；无数据 → empty 态；DB 异常 → error 兜底（极少出现，保留重试更稳妥）。即本地列表 = empty + success（+ 可选 error），不显示 loading 转圈。

### 6.2 关键交互反馈

| 交互 | 反馈 |
|---|---|
| 加入播放队列 | Toast「已加入播放队列」（2s）；播放状态不变（Q20） |
| 下一首播放 | Toast「将在下一首播放」（现有文案） |
| 收藏成功 | 选择框关闭 + Toast「已收藏到 {歌单名}」 |
| 重复收藏 | 选择框内该歌单行显示已收藏态，点击 Toast「已在该歌单中」 |
| 点击榜单卡片 | Toast「榜单详情暂不可用」（2s）（Q22） |
| 下载完成/失败 | Toast / 行内错误 + 重试（§5.10） |
| 删除歌单 | 确认对话框「删除歌单 {名称}？其中 {n} 首歌曲的收藏关系将一并删除」 |
| 页面转场 | 沿用 Navigation 3 默认转场，不新增自定义动效 |

动效原则：仅使用 M3 内建动效（Toast、Sheet、Tab 指示器、进度条），不新增自定义动画。成本：全部常规。

## 7. 可访问性检查清单

- [x] 文字对比度：语义色映射见 §4.1，关键信息均达 WCAG AA
- [x] 触控目标：所有可点击图标 48×48dp；列表行高 ≥ 56dp
- [x] 不依赖颜色单一传达信息：已收藏 = 填充图标 + 位置；置灰音质 = 不透明度 + 不可点击；错误态 = 图标 + 文字
- [x] 图标按钮均有 `contentDescription`（沿用现有 `stringResource` 模式）
- [x] 文本溢出：全部单行/多行 + `TextOverflow.Ellipsis`，不截断语义
- [x] 动效均为 M3 内建短动效（<300ms），无循环动画，不触发前庭不适
- [ ] 键盘/焦点：Android 触屏场景不适用（TV 不在范围）

## 8. 实现成本标注

| 项 | 复杂度 | 说明 |
|---|---|---|
| 首页三分页、歌单/榜单/我的列表、详情页 | 常规 | M3 标准组件 + 现有 `SongListItem` 改造 |
| 歌单选择框、下载音质选择框、评论面板 | 常规 | `ModalBottomSheet` + 标准列表 |
| 设置页 | 常规 | 标准行 + 单选/开关/对话框 |
| 榜单点击 Toast（Q22 降级） | 常规 | 一行逻辑；后续接入详情时替换为路由 |
| 搜索结果占位图（附录 B） | 常规 | 数据层 `cover` 置空，UI 走现有 placeholder 分支 |
| 液态玻璃迷你播放器 | 不改动 | 沿用现有 `PlayerCard` + backdrop |

无高成本项。本期不引入新依赖（Coil、M3、Navigation 3 均已有）。

## 9. 文案清单（新增字符串资源）

| 资源名 | 文案 | 用途 |
|---|---|---|
| `tab_playlists` | 歌单 | 底部导航 |
| `tab_boards` | 榜单 | 底部导航 |
| `tab_mine` | 我的 | 底部导航 |
| `sort_latest` | 最新 | 歌单页签 |
| `sort_hot` | 最热 | 歌单页签 |
| `sort_recommend` | 推荐 | 歌单页签 |
| `add_to_queue` | 加入播放队列 | 操作行/菜单（Q18，替换 `add_to_play_list` 的展示文案） |
| `added_to_queue` | 已加入播放队列 | Toast |
| `board_detail_unavailable` | 榜单详情暂不可用 | 榜单点击 Toast（Q22） |
| `batch_add_to_playlist` | 添加到歌单 | 菜单/选择框标题 |
| `new_playlist` | 新建歌单 | 我的页/选择框 |
| `playlist_song_count` | %1$d 首 | 歌曲数 |
| `play_count_format` | %1$s | 播放量格式化容器 |
| `no_playlist` | 还没有歌单，点右上角新建 | 我的页空态 |
| `no_comment` | 暂无评论 | 评论空态 |
| `comment_load_error` | 加载失败 | 评论错误态 |
| `retry` | 重试 | 错误态按钮 |
| `setting_auto_cache` | 播放时自动缓存 | 设置 |
| `setting_cache_limit` | 自动缓存上限 | 设置 |
| `setting_clear_cache` | 清除缓存 | 设置 |
| `setting_desktop_lyric` | 桌面歌词 | 设置 |
| `setting_default_quality` | 默认播放音质 | 设置 |
| `setting_source_platform` | 当前音乐源平台 | 设置 |
| `setting_usage_notice` | 使用声明 | 设置 |
| `download_quality_title` | 选择音质 | 下载框 |
| `quality_flac` | FLAC · 无损 | 音质行 |
| `quality_320k` | MP3 · 320K | 音质行 |
| `quality_128k` | MP3 · 128K | 音质行 |
| `download_done` | 已下载到公共音乐目录 | Toast |
| `remove_from_playlist` | 移除 | 自建歌单菜单 |
| `delete_playlist_confirm` | 删除歌单 %1$s？其中 %2$d 首歌曲的收藏关系将一并删除 | 确认对话框 |
| `already_in_playlist` | 已在该歌单中 | Toast |

平台显示名：`platform_kw` 酷我、`platform_kg` 酷狗、`platform_tx` QQ 音乐、`platform_wy` 网易云音乐、`platform_mg` 咪咕。

## 10. 已确认问题

### v1.1（2026-11-02）

| 问题 | 结论 |
|---|---|
| 自建歌单封面 | 取**第一首歌的封面**；无歌曲时用占位图 |
| 歌单卡片是否展示收藏量 | **不展示**，仅歌单详情页展示收藏量（控制卡片信息密度） |
| 榜单列表是否分组 | **按动态树的分组节点做分组标题**（§5.4 已更新为分组渲染） |

### v1.3（2026-11-03，对照 M1/M2 数据层代码核对，回应开发专家 7 问）

| # | 问题 | 结论 |
|---|---|---|
| 1 | `MyPlaylist.id` 类型 | 改为 **`Long`**（Room 主键 `@PrimaryKey(autoGenerate=true)`，对应 `LibraryRepository.LocalPlaylist.id`）；原规格误写 `String`。`myPlaylistDetail` 路由参数标注 `Long`（路由传字符串，入页转 `Long`） |
| 2 | 首页底部导航归属 | **由开发专家在 M3 补上三项 `NavigationBar`**（歌单/榜单/我的）；歌单/榜单两页内容随 M3 一并交付，"我的"页同批填入。UI 侧不单独交付三页骨架，避免空壳页面 |
| 3 | 本地页面 loading 态 | 新增 **`localVariant`**：本地 Room 列表（"我的"页、自建歌单详情）**省略首屏 loading 转圈**，直接渲染 + empty + error 兜底（§6.1） |
| 4 | 收藏弹窗勾选语义 | **只读指示，不可点击取消**；数据源 = `LibraryRepository.observeMembership(song): Flow<Set<Long>>`（§5.9） |
| 5 | 重命名交互形态 | **弹对话框**（预填当前名称、空名称禁用确认），与删除/新建对话框形态统一，非行内输入框（§5.5） |
| 6 | "新建"两处形态 | **有意区分**：收藏弹窗内用行内输入（上下文连续、创建即收藏）；"我的"页用对话框（独立入口）。按规格分别实现 |
| 7 | M3 菜单交付范围 | **M3 交付 4 项**（播放、下一首、加入队列、添加到歌单），**下载项 M3 不出现**（属 M4/M6，下载入口 M2 已移除）（§5.7） |

无遗留待确认问题。
