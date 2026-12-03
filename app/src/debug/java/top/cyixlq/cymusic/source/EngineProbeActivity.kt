package top.cyixlq.cymusic.source

import android.app.Activity
import android.os.Bundle
import org.json.JSONObject
import top.cyixlq.cymusic.utils.CLog
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class EngineProbeActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Thread({ runProbe() }, "EngineProbe").start()
    }

    private fun runProbe() {
        val engine = SourceEngine(AndroidSourcePlatform(applicationContext))
        try {
            val started = engine.start()
            CLog.i(TAG, "PROBE start=$started sources=${engine.sources?.length() ?: -1}")
            if (!started) return
            CLog.i(TAG, "PROBE sources=${engine.sources}")
            data class Case(val platform: top.cyixlq.cymusic.model.bean.Platform, val id: String, val name: String, val singer: String, val extra: Map<String, String>)
            val cases = listOf(
                Case(top.cyixlq.cymusic.model.bean.Platform.MG, "1140505222", "圣诞星", "周杰伦", mapOf("copyrightId" to "60054704965")),
                Case(top.cyixlq.cymusic.model.bean.Platform.WY, "186016", "晴天", "周杰伦", emptyMap()),
                Case(top.cyixlq.cymusic.model.bean.Platform.TX, "0027oMO61wWi55", "发如雪", "周杰伦", mapOf("songId" to "718475", "strMediaMid" to "002A6j2q1tdUUP", "albumMid" to "0024bjiL2aocxT")),
                Case(top.cyixlq.cymusic.model.bean.Platform.KG, "339589", "发如雪", "周杰伦", mapOf("hash" to "1F7E7659B9FFF4FB6F71562A61BBC25F")),
            )
            cases.forEach { c ->
                val rr = buildMusicInfo(top.cyixlq.cymusic.model.bean.Song(
                    platform = c.platform, id = c.id, name = c.name, artist = c.singer,
                    album = null, duration = 240_000L, cover = null,
                    availableQualities = emptyList(), extra = c.extra,
                ))
                val per = CountDownLatch(1)
                engine.musicUrl(c.platform.id, "flac", rr) { url ->
                    CLog.i(TAG, "PROBE ${c.platform.id}/flac => $url")
                    per.countDown()
                }
                per.await(15, TimeUnit.SECONDS)
            }
            listOf("128k").forEach { q ->
                val sample = JSONObject()
                    .put("id", "228908")
                    .put("name", "晴天")
                    .put("singer", "周杰伦")
                    .put("source", "kw")
                    .put("interval", "03:59")
                    .put("songmid", "228908")
                    
                val per = CountDownLatch(1)
                engine.musicUrl("mg", q, sample) { url ->
                    CLog.i(TAG, "PROBE mg/$q => $url")
                    per.countDown()
                }
                per.await(12, TimeUnit.SECONDS)
            }
            CLog.i(TAG, "PROBE all qualities done")
        } finally {
            engine.shutdown()
            CLog.i(TAG, "PROBE done")
        }
    }

    companion object {
        private const val TAG = "EngineProbe"
    }
}
