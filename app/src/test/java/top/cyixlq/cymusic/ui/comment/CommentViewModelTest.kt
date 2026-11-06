package top.cyixlq.cymusic.ui.comment

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import top.cyixlq.cymusic.model.bean.Board
import top.cyixlq.cymusic.model.bean.Comment
import top.cyixlq.cymusic.model.bean.CommentKind
import top.cyixlq.cymusic.model.bean.PageResult
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.PlaylistSort
import top.cyixlq.cymusic.model.bean.PlaylistSummary
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.platform.PlatformApi

@OptIn(ExperimentalCoroutinesApi::class)
class CommentViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun song(id: String) = Song(
        platform = Platform.KW,
        id = id,
        name = "歌$id",
        artist = "歌手",
        album = null,
        duration = 200_000L,
        cover = null,
        availableQualities = emptyList(),
    )

    private class FakeApi(private val songId: String) : PlatformApi {
        var nextPageToReturn: Int? = null
        var failFor: CommentKind? = null

        override val platform = Platform.KW
        override val playlistSorts = setOf(PlaylistSort.NEW)
        override suspend fun playlists(sort: PlaylistSort, page: Int) = PageResult(emptyList<PlaylistSummary>(), null)
        override suspend fun playlistInfo(id: String) = PlaylistSummary(Platform.KW, id, "", null, "", 0, null, 0, null)
        override suspend fun playlistSongs(id: String, page: Int) = PageResult(emptyList<Song>(), null)
        override suspend fun boards(): List<Board> = emptyList()
        override suspend fun searchSongs(keyword: String, page: Int) = PageResult(emptyList<Song>(), null)
        override suspend fun lyric(song: Song): String? = null

        override suspend fun boardSongs(id: String, page: Int) = PageResult(emptyList<Song>(), null)
        override suspend fun searchPlaylists(keyword: String, page: Int) =
            PageResult(emptyList<PlaylistSummary>(), null)
        override suspend fun comments(song: Song, kind: CommentKind, page: Int): PageResult<Comment> {
            if (failFor == kind) throw IllegalStateException("boom")
            val items = listOf(
                Comment(
                    id = "$songId-${kind.name}-$page",
                    userName = "用户",
                    content = "内容 $songId ${kind.name}",
                    time = "刚刚",
                    avatarUrl = null,
                    likeCount = 0,
                ),
            )
            return PageResult(items, nextPageToReturn)
        }
    }

    @Test
    fun loadsHotCommentsOnInit() = runTest(dispatcher) {
        val api = FakeApi("1")
        val vm = CommentViewModel(song("1"), apiProvider = { api })
        advanceUntilIdle()

        assertEquals(CommentKind.HOT, vm.state.value.kind)
        assertEquals(1, vm.state.value.comments.size)
        assertTrue(vm.state.value.comments.first().content.contains("HOT"))
        assertEquals(false, vm.state.value.loading)
    }

    @Test
    fun switchingKindReplacesComments() = runTest(dispatcher) {
        val api = FakeApi("1")
        val vm = CommentViewModel(song("1"), apiProvider = { api })
        advanceUntilIdle()

        vm.selectKind(CommentKind.LATEST)
        advanceUntilIdle()

        assertEquals(CommentKind.LATEST, vm.state.value.kind)
        assertEquals(1, vm.state.value.comments.size)
        assertTrue(vm.state.value.comments.first().content.contains("LATEST"))
    }

    @Test
    fun differentSongsDoNotShareComments() = runTest(dispatcher) {
        val apiA = FakeApi("A")
        val apiB = FakeApi("B")
        val vmForA = CommentViewModel(song("A"), apiProvider = { apiA })
        advanceUntilIdle()
        val vmForB = CommentViewModel(song("B"), apiProvider = { apiB })
        advanceUntilIdle()

        assertTrue(vmForA.state.value.comments.all { it.content.contains("A") })
        assertTrue(vmForB.state.value.comments.all { it.content.contains("B") })
        assertTrue(vmForB.state.value.comments.none { it.content.contains(" A ") })
    }

    @Test
    fun failureSurfacesErrorAndKeepsListEmpty() = runTest(dispatcher) {
        val api = FakeApi("1").apply { failFor = CommentKind.HOT }
        val vm = CommentViewModel(song("1"), apiProvider = { api })
        advanceUntilIdle()

        assertTrue(vm.state.value.error != null)
        assertTrue(vm.state.value.comments.isEmpty())
        assertEquals(false, vm.state.value.loading)
    }

    @Test
    fun loadMoreAppendsWhenNextPageExists() = runTest(dispatcher) {
        val api = FakeApi("1").apply { nextPageToReturn = 2 }
        val vm = CommentViewModel(song("1"), apiProvider = { api })
        advanceUntilIdle()
        assertEquals(1, vm.state.value.comments.size)

        vm.loadMore()
        advanceUntilIdle()

        assertEquals(2, vm.state.value.comments.size)
    }

    @Test
    fun loadMoreDoesNothingWithoutNextPage() = runTest(dispatcher) {
        val api = FakeApi("1").apply { nextPageToReturn = null }
        val vm = CommentViewModel(song("1"), apiProvider = { api })
        advanceUntilIdle()

        vm.loadMore()
        advanceUntilIdle()

        assertEquals(1, vm.state.value.comments.size)
    }
}
