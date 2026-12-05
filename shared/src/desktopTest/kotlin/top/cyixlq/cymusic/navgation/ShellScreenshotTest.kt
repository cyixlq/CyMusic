package top.cyixlq.cymusic.navgation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runSkikoComposeUiTest
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.provideRoborazziContext
import io.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Test
import top.cyixlq.cymusic.data.AppDependencies
import top.cyixlq.cymusic.data.DownloadStoreApi
import top.cyixlq.cymusic.data.DownloadTask
import top.cyixlq.cymusic.data.LibraryStore
import top.cyixlq.cymusic.data.LocalAppDependencies
import top.cyixlq.cymusic.data.LocalMusicStoreApi
import top.cyixlq.cymusic.data.repository.ListCache
import top.cyixlq.cymusic.data.repository.LocalPlaylist
import top.cyixlq.cymusic.data.repository.PlatformRepository
import top.cyixlq.cymusic.data.repository.PlaylistImporter
import top.cyixlq.cymusic.data.repository.SongSourceSwitcher
import top.cyixlq.cymusic.data.repository.StringStore
import top.cyixlq.cymusic.model.bean.Board
import top.cyixlq.cymusic.model.bean.Comment
import top.cyixlq.cymusic.model.bean.CommentKind
import top.cyixlq.cymusic.model.bean.PageResult
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.PlayListItemInfo
import top.cyixlq.cymusic.model.bean.PlaylistSort
import top.cyixlq.cymusic.model.bean.PlaylistSummary
import top.cyixlq.cymusic.model.bean.PlaylistTag
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.platform.PlatformApi
import top.cyixlq.cymusic.playback.PlaybackQueueState
import top.cyixlq.cymusic.playback.PlaybackState
import top.cyixlq.cymusic.ui.AppCapabilities
import top.cyixlq.cymusic.ui.LocalCapabilities
import top.cyixlq.cymusic.ui.LocalPlaybackUi
import top.cyixlq.cymusic.ui.PlaybackUi
import java.io.File

/**
 * 壳层截图：**真实 `AppNav`**（三栏 + 导航区 + 全局卡片 + Sonner）在桌面端的渲染。
 *
 * 与 `PlayerCardScreenshotTest` / `DesktopFormFactorScreenshotTest` 的分工：
 * 那两个只渲染孤立组件或等价探针，**证明不了**导航层的窗格切分、导航区宽度、
 * 卡片与导航栏的相对位置。本测试直接把 `AppNav` 整个跑起来，数据层换成假实现，
 * 因此截到的是用户实际会看到的壳层。
 *
 * 这张图存在的直接原因：阶段 9 终审指出「三栏布局没有任何截图基线，宽窗观感
 * 只能靠人工走查」，而 `HomeScreenFormFactorScreenshotTest` 里那句「由
 * `AppNavFormFactorScreenshotTest` 覆盖」是**从未存在过**的测试。这里把它补上。
 *
 * 数据全部是假的（[FakePlatformApi]），不触网；播放状态也是假的
 * （[FakePlaybackUi]），但走的是 `LocalPlaybackUi` → `AppNav` → `PlayerCard` 的真实路径。
 *
 * 四张图：
 * - `shell_wide_placeholder`：宽窗、没选详情 → 第三栏是占位哨兵
 * - `shell_wide_detail`：宽窗、点开一个歌单 → 第三栏是歌单详情（返回箭头隐藏）
 * - `shell_narrow`：窄窗单栏 + 底部导航 + 卡片
 * - `shell_toast_over_card`：宽窗、播放失败 → Sonner 提示浮在卡片之上
 *
 * 基线在 `shared/src/desktopTest/screenshots/`。
 */
@OptIn(ExperimentalTestApi::class)
class ShellScreenshotTest {

    private val outDir = File("src/desktopTest/screenshots")

    // ------------------------------------------------------------------ 假数据

    private val playlistTitles =
        listOf("华语流行精选", "深夜电台", "通勤路上", "学习专注", "运动燃脂", "怀旧金曲")

    private fun playlist(index: Int) = PlaylistSummary(
        platform = Platform.KW,
        id = "playlist-$index",
        name = "${playlistTitles[index % playlistTitles.size]} ${index + 1}",
        cover = null,
        author = "音乐编辑部",
        playCount = 12_345_678L - index * 137_000L,
        favoriteCount = null,
        songCount = 50,
        description = null,
    )

    private val songTitles =
        listOf("晴天", "七里香", "稻香", "夜曲", "告白气球", "简单爱", "一路向北", "星晴")

    private fun song(index: Int) = Song(
        platform = Platform.KW,
        id = "song-$index",
        name = songTitles[index % songTitles.size],
        artist = "周杰伦",
        album = "叶惠美",
        duration = 240_000L,
        cover = null,
        availableQualities = listOf(Quality.K320),
    )

    /** 平台数据源：只实现壳层会请求的那几个方法，其余返回空。 */
    private inner class FakePlatformApi : PlatformApi {
        override val platform: Platform = Platform.KW
        override val playlistSorts: Set<PlaylistSort> =
            setOf(PlaylistSort.NEW, PlaylistSort.HOT)

        override suspend fun playlists(
            sort: PlaylistSort,
            page: Int,
        ): PageResult<PlaylistSummary> = PageResult((0 until 18).map(::playlist), null)

        override suspend fun playlistInfo(id: String): PlaylistSummary =
            playlist(0).copy(id = id)

        override suspend fun playlistSongs(id: String, page: Int): PageResult<Song> =
            PageResult((0 until 20).map(::song), null)

        override suspend fun boards(): List<Board> = emptyList()

        override suspend fun boardSongs(id: String, page: Int): PageResult<Song> =
            PageResult(emptyList(), null)

        override suspend fun searchSongs(keyword: String, page: Int): PageResult<Song> =
            PageResult(emptyList(), null)

        override suspend fun searchPlaylists(
            keyword: String,
            page: Int,
        ): PageResult<PlaylistSummary> = PageResult(emptyList(), null)

        override suspend fun lyric(song: Song): String? = null

        override suspend fun comments(
            song: Song,
            kind: CommentKind,
            page: Int,
        ): PageResult<Comment> = PageResult(emptyList(), null)
    }

    private class MemoryStore : StringStore {
        private val map = mutableMapOf<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) {
            map[key] = value
        }
    }

    private object EmptyLibraryStore : LibraryStore {
        override fun observePlaylists(): Flow<List<LocalPlaylist>> = flowOf(emptyList())
        override fun observePlaylistName(playlistId: Long): Flow<String?> = flowOf(null)
        override fun observePlaylistCover(playlistId: Long): Flow<String?> = flowOf(null)
        override fun observeSongs(playlistId: Long): Flow<List<Song>> = flowOf(emptyList())
        override fun observeMembership(song: Song): Flow<Set<Long>> = flowOf(emptySet())
        override suspend fun createPlaylist(name: String): Long = 0L
        override suspend fun addSong(playlistId: Long, song: Song): Boolean = false
        override suspend fun removeSong(playlistId: Long, song: Song) = Unit
        override suspend fun replaceSong(playlistId: Long, origin: Song, target: Song): Boolean = false
        override suspend fun replaceSongs(playlistId: Long, pairs: List<Pair<Song, Song>>): Int = 0
        override suspend fun renamePlaylist(playlistId: Long, name: String) = Unit
        override suspend fun deletePlaylist(playlistId: Long) = Unit
        override suspend fun findPlaylist(playlistId: Long): LocalPlaylist? = null
        override suspend fun importPlaylist(
            name: String,
            cover: String?,
            platform: Platform,
            sourcePlaylistId: String,
            songs: List<Song>,
        ): Long = 0L

        override suspend fun syncPlaylist(playlistId: Long, onlineSongs: List<Song>): Int = 0
    }

    private object EmptyDownloadStore : DownloadStoreApi {
        override fun observeAll(): Flow<List<DownloadTask>> = flowOf(emptyList())
        override fun observeBySong(song: Song): Flow<List<DownloadTask>> = flowOf(emptyList())
        override suspend fun find(song: Song, quality: Quality): DownloadTask? = null
        override suspend fun isDownloaded(song: Song, quality: Quality): Boolean = false
        override suspend fun isDownloadedAnyQuality(song: Song): Boolean = false
        override suspend fun enqueue(song: Song, quality: Quality, fileName: String, createdAt: Long) = Unit
        override suspend fun updateProgress(
            song: Song,
            quality: Quality,
            status: String,
            progress: Int,
            error: String?,
        ) = Unit

        override suspend fun complete(song: Song, quality: Quality, mediaUri: String, sizeBytes: Long) = Unit
        override suspend fun fail(song: Song, quality: Quality, reason: String) = Unit
        override suspend fun delete(song: Song, quality: Quality) = Unit
        override suspend fun deleteBySong(song: Song) = Unit
    }

    private object EmptyLocalMusicStore : LocalMusicStoreApi {
        override fun observeAll(): Flow<List<Song>> = flowOf(emptyList())
        override suspend fun count(): Int = 0
        override suspend fun replaceAll(songs: List<Song>): Int = 0
        override suspend fun delete(song: Song) = Unit
    }

    /** 组装假依赖：平台数据走 [FakePlatformApi]，持久化退化为内存。 */
    private fun fakeDependencies(): AppDependencies {
        val platform = PlatformRepository(
            registry = { FakePlatformApi() },
            cache = ListCache(MemoryStore()),
        )
        return AppDependencies(
            platform = platform,
            playlistImporter = PlaylistImporter(platform),
            sourceSwitcher = SongSourceSwitcher(platform),
            library = EmptyLibraryStore,
            download = EmptyDownloadStore,
            localMusic = EmptyLocalMusicStore,
        )
    }

    /**
     * 假播放层。状态流对外可写，测试用它推进「播放失败代数」触发 Sonner 提示——
     * 走的是 `PlaybackErrorToasts` 的真实观察路径，不是直接调用 toaster。
     */
    private class FakePlaybackUi(song: Song) : PlaybackUi {
        val stateFlow = MutableStateFlow(
            PlaybackState(
                currentPlayInfo = PlayListItemInfo("kw:${song.id}", song),
                isPlaying = true,
                position = 96_000L,
                duration = 240_000L,
            ),
        )
        override val state = stateFlow
        override val queueState = MutableStateFlow(PlaybackQueueState())
        override fun playSong(song: Song) = Unit
        override fun playSongs(songs: List<Song>) = Unit
        override fun addSongs(songs: List<Song>) = Unit
        override fun playNext(song: Song) = Unit
        override fun replaceSong(index: Int) = Unit
        override fun removeSong(index: Int) = Unit
        override fun clearPlaylist() = Unit
        override fun togglePlayState() = Unit
        override fun seekTo(position: Long) = Unit
        override fun skipToPrevious() = Unit
        override fun skipToNext() = Unit
        override fun togglePlaybackMode() = Unit
        override fun switchSource(origin: Song, target: Song): Boolean = false
    }

    // ------------------------------------------------------------------ 渲染

    /**
     * 桌面主题的**复制**。
     *
     * 真实实现 `DesktopTheme` 在 `:desktop` 模块，`:shared` 的测试依赖不到
     * （反向依赖会成环）。配色必须与它一致，否则截图颜色不能代表用户所见。
     * 改 `DesktopTheme` 的配色时同步改这里。
     */
    private val desktopLightColors = lightColorScheme(
        primary = Color(0xFF6650A4),
        secondary = Color(0xFF625B71),
        tertiary = Color(0xFF7D5260),
    )

    private fun capture(
        name: String,
        widthPx: Float,
        heightPx: Float,
        beforeCapture: ComposeUiTest.(FakePlaybackUi) -> Unit = {},
    ) {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            runSkikoComposeUiTest(size = Size(widthPx, heightPx)) {
                val song = song(0)
                val playback = FakePlaybackUi(song)
                setContent {
                    MaterialTheme(colorScheme = desktopLightColors) {
                        CompositionLocalProvider(
                            LocalAppDependencies provides fakeDependencies(),
                            LocalPlaybackUi provides playback,
                            LocalCapabilities provides AppCapabilities(
                                downloadsEnabled = true,
                                versionName = "2.0.0",
                            ),
                        ) {
                            Surface(modifier = Modifier.fillMaxSize().testTag("shell-root")) {
                                AppNav(hooks = NoOpAppNavPlatformHooks)
                            }
                        }
                    }
                }
                // 先让首次组合与页面加载跑完，交互类用例才能找到节点。
                waitForIdle()
                beforeCapture(playback)
                waitForIdle()
                // 转场 / 提示动画走真实 animation clock；推进一段确保落在终态。
                mainClock.advanceTimeBy(2_000)
                outDir.mkdirs()
                onNodeWithTag("shell-root").captureRoboImage(
                    file = File(outDir, "$name.png"),
                    roborazziOptions = provideRoborazziContext().options.copy(
                        // 桌面端没有 Roborazzi 的 Gradle 任务开关，必须显式指定写入。
                        taskType = RoborazziTaskType.Record,
                    ),
                )
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    /** 宽窗、未选详情：第三栏应显示占位哨兵。 */
    @Test
    fun wideWindowShowsPlaceholderInThirdPane() =
        capture("shell_wide_placeholder", widthPx = 1440f, heightPx = 900f)

    /** 宽窗、点开歌单：第三栏换成详情，列表仍在左侧。 */
    @Test
    fun wideWindowShowsDetailInThirdPane() = capture(
        "shell_wide_detail",
        widthPx = 1440f,
        heightPx = 900f,
        beforeCapture = {
            onAllNodes(hasText("华语流行精选 1", substring = true)).onFirst().performClick()
        },
    )

    /** 窄窗：单栏，导航区在底部，卡片压在内容之上。 */
    @Test
    fun narrowWindowFallsBackToSinglePane() =
        capture("shell_narrow", widthPx = 400f, heightPx = 860f)

    /**
     * 窄窗 + 歌单详情：验证头部在手机宽度下的排布。
     *
     * 头部改成「方形封面 + 右侧信息」后，窄屏是最容易出问题的一侧——
     * 标题两行、作者 + 歌曲数一行，加上 120dp 封面，必须在 400dp 宽度里排得下。
     */
    @Test
    fun narrowWindowShowsDetailHeader() = capture(
        "shell_narrow_detail",
        widthPx = 400f,
        heightPx = 860f,
        beforeCapture = {
            onAllNodes(hasText("华语流行精选 1", substring = true)).onFirst().performClick()
        },
    )

    /** 宽窗 + 播放失败：Sonner 提示浮在全局卡片之上，不盖住左侧导航区。 */
    @Test
    fun playbackErrorToastFloatsAboveCard() = capture(
        "shell_toast_over_card",
        widthPx = 1440f,
        heightPx = 900f,
        beforeCapture = { playback ->
            // 走真实路径：推进 errorSeq → PlaybackErrorToasts → LocalToaster → Sonner。
            playback.stateFlow.value = playback.stateFlow.value.copy(
                errorSeq = 1L,
                errorMessage = "播放失败：无法解析播放地址",
            )
        },
    )
}
