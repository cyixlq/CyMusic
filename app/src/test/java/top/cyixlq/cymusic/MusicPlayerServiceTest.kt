package top.cyixlq.cymusic

import org.junit.Assert.assertEquals
import org.junit.Test

class MusicPlayerServiceTest {

    @Test
    fun movesRequestedSongImmediatelyAfterCurrentInShuffledOrder() {
        val shuffledIndices = listOf(4, 2, 6, 0, 1, 5, 3)

        val updatedOrder = moveNextIndexAfterCurrent(
            shuffledIndices = shuffledIndices,
            currentIndex = 0,
            nextIndex = 5
        )

        assertEquals(listOf(4, 2, 6, 0, 5, 1, 3), updatedOrder)
    }

    @Test
    fun movesRequestedSongFromBeforeCurrentWithoutChangingOtherSongsOrder() {
        val shuffledIndices = listOf(1, 4, 0, 3, 2)

        val updatedOrder = moveNextIndexAfterCurrent(
            shuffledIndices = shuffledIndices,
            currentIndex = 0,
            nextIndex = 4
        )

        assertEquals(listOf(1, 0, 4, 3, 2), updatedOrder)
    }

    @Test
    fun movesRequestedSongAfterCurrentWhenCurrentIsLastInShuffledOrder() {
        val shuffledIndices = listOf(2, 0, 3, 1)

        val updatedOrder = moveNextIndexAfterCurrent(
            shuffledIndices = shuffledIndices,
            currentIndex = 1,
            nextIndex = 2
        )

        assertEquals(listOf(0, 3, 1, 2), updatedOrder)
    }

    @Test
    fun leavesOrderUnchangedWhenRequestedSongIsAlreadyNext() {
        val shuffledIndices = listOf(3, 0, 2, 1)

        val updatedOrder = moveNextIndexAfterCurrent(
            shuffledIndices = shuffledIndices,
            currentIndex = 0,
            nextIndex = 2
        )

        assertEquals(shuffledIndices, updatedOrder)
    }

    @Test
    fun leavesOrderUnchangedWhenCurrentOrRequestedSongIsMissing() {
        val shuffledIndices = listOf(3, 0, 2, 1)

        assertEquals(
            shuffledIndices,
            moveNextIndexAfterCurrent(shuffledIndices, currentIndex = 4, nextIndex = 2)
        )
        assertEquals(
            shuffledIndices,
            moveNextIndexAfterCurrent(shuffledIndices, currentIndex = 0, nextIndex = 4)
        )
    }

    @Test
    fun leavesOrderUnchangedWhenCurrentAndRequestedSongAreTheSame() {
        val shuffledIndices = listOf(3, 0, 2, 1)

        val updatedOrder = moveNextIndexAfterCurrent(
            shuffledIndices = shuffledIndices,
            currentIndex = 0,
            nextIndex = 0
        )

        assertEquals(shuffledIndices, updatedOrder)
    }
}
