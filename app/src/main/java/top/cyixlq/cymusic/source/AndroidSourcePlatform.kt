package top.cyixlq.cymusic.source

import android.content.Context
import android.util.Base64
import top.cyixlq.cymusic.R

/**
 * Android 侧的插件资源读取与 Base64。
 *
 * 线程与 JS 引擎生命周期已移交 `SourceEngine` 内的 `QuickJs` 实例。
 */
class AndroidSourcePlatform(private val context: Context) : SourcePlatform {

    override fun readPreloadScript(): String =
        context.assets.open("script/user-api-preload.js").bufferedReader().use { it.readText() }

    override fun readPluginScript(): String =
        context.resources.openRawResource(R.raw.lx_music_source_fish)
            .bufferedReader().use { it.readText() }

    override fun base64Encode(text: String): String =
        Base64.encodeToString(text.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

    override fun base64DecodeToSignedBytes(text: String): String =
        Base64.decode(text.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            .joinToString(prefix = "[", postfix = "]") { it.toString() }
}
