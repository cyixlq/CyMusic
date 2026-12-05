package top.cyixlq.cymusic.ui.mylist

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import top.cyixlq.cymusic.data.LibraryStore
import top.cyixlq.cymusic.data.repository.ListCache
import top.cyixlq.cymusic.data.repository.LocalPlaylist
import top.cyixlq.cymusic.data.repository.PlatformRepository
import top.cyixlq.cymusic.data.repository.PlaylistImporter
import top.cyixlq.cymusic.data.repository.StringStore
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.import_playlist_failed
import top.cyixlq.cymusic.resources.import_playlist_invalid

/**
 * `MineViewModel` 的提示流语义。
 *
 * ViewModel 不再弹提示（`Toaster` 构造参数已删除），改成一个
 * [top.cyixlq.cymusic.ui.UiMessage] 列表。这里钉住两条最容易做错的：
 *
 * 1. **两条相同文案的提示必须是两条**。Sonner 按 id 去重，id 撞号会让后一条覆盖前一条；
 *    实现如果偷懒用固定 id（或拿列表长度当 id），用户就只会看到一条。
 * 2. **`consumeMessage(id)` 只删那一条**，不是清空整个列表——否则一次重复投递
 *    会把同时排队的其它提示一起吞掉。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MineViewModelMessagesTest {

    @Before
    fun setUp() {
        // `viewModelScope` 要 Main dispatcher；commonTest 里没有现成的，
        // 与 `PlayerCardScreenshotTest` / `BatchSwitchViewModelTest` 同款做法。
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** 最小 `LibraryStore` 桩：本测试只走导入失败分支，不进库，所以全部空实现。 */
    private class FakeLibrary : LibraryStore {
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

    private object EmptyStore : StringStore {
        override fun getString(key: String): String? = null
        override fun putString(key: String, value: String) = Unit
    }

    /**
     * 导入器：`registry` 恒为 null，所以任何一次 `fetchAllSongs` 都会抛
     * `UnsupportedOperationException`，被 `MineViewModel` 的 `runCatching` 收成
     * 「空列表」→ 失败分支。`PlaylistImporter` 是 final 类，只能这样构造，
     * 不能继承出假实现。
     */
    private fun importer() = PlaylistImporter(
        PlatformRepository(registry = { null }, cache = ListCache(EmptyStore)),
    )

    private fun viewModel() = MineViewModel(library = FakeLibrary(), importer = importer())

    /** 「空列表」在 `MineViewModel` 里就是失败（多半是链接无效或平台拒绝）。 */
    @Test
    fun failedImportEmitsOneMessage() = runTest {
        val vm = viewModel()

        vm.importPlaylist("https://www.kuwo.cn/playlist_detail/1") { }

        assertEquals(1, vm.messages.value.size)
        assertEquals(Res.string.import_playlist_failed, vm.messages.value.single().res)
    }

    /**
     * 无法识别的链接走同步分支：`_importing` 不会挡住第二次调用，
     * 于是两次调用**以完全相同的资源**发出两条消息。
     *
     * Sonner 按 id 去重，这两条若共用一个 id，界面上只会出现一条。
     */
    @Test
    fun twoSameTextMessagesAreTwo() = runTest {
        val vm = viewModel()

        vm.importPlaylist("bad-link") { }
        vm.importPlaylist("bad-link") { }

        val messages = vm.messages.value
        assertEquals(2, messages.size, "两条相同文案的提示必须是两条，不能被去重成一条")
        assertNotEquals(messages[0].id, messages[1].id, "id 必须互不相同")
        // 两条都指向同一个资源：证明「互不相同」靠的是 id 而不是文案。
        assertEquals(messages[0].res, messages[1].res)
        assertEquals(Res.string.import_playlist_invalid, messages[0].res)
    }

    @Test
    fun consumingByIdRemovesOnlyThatMessage() = runTest {
        val vm = viewModel()
        vm.importPlaylist("bad-link") { }
        vm.importPlaylist("bad-link") { }
        val first = vm.messages.value.first().id

        vm.consumeMessage(first)

        assertEquals(1, vm.messages.value.size)
        assertTrue(vm.messages.value.none { it.id == first }, "被消费的那条必须消失")
    }

    @Test
    fun consumingUnknownIdIsNoOp() = runTest {
        val vm = viewModel()
        vm.importPlaylist("bad-link") { }
        val before = vm.messages.value

        vm.consumeMessage(Long.MAX_VALUE)

        // 消费一个不存在的 id 不能把列表清空：UI 层的 effect 可能重复投递。
        assertEquals(before, vm.messages.value)
    }

    /** id 只增不减：Sonner 用它做 dismiss 定位，回退会让新消息覆盖旧消息。 */
    @Test
    fun idsAreMonotonicallyIncreasing() = runTest {
        val vm = viewModel()

        vm.importPlaylist("bad-link") { }
        vm.importPlaylist("bad-link") { }
        vm.importPlaylist("bad-link") { }

        val ids = vm.messages.value.map { it.id }
        assertEquals(3, ids.size)
        assertEquals(ids.sorted(), ids, "id 必须单调递增")
        assertEquals(ids.distinct().size, ids.size, "id 必须唯一")
    }
}
