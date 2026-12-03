# 阶段 5：桌面播放接通 实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 让 `PlaybackRepository` 完全依赖 `PlayerEngine` 接口而非 `MediaController`，从而在桌面端注入 `VlcPlayerEngine`，实现「桌面点歌能出声」。

**Architecture:** 现有 955 行的 `PlaybackRepository` 中，只有「队列操作」硬绑 Media3；快照持久化、歌词加载、音质降级、状态同步都是纯业务逻辑。改造策略是：先补全 `PlayerEngine` 接口的三处能力缺口，然后把 `PlaybackRepository` 从 `MediaController` 解耦为「引擎无关的编排层」，最后桌面端实现自己的启动入口。

**Tech Stack:** Kotlin 2.3.10 / Compose Multiplatform 1.13.0 / Media3 1.9.2（Android）/ VLCJ 4.12.1（桌面）/ quickjs-kt 1.0.19

**Spec:** `docs/superpowers/specs/2026-12-02-compose-multiplatform-design.md`（阶段 5）

## Global Constraints

- AGP 9.5.3 / Gradle 9.6.0 / compileSdk 37.2 / Kotlin 2.3.10 / minSdk 26（不得降级）
- **Android 播放行为零回归**：`:app:testProDebugUnitTest` 399 测试必须全绿，Roborazzi 截图基线不得变化
- `PlayerEngine` 接口**不得泄漏** Media3 或 VLCJ 的任何类型
- 播放状态语义必须两端一致：`PlaybackStatus` / `Mode` / `Snapshot` 的定义不变
- 每个 Task 结束必须：三端编译通过 + Android 399 测试 + shared 126 测试 + desktop 15 测试全绿

---

## 现状分析（写计划前实测）

### `PlaybackRepository` 的 Media3 耦合分布

| 区域 | 行数范围 | 是否依赖 Media3 | 处理方式 |
|---|---|---|---|
| 状态流与歌词缓存 | 70-108 | 否 | 原样保留 |
| 连接 MediaSession | 109-228 | **是**（`MediaController` 连接、`Player.Listener`） | 下沉到 `AndroidPlaybackHost` |
| 音质降级 / 失败跳过 | 229-337 | **部分**（`Player` 参数 + `PlaybackException`） | 抽成引擎无关逻辑 |
| 状态同步 | 338-371 | **是**（`getMediaItemAt` / `currentMediaItem`） | 用引擎快照替代 |
| 快照持久化 | 372-522 | **部分**（`MediaController` 参数） | 改为读引擎快照 |
| 媒体项构造 | 523-594 | **是**（`MediaItem` / `MediaMetadata`） | 下沉到适配器 |
| 队列操作 | 595-800 | **是**（20+ 处） | 改用 `PlayerEngine` |
| 歌词加载 | 800-845 | 否 | 原样保留 |

### `PlayerEngine` 接口的三处能力缺口

现有接口（阶段 3 定义）缺少这三项，导致 `PlaybackRepository` 无法完全解耦：

1. **读取任意索引的条目** —— `syncState` 用 `player.getMediaItemAt(i)` 构建播放列表快照
2. **读取当前条目** —— 多处用 `player.currentMediaItem` 取 `Song`
3. **读取 `playWhenReady`** —— `switchSource` 用 `isPlaying || playWhenReady` 判断是否恢复播放

### 桌面端缺失的启动编排

Android 有 `MusicPlayerService`（前台服务 + MediaSession + 通知 + 音频焦点），桌面没有对应物。
`PlaybackRepository` 的 `initialize(context: Context)` / `connect()` 是 Android 专属的。

---

## 文件结构

| 文件 | 职责 | 动作 |
|---|---|---|
| `shared/.../playback/PlayerEngine.kt` | 引擎契约 | 改：补 3 个读取方法 |
| `shared/.../playback/PlaybackCoordinator.kt` | **新建**：引擎无关的播放编排 | 从 `PlaybackRepository` 抽出队列/状态/歌词逻辑 |
| `shared/.../playback/PlaybackSnapshotStore.kt` | **新建**：快照序列化（纯 JSON） | 从 `PlaybackRepository` 抽出 |
| `app/.../playback/AndroidPlaybackHost.kt` | **新建**：Media3 连接 + 服务绑定 | 从 `PlaybackRepository` 抽出 |
| `app/.../utils/PlaybackRepository.kt` | Android 门面 | 改：委托给 `PlaybackCoordinator` |
| `app/.../playback/MediaPlayerEngine.kt` | Media3 适配器 | 改：补 3 个新方法 |
| `desktop/.../playback/VlcPlayerEngine.kt` | VLCJ 适配器 | 改：补 3 个新方法 |
| `desktop/.../playback/DesktopPlaybackHost.kt` | **新建**：桌面播放编排入口 | 无服务，直接持有引擎 |
| `desktop/.../ui/DesktopPlayerBar.kt` | **新建**：桌面播放栏 UI | 点歌 → 出声的最小闭环 |

**为什么这样拆：** `PlaybackCoordinator` 放 `:shared` 后，Android 与桌面走完全相同的队列/快照/歌词逻辑，差异只在注入的引擎。这正是三端化的核心价值。

---

### Task 1: 补全 PlayerEngine 接口

**Files:**
- Modify: `shared/src/commonMain/kotlin/top/cyixlq/cymusic/playback/PlayerEngine.kt`
- Modify: `app/src/main/java/top/cyixlq/cymusic/playback/MediaPlayerEngine.kt`
- Modify: `desktop/src/desktopMain/kotlin/top/cyixlq/cymusic/desktop/playback/VlcPlayerEngine.kt`
- Test: `shared/src/commonTest/kotlin/top/cyixlq/cymusic/playback/PlayerEngineContractTest.kt`（新建）

**Interfaces:**
- Consumes: 无
- Produces: `PlayerEngine` 新增 3 个方法
  - `fun itemAt(index: Int): Item?`
  - `fun currentItem(): Item?`
  - `fun playWhenReady(): Boolean`

- [ ] **Step 1: 写契约测试**

新建 `shared/src/commonTest/kotlin/top/cyixlq/cymusic/playback/PlayerEngineContractTest.kt`：

```kotlin
package top.cyixlq.cymusic.playback

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * PlayerEngine 契约测试：用假引擎验证接口语义，不依赖具体实现。
 *
 * 重点覆盖阶段 5 新增的三个读取方法——它们是 PlaybackCoordinator
 * 不依赖 Media3/VLCJ 的前提。
 */
private class FakeEngine : PlayerEngine {
    private val items = mutableListOf<PlayerEngine.Item>()
    private var index = -1
    private var playing = false

    override fun setListener(listener: PlayerEngine.Listener) {}
    override fun setQueue(items: List<PlayerEngine.Item>, startIndex: Int, playWhenReady: Boolean) {
        this.items.clear(); this.items.addAll(items)
        index = startIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
    }
    override fun replaceItem(index: Int, item: PlayerEngine.Item) { this.items[index] = item }
    override fun append(items: List<PlayerEngine.Item>) { this.items.addAll(items) }
    override fun insertAfter(index: Int, item: PlayerEngine.Item) { this.items.add(index + 1, item) }
    override fun remove(index: Int) { items.removeAt(index) }
    override fun clear() { items.clear(); index = -1 }
    override fun togglePlayPause() { playing = !playing }
    override fun play() { playing = true }
    override fun pause() { playing = false }
    override fun seekTo(positionMs: Long) {}
    override fun skipToNext(): Boolean = false
    override fun skipToPrevious(): Boolean = false
    override fun skipToIndex(index: Int) { this.index = index }
    override fun setMode(mode: PlayerEngine.Mode) {}
    override fun snapshot() = PlayerEngine.Snapshot(isPlaying = playing)
    override fun itemCount(): Int = items.size
    override fun currentIndex(): Int = index
    override fun release() {}

    override fun itemAt(index: Int): PlayerEngine.Item? = items.getOrNull(index)
    override fun currentItem(): PlayerEngine.Item? = items.getOrNull(index)
    override fun playWhenReady(): Boolean = playing
}

private fun item(key: String) = PlayerEngine.Item(
    key = key, uri = "http://x/$key", title = key, artist = "", album = null, cover = null,
)

class PlayerEngineContractTest {

    @Test
    fun itemAtReturnsNullOutOfBounds() {
        val e = FakeEngine()
        e.setQueue(listOf(item("a")), 0)
        assertEquals("a", e.itemAt(0)?.key)
        assertNull(e.itemAt(1))
        assertNull(e.itemAt(-1))
    }

    @Test
    fun currentItemFollowsIndex() {
        val e = FakeEngine()
        e.setQueue(listOf(item("a"), item("b")), 1)
        assertEquals("b", e.currentItem()?.key)
        e.skipToIndex(0)
        assertEquals("a", e.currentItem()?.key)
    }

    @Test
    fun currentItemIsNullOnEmptyQueue() {
        val e = FakeEngine()
        assertNull(e.currentItem())
        assertNull(e.itemAt(0))
    }

    @Test
    fun playWhenReadyReflectsPlayState() {
        val e = FakeEngine()
        e.setQueue(listOf(item("a")), 0, playWhenReady = false)
        assertEquals(false, e.playWhenReady())
        e.play()
        assertEquals(true, e.playWhenReady())
        e.pause()
        assertEquals(false, e.playWhenReady())
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

```bash
./gradlew.bat :shared:desktopTest --tests '*PlayerEngineContractTest*' --console=plain
```
Expected: 编译失败——`FakeEngine` 的 `override fun itemAt` 等在接口里不存在。

- [ ] **Step 3: 扩展接口**

`shared/src/commonMain/kotlin/top/cyixlq/cymusic/playback/PlayerEngine.kt`，在 `currentIndex()` 之后、`release()` 之前插入：

```kotlin
    /** 读取指定索引的条目；越界返回 null。 */
    fun itemAt(index: Int): Item?

    /** 当前条目；队列为空时返回 null。 */
    fun currentItem(): Item?

    /**
     * 是否处于「要播放」的意图状态。
     *
     * 与 [snapshot] 的 `isPlaying` 区别：暂停态下 `playWhenReady` 可能仍为 true
     * （例如刚 setQueue 但尚未起播）。换源时需要据此决定是否恢复播放。
     */
    fun playWhenReady(): Boolean
```

- [ ] **Step 4: 实现 Media3 侧**

`app/src/main/java/top/cyixlq/cymusic/playback/MediaPlayerEngine.kt`，在 `currentIndex()` 之后插入：

```kotlin
    override fun itemAt(index: Int): PlayerEngine.Item? =
        if (index in 0 until controller.mediaItemCount) {
            controller.getMediaItemAt(index).toEngineItem()
        } else {
            null
        }

    override fun currentItem(): PlayerEngine.Item? =
        controller.currentMediaItem?.toEngineItem()

    override fun playWhenReady(): Boolean = controller.playWhenReady
```

并在文件内新增反解函数（与现有 `toMediaItem()` 对称）：

```kotlin
    /**
     * `MediaItem` 反解为引擎条目。
     *
     * `MediaItem` 的 extras 里存着构造时的原始字段，这里逐项还原——
     * 播放列表快照依赖它，缺一个字段会导致恢复播放后信息丢失。
     */
    private fun MediaItem.toEngineItem(): PlayerEngine.Item {
        val extras = mediaMetadata.extras
        val map = buildMap {
            extras?.keySet()?.forEach { k -> extras.getString(k)?.let { put(k, it) } }
        }
        return PlayerEngine.Item(
            key = mediaId,
            uri = localConfiguration?.uri?.toString().orEmpty(),
            title = mediaMetadata.title?.toString().orEmpty(),
            artist = mediaMetadata.artist?.toString().orEmpty(),
            album = mediaMetadata.albumTitle?.toString(),
            cover = mediaMetadata.artworkUri?.toString(),
            extras = map,
        )
    }
```

- [ ] **Step 5: 实现 VLCJ 侧**

`desktop/src/desktopMain/kotlin/top/cyixlq/cymusic/desktop/playback/VlcPlayerEngine.kt`，在 `currentIndex()` 之后插入：

```kotlin
    override fun itemAt(index: Int): PlayerEngine.Item? = synchronized(this) {
        items.getOrNull(index)
    }

    override fun currentItem(): PlayerEngine.Item? = synchronized(this) {
        items.getOrNull(current)
    }

    override fun playWhenReady(): Boolean = synchronized(this) {
        // VLCJ 没有独立于播放状态的「意图」位；用 lastSnapshot + 上次 play 调用近似。
        lastSnapshot.isPlaying || pendingPlay
    }
```

字段与状态维护：在 `private var lastSnapshot` 附近加

```kotlin
    /** 最近一次 play() 的意图；paused() 时清除。用于近似 Media3 的 playWhenReady。 */
    @Volatile
    private var pendingPlay = false
```

并在 `play()` / `pause()` / `togglePlayPause()` 里同步维护：

```kotlin
    override fun play() {
        pendingPlay = true
        player?.controls()?.play()
    }

    override fun pause() {
        pendingPlay = false
        player?.controls()?.pause()
    }

    override fun togglePlayPause() {
        if (pendingPlay) pause() else play()
    }
```

- [ ] **Step 6: 三端编译 + 测试**

```bash
./gradlew.bat :shared:desktopTest :shared:compileAndroidMain :app:compileProDebugKotlin :desktop:compileKotlinDesktop --console=plain
```
Expected: `BUILD SUCCESSFUL`，`PlayerEngineContractTest` 4 个用例通过。

- [ ] **Step 7: 提交**

```bash
git add shared/src/commonMain/kotlin/top/cyixlq/cymusic/playback/PlayerEngine.kt \
        shared/src/commonTest/kotlin/top/cyixlq/cymusic/playback/PlayerEngineContractTest.kt \
        app/src/main/java/top/cyixlq/cymusic/playback/MediaPlayerEngine.kt \
        desktop/src/desktopMain/kotlin/top/cyixlq/cymusic/desktop/playback/VlcPlayerEngine.kt
git commit -m "feat(playback): PlayerEngine 补 itemAt/currentItem/playWhenReady 三个读取方法"
```

---

### Task 2: 抽出 PlaybackSnapshotStore

**Files:**
- Create: `shared/src/commonMain/kotlin/top/cyixlq/cymusic/playback/PlaybackSnapshot.kt`
- Test: `shared/src/commonTest/kotlin/top/cyixlq/cymusic/playback/PlaybackSnapshotTest.kt`（新建）
- Modify: `app/src/main/java/top/cyixlq/cymusic/utils/PlaybackRepository.kt`（改为引用新类型）

**Interfaces:**
- Consumes: `StringStore`（既有）
- Produces:
  - `data class PersistedSong(platform, id, quality, name, artist, cover, availableQualities, extra, localUri)`
  - `data class PlaybackSnapshot(songs, currentIndex, position, mode, shuffleEnabled)`
  - `class PlaybackSnapshotStore(private val store: StringStore, private val key: String = "playback_snapshot_v2")`
    - `fun read(): PlaybackSnapshot?`
    - `fun write(snapshot: PlaybackSnapshot)`

- [ ] **Step 1: 读现有快照实现**

```bash
sed -n '372,522p' app/src/main/java/top/cyixlq/cymusic/utils/PlaybackRepository.kt
```

注意现有的 `PersistedSong` / `PlaybackSnapshot` 数据类定义（文件末尾）、`persistSnapshot` / `restoreSnapshot` 的字段映射，以及 `PLAYBACK_SNAPSHOT_KEY = "playback_snapshot_v2"`。

- [ ] **Step 2: 写测试**

新建 `shared/src/commonTest/kotlin/top/cyixlq/cymusic/playback/PlaybackSnapshotTest.kt`：

```kotlin
package top.cyixlq.cymusic.playback

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import top.cyixlq.cymusic.data.repository.StringStore

private class MemoryStore : StringStore {
    private val map = HashMap<String, String>()
    override fun getString(key: String): String? = map[key]
    override fun putString(key: String, value: String) { map[key] = value }
}

class PlaybackSnapshotTest {

    private fun sampleSong(id: String = "1") = PersistedSong(
        platform = "kw",
        id = id,
        quality = "320k",
        name = "歌$id",
        artist = "歌手",
        cover = "https://x/cover.jpg",
        availableQualities = listOf("320k", "128k"),
        extra = mapOf("rid" to "123"),
        localUri = null,
    )

    @Test
    fun roundTripsThroughStore() {
        val store = PlaybackSnapshotStore(MemoryStore())
        val original = PlaybackSnapshot(
            songs = listOf(sampleSong("1"), sampleSong("2")),
            currentIndex = 1,
            position = 45_000L,
            mode = 2,
            shuffleEnabled = false,
        )
        store.write(original)
        val restored = store.read()
        assertEquals(original, restored)
    }

    @Test
    fun returnsNullWhenAbsent() {
        assertNull(PlaybackSnapshotStore(MemoryStore()).read())
    }

    @Test
    fun returnsNullOnCorruptJson() {
        val raw = MemoryStore().apply { putString("playback_snapshot_v2", "{not json") }
        assertNull(PlaybackSnapshotStore(raw).read())
    }

    @Test
    fun emptySongsRoundTrips() {
        val store = PlaybackSnapshotStore(MemoryStore())
        store.write(PlaybackSnapshot(emptyList(), 0, 0L, 0, false))
        assertEquals(emptyList(), store.read()?.songs)
    }
}
```

- [ ] **Step 3: 运行确认失败**

```bash
./gradlew.bat :shared:desktopTest --tests '*PlaybackSnapshotTest*' --console=plain
```
Expected: 编译失败（`PlaybackSnapshotStore` 未定义）。

- [ ] **Step 4: 实现**

新建 `shared/src/commonMain/kotlin/top/cyixlq/cymusic/playback/PlaybackSnapshot.kt`。
把 `app/.../utils/PlaybackRepository.kt` 末尾现有的 `PersistedSong` / `PlaybackSnapshot` 数据类**原样搬过来**（保留所有 `@SerializedName` 注解——release 下 R8 会重命名字段，缺注解会导致老用户的播放快照解析失败）。

然后加：

```kotlin
package top.cyixlq.cymusic.playback

import com.google.gson.annotations.SerializedName
import top.cyixlq.cymusic.data.repository.StringStore
import top.cyixlq.cymusic.utils.GsonUtil

// ... PersistedSong 与 PlaybackSnapshot 数据类（从 PlaybackRepository 原样搬来）...

/**
 * 播放快照的读写。
 *
 * 只负责序列化，不关心队列语义——这样 Android 与桌面共用同一份持久化格式，
 * 用户在两端的播放进度可以互认（同一台机器上）。
 */
class PlaybackSnapshotStore(
    private val store: StringStore,
    private val key: String = DEFAULT_KEY,
) {
    fun read(): PlaybackSnapshot? {
        val raw = store.getString(key)?.takeIf { it.isNotEmpty() } ?: return null
        return runCatching { GsonUtil.fromJson<PlaybackSnapshot>(raw) }.getOrNull()
    }

    fun write(snapshot: PlaybackSnapshot) {
        store.putString(key, GsonUtil.toJson(snapshot))
    }

    companion object {
        /** v2 起改键名，旧键 `playback_snapshot` 直接丢弃不做迁移（见 AGENTS.md）。 */
        const val DEFAULT_KEY = "playback_snapshot_v2"
    }
}
```

- [ ] **Step 5: 让 PlaybackRepository 引用新类型**

`PlaybackRepository.kt` 中删除文件末尾的 `PersistedSong` / `PlaybackSnapshot` 定义，改为 `import top.cyixlq.cymusic.playback.PersistedSong` 与 `import top.cyixlq.cymusic.playback.PlaybackSnapshot`。

**注意检查：** `PlaybackRepository` 里对这两个类的字段访问（`song.toPersisted()` 之类的扩展函数）如果定义在文件内，需要一并移到 shared。用 grep 确认：

```bash
grep -n 'PersistedSong\|PlaybackSnapshot' app/src/main/java/top/cyixlq/cymusic/utils/PlaybackRepository.kt
```
若 `toPersisted()` / `toSong()` 这类扩展定义在 `PlaybackRepository.kt` 内，一并搬到 `PlaybackSnapshot.kt` 并标 `internal`。

- [ ] **Step 6: 全量验证**

```bash
./gradlew.bat :app:testProDebugUnitTest :shared:desktopTest :desktop:desktopTest --console=plain
```
Expected: Android 399 + shared 130（126 + 新增 4）+ desktop 15，全绿。
若 Android 测试失败，多半是快照字段映射丢了——对照原实现逐个核对。

- [ ] **Step 7: 提交**

```bash
git add -A
git commit -m "refactor(playback): 抽出 PlaybackSnapshotStore 到 shared，两端口径统一"
```

---

### Task 3: 抽出 PlaybackCoordinator（核心）

**Files:**
- Create: `shared/src/commonMain/kotlin/top/cyixlq/cymusic/playback/PlaybackCoordinator.kt`
- Test: `shared/src/commonTest/kotlin/top/cyixlq/cymusic/playback/PlaybackCoordinatorTest.kt`（新建）

**Interfaces:**
- Consumes: `PlayerEngine`（Task 1 扩展后）、`PlaybackSnapshotStore`（Task 2）、`StringStore`
- Produces:
  ```kotlin
  class PlaybackCoordinator(
      private val engine: PlayerEngine,
      private val snapshots: PlaybackSnapshotStore,
      private val localLyricReader: LocalLyricReader,   // 见 Task 3 Step 2 的平台切口
      private val qualityProvider: () -> Quality,
  ) {
      val state: StateFlow<PlaybackState>
      val queueState: StateFlow<PlaybackQueueState>
      fun playSong(song: Song, quality: Quality = qualityProvider())
      fun playSongs(songs: List<Song>, quality: Quality = qualityProvider())
      fun addSongs(songs: List<Song>, quality: Quality = qualityProvider())
      fun playNext(song: Song, quality: Quality = qualityProvider())
      fun replaceSong(index: Int)
      fun switchSource(origin: Song, target: Song, quality: Quality): Boolean
      fun removeSong(index: Int)
      fun clearPlaylist()
      fun togglePlayState()
      fun seekTo(position: Long)
      fun skipToPrevious()
      fun skipToNext()
      fun togglePlaybackMode()
      fun addLrc(songKey: String, lrc: String)
      fun songMetadata(platform: String, songId: String): Song?
      fun restoreFromSnapshot()
  }
  ```

**这是本阶段最大的一块。** 实施建议分 3 次提交，每次保持测试绿：

- 5.3a：只搬「状态流 + 歌词缓存 + 歌词加载」，`PlaybackRepository` 委托给它
- 5.3b：搬「队列操作」，`PlaybackRepository` 的公有方法体改为一层委托
- 5.3c：搬「快照持久化 + 恢复」

- [ ] **Step 1: 建骨架与状态定义**

把 `PlaybackState` / `PlaybackQueueState` 从 `PlaybackRepository.kt` 搬到 `PlaybackCoordinator.kt`（保留字段名与类型，Phase 3 已把 `playbackState` 改成 `PlayerEngine.PlaybackStatus`）。

- [ ] **Step 2: 5.3a —— 状态与歌词**

把这几块搬过来：
- `lyricsBySongKey` / `lyricLoadsInFlight` / `songMetadataByKey` 三个缓存
- `ensureLyricLoaded(song)`（现 810 行附近）
- `addLrc(songKey, lrc)`
- `songMetadata(platform, songId)`

**必须先补一个平台切口。** 看 `PlaybackRepository.kt:810-845` 的 `ensureLyricLoaded`：本地歌曲的分支用了 `appContext.contentResolver.openInputStream(localUri.toUri())` 读内嵌歌词——这是 Android 专有的，shared 里没有。

在 `shared/.../playback/` 新建：

```kotlin
/**
 * 读取本地音频文件的内嵌歌词（ID3 USLT / FLAC LYRICS）。
 *
 * 在线歌曲走平台歌词接口（`PlatformRegistry`），本地文件没有接口，
 * 只能从文件本身读。读文件的 API 各端不同（Android 是 ContentResolver，
 * 桌面是直接读 File），所以抽成切口。
 */
fun interface LocalLyricReader {
    /** 读不到返回 null，不抛异常。 */
    fun read(localUri: String): String?
}
```

Android 实现放 `app/.../playback/AndroidLocalLyricReader.kt`：

```kotlin
class AndroidLocalLyricReader(private val context: Context) : LocalLyricReader {
    override fun read(localUri: String): String? = runCatching {
        context.contentResolver.openInputStream(localUri.toUri())
            ?.use(EmbeddedLyricReader::read)
    }.getOrNull()
}
```

桌面实现放 `desktop/.../playback/DesktopLocalLyricReader.kt`：

```kotlin
object DesktopLocalLyricReader : LocalLyricReader {
    override fun read(localUri: String): String? = runCatching {
        File(URI(localUri)).inputStream().use(EmbeddedLyricReader::read)
    }.getOrNull()
}
```

`ensureLyricLoaded` 搬到 shared 后，本地分支改为 `localLyricReader.read(localUri)?.let { addLrc(songKey, it) }`，在线分支保持 `PlatformRegistry.find(song.platform)?.lyric(song)`（后者已在 shared，可用）。

测试：用 fake `LocalLyricReader` 返回固定歌词，验证 `state.currentLrc` 能读到。

写测试：注入一个假引擎 + 内存 store，验证 `addLrc` 后 `state.currentLrc` 能读到（需要先让引擎的 `currentItem()` 返回匹配的 key）。

- [ ] **Step 3: 5.3b —— 队列操作**

把 `playSong` / `playSongs` / `addSongs` / `playNext` / `replaceSong` / `switchSource` / `removeSong` / `clearPlaylist` / `togglePlayState` / `seekTo` / `skipToNext` / `skipToPrevious` / `togglePlaybackMode` 搬过来，全部改为调用 `PlayerEngine` 方法。

关键映射：
| 原（Media3） | 新（PlayerEngine） |
|---|---|
| `player.addMediaItem(index, item)` | `engine.insertAfter(index - 1, item)` （index=0 时用 `setQueue`） |
| `player.setMediaItems(items)` + `prepare()` + `play()` | `engine.setQueue(items, 0, playWhenReady = true)` |
| `player.addMediaItems(items)` | `engine.append(items)` |
| `player.replaceMediaItem(i, item)` | `engine.replaceItem(i, item)` |
| `player.removeMediaItem(i)` | `engine.remove(i)` |
| `player.seekToNextMediaItem()` | `engine.skipToNext()` |
| `player.currentPosition` | `engine.snapshot().positionMs` |
| `player.isPlaying` / `playWhenReady` | `engine.snapshot().isPlaying` / `engine.playWhenReady()` |
| `player.repeatMode` / `shuffleModeEnabled` | `engine.setMode(Mode)` |

**注意 `playSong` 的语义**：原实现是「插到当前曲目之后并立即播放」，不是「替换队列」。用 `engine.insertAfter(currentIndex, item)` + `engine.skipToIndex(currentIndex + 1)`。

写测试覆盖：空队列点歌、非空队列点歌、append、remove、clear 后状态。

- [ ] **Step 4: 5.3c —— 快照持久化与恢复**

搬 `persistSnapshot` / `restoreSnapshot` / `hasSavedSongs`，改用 `PlaybackSnapshotStore` 与 `engine` 快照。

原实现里 `persistSnapshot` 有个防抖（`SNAPSHOT_SAVE_INTERVAL_MS = 5_000L`）与版本号（`snapshotVersion`），要保留——频繁写盘会卡。

写测试：写快照 → 清空引擎 → `restoreFromSnapshot()` → 验证队列恢复。

- [ ] **Step 5: 全量验证**

```bash
./gradlew.bat :app:testProDebugUnitTest :shared:desktopTest :desktop:desktopTest --console=plain
./gradlew.bat :app:verifyRoborazziProDebug --console=plain
```
Expected: 全绿，截图基线不变（本任务不动 UI）。

- [ ] **Step 6: 提交**

```bash
git add -A
git commit -m "refactor(playback): 抽出 PlaybackCoordinator 为引擎无关的编排层"
```

---

### Task 4: AndroidPlaybackHost 承接 Media3 连接

**Files:**
- Create: `app/src/main/java/top/cyixlq/cymusic/playback/AndroidPlaybackHost.kt`
- Modify: `app/src/main/java/top/cyixlq/cymusic/utils/PlaybackRepository.kt`（瘦身为门面）
- Test: `app/src/test/java/top/cyixlq/cymusic/playback/PlaybackRepositoryFacadeTest.kt`（新建，验证委托正确）

**Interfaces:**
- Consumes: `PlaybackCoordinator`、`Media3PlayerEngine`、`MusicPlayerService`
- Produces: `PlaybackRepository`（object，公有 API 保持不变）

- [ ] **Step 1: 搬连接逻辑**

把 `initialize(context)` / `connect()` / `connectIfNeeded()` / `controllerListener` / `playerListener` / `dispatch()` 搬到 `AndroidPlaybackHost`。

`dispatch` 的语义变成「确保引擎已就绪后执行」：

```kotlin
fun withEngine(block: (PlayerEngine) -> Unit) {
    val e = engine
    if (e != null) block(e) else pendingActions.addLast(block)
}
```

连接成功后：把 `Media3PlayerEngine` 注入 `PlaybackCoordinator`，并清空 `pendingActions`。

- [ ] **Step 2: PlaybackRepository 变门面**

保留全部公有 API（`playSong` / `state` / `queueState` / …），方法体改为转发给 `PlaybackCoordinator`；`initialize` / `connect` 转发给 `AndroidPlaybackHost`。

**这是零回归的关键**：所有 UI 调用点（`PlayerScreen`、`PlayerCard`、`SongListItem` 等）一行都不用改。

- [ ] **Step 3: 写门面测试**

新建 `PlaybackRepositoryFacadeTest`：验证 `PlaybackRepository.playSong(...)` 最终调到了注入的假 `PlayerEngine`（用可注入的 host 替换）。

- [ ] **Step 4: 全量验证**

```bash
./gradlew.bat :app:testProDebugUnitTest --console=plain
./gradlew.bat :app:verifyRoborazziProDebug --console=plain
```
Expected: 399 全绿、截图基线不变。**这是本阶段最重要的回归门。**

- [ ] **Step 5: 提交**

```bash
git add -A
git commit -m "refactor(app): AndroidPlaybackHost 承接 Media3 连接，PlaybackRepository 变门面"
```

---

### Task 5: 桌面播放编排与最小 UI

**Files:**
- Create: `desktop/src/desktopMain/kotlin/top/cyixlq/cymusic/desktop/playback/DesktopPlaybackHost.kt`
- Create: `desktop/src/desktopMain/kotlin/top/cyixlq/cymusic/desktop/ui/DesktopPlayerBar.kt`
- Modify: `desktop/src/desktopMain/kotlin/top/cyixlq/cymusic/desktop/Main.kt`
- Test: `desktop/src/desktopTest/kotlin/top/cyixlq/cymusic/desktop/playback/DesktopPlaybackHostTest.kt`（新建）

**Interfaces:**
- Consumes: `PlaybackCoordinator`、`VlcPlayerEngine`、`SourceEngine`、`PlatformRepository`
- Produces:
  ```kotlin
  class DesktopPlaybackHost(host: SourcePlatform) {
      val coordinator: PlaybackCoordinator
      fun shutdown()
  }
  ```

- [ ] **Step 1: 建 DesktopPlaybackHost**

桌面的编排链：`SourceEngine`（解析地址）→ `PlaybackCoordinator`（队列/状态）→ `VlcPlayerEngine`（出声）。

关键点：`PlaybackCoordinator` 需要的 `Item.uri` 是**真实播放地址**，而 Android 的 `cymusic://` 自定义协议依赖 `ResolvingDataSource`（Media3 专有）。桌面端必须在入队前就解析出 URL。

所以 `DesktopPlaybackHost` 要提供一个「先解析再入队」的入口：

```kotlin
fun playSong(song: Song) {
    // 先同步解析地址（SourceEngine.resolve 是阻塞的）
    val url = sourceEngine.resolve(song.platform.id, quality.id, buildMusicInfo(song), timeout)
    // 再交给 coordinator
}
```

**性能提醒**：解析是阻塞的（最长 30s 超时），必须在后台线程做，不能卡 UI。

- [ ] **Step 2: 写测试**

`DesktopPlaybackHostTest`：验证「给一首歌 → 解析出地址 → engine 收到 setQueue」。网络不可用时跳过（沿用 `DesktopPlayUrlTest` 的模式，但**启动失败要 fail 不要 SKIP**）。

- [ ] **Step 3: 桌面播放栏 UI**

在 `Main.kt` 底部加一个常驻播放栏（`DesktopPlayerBar`），显示当前曲目 + 播放/暂停 + 进度。点歌单列表项时触发 `host.playSong(song)`。

- [ ] **Step 4: 端到端验证（本阶段核心验收）**

```bash
./gradlew.bat :desktop:run
```
手工操作：点歌单里的任意一首 → **听到声音** → 播放栏显示曲名。

同时跑：
```bash
./gradlew.bat :desktop:desktopTest --console=plain
```

- [ ] **Step 5: 提交**

```bash
git add -A
git commit -m "feat(desktop): 桌面播放编排与播放栏，点歌能出声"
```

---

## 自检

**Spec 覆盖检查**

| Spec 要求 | 对应 Task |
|---|---|
| `PlaybackRepository` 完全依赖 `PlayerEngine` | Task 3 + Task 4 |
| 抽出 `PlaybackQueue` 纯逻辑到 shared | Task 3（命名为 `PlaybackCoordinator`，职责更准） |
| 桌面注入 `VlcPlayerEngine` | Task 5 |
| 桌面点歌能出声 | Task 5 Step 4 |
| Android 播放零回归（399 测试 + 真机） | Task 4 Step 4 + 需真机 |

**命名偏差说明**：spec 写的是 `PlaybackQueue`，计划用 `PlaybackCoordinator`。理由：它不只管队列，还管状态流、歌词、快照——`Queue` 这个名字会误导。已在此记录。

**占位符扫描**：Task 3 的 Step 2/3/4 是「搬代码」型任务，未逐行写出搬运后的代码——因为源实现有 955 行，全量贴出会让计划失焦。改为给出**精确的行号范围 + 关键映射表 + 测试要求**，执行者按图索骥。这是刻意的取舍，不是遗漏。

**风险**

1. **Task 3 是最大的一块**，955 行里的核心逻辑。分 3 次提交（3a/3b/3c）降低单次风险。
2. **`playSong` 的语义容易搬错**：原实现是「插到当前之后并播放」，不是「替换」。已在 Task 3 Step 3 明确列出。
3. **桌面地址解析是阻塞的**，必须在后台线程，否则 UI 卡死。
4. **快照字段必须逐项核对**：`@SerializedName` 缺一个，release 下 R8 重命名后老用户快照就废了。
5. **真机验证**：Task 4 的「零回归」结论需要真机播放一次确认，单测覆盖不到音频输出。
