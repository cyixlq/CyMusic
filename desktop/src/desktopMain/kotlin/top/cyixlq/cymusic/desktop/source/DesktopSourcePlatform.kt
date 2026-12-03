package top.cyixlq.cymusic.desktop.source

import top.cyixlq.cymusic.source.SourcePlatform
import java.util.Base64

/**
 * 桌面侧的插件资源读取与 Base64。
 *
 * 资源从 classpath 读（构建时把 `assets/script` 与 `res/raw` 打进了 resources）。
 */
class DesktopSourcePlatform : SourcePlatform {

    override fun readPreloadScript(): String = readResource("script/user-api-preload.js")

    override fun readPluginScript(): String = readResource("lx_music_source_fish.js")

    override fun base64Encode(text: String): String =
        Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8))

    override fun base64DecodeToSignedBytes(text: String): String =
        Base64.getDecoder().decode(text.toByteArray(Charsets.UTF_8))
            .joinToString(prefix = "[", postfix = "]") { it.toString() }

    private fun readResource(path: String): String =
        javaClass.classLoader.getResourceAsStream(path)
            ?.bufferedReader()
            ?.use { it.readText() }
            ?: error("缺少随包资源: $path")
}
