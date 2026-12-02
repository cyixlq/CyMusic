package top.cyixlq.cymusic.platform.kw

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import top.cyixlq.cymusic.platform.formatCommentTime
import java.io.File

class KwCommentMappingTest {

    private val gson = Gson()

    private fun fixture(name: String): String =
        File("src/test/resources/kw/$name").readText(Charsets.UTF_8)

    @Test
    fun parsesHotComments() {
        val body = gson.fromJson(fixture("comments_hot.json"), KwCommentResponse::class.java)
        assertTrue(body.hotComments.isNotEmpty())
        assertTrue(body.comments.isEmpty())
        val first = body.hotComments.first()
        assertTrue(first.id.isNotBlank())
        assertTrue(first.msg.isNotBlank())
        assertTrue(first.userName.isNotBlank())
    }

    @Test
    fun parsesLatestComments() {
        val body = gson.fromJson(fixture("comments_latest.json"), KwCommentResponse::class.java)
        assertTrue(body.comments.isNotEmpty())
        assertTrue(body.hotComments.isEmpty())
    }

    @Test
    fun mapsFieldsToPublicEntity() {
        val body = gson.fromJson(fixture("comments_hot.json"), KwCommentResponse::class.java)
        val now = 1_800_000_000L
        val mapped = body.hotComments.first().toComment(now)
        assertTrue(mapped.id.isNotBlank())
        assertTrue(mapped.content.isNotBlank())
        assertTrue(mapped.userName.isNotBlank())
        assertTrue(mapped.time.isNotBlank())
        assertTrue(mapped.likeCount >= 0)
    }

    @Test
    fun mapsRepliesRecursively() {
        val body = gson.fromJson(fixture("comments_hot.json"), KwCommentResponse::class.java)
        val withReplies = body.hotComments.firstOrNull { it.childComments.isNotEmpty() }
        assertNotNull("fixture should contain a comment with replies", withReplies)
        val mapped = withReplies!!.toComment(1_800_000_000L)
        assertEquals(withReplies.childComments.size, mapped.replies.size)
    }

    @Test
    fun avatarBecomesHttpsWhenPresent() {
        val body = gson.fromJson(fixture("comments_latest.json"), KwCommentResponse::class.java)
        val withAvatar = body.comments.map { it.toComment(1_800_000_000L) }.firstOrNull { it.avatarUrl != null }
        if (withAvatar != null) {
            assertTrue(withAvatar.avatarUrl!!.startsWith("https://"))
        }
    }
}

class KwCommentTimeTest {

    private val now = 1_800_000_000L

    @Test
    fun withinOneMinuteShowsJustNow() {
        assertEquals("刚刚", formatCommentTime((now - 30).toString(), now))
    }

    @Test
    fun withinOneHourShowsMinutes() {
        assertEquals("5分钟前", formatCommentTime((now - 300).toString(), now))
    }

    @Test
    fun withinOneDayShowsHours() {
        assertEquals("3小时前", formatCommentTime((now - 3 * 3600).toString(), now))
    }

    @Test
    fun olderThanOneDayShowsDate() {
        val text = formatCommentTime((now - 10L * 86_400).toString(), now)
        assertTrue(text.matches(Regex("\\d{4}-\\d{2}-\\d{2}")))
    }

    @Test
    fun invalidInputYieldsEmpty() {
        assertEquals("", formatCommentTime(null, now))
        assertEquals("", formatCommentTime("not-a-number", now))
        assertEquals("", formatCommentTime("0", now))
        assertEquals("", formatCommentTime("-5", now))
    }
}
