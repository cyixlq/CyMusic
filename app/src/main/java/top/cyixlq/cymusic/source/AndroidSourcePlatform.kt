package top.cyixlq.cymusic.source

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.util.Base64
import com.whl.quickjs.android.QuickJSLoader
import top.cyixlq.cymusic.R

/**
 * Android 侧的插件运行时平台实现。
 *
 * 与改造前 `SourceEngine` 里的内联逻辑等价，只是搬到了独立类里，
 * 让 `:shared` 的 `SourceEngine` 不直接依赖 Android。
 */
class AndroidSourcePlatform(private val context: Context) : SourcePlatform {

    private val thread = HandlerThread("SourceEngineThread").apply { start() }
    private val handler = Handler(thread.looper)

    override fun initQuickJs() {
        QuickJSLoader.init()
    }

    override fun base64Encode(text: String): String =
        Base64.encodeToString(text.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

    override fun base64DecodeToSignedBytes(text: String): String =
        Base64.decode(text.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            .joinToString(prefix = "[", postfix = "]") { it.toString() }

    override fun readPreloadScript(): String =
        context.assets.open("script/user-api-preload.js").bufferedReader().use { it.readText() }

    override fun readPluginScript(): String =
        context.resources.openRawResource(R.raw.lx_music_source_fish)
            .bufferedReader().use { it.readText() }

    override fun runOnEngineThread(block: () -> Unit): Boolean = handler.post(block)

    override fun shutdownEngineThread() {
        thread.quitSafely()
    }
}
