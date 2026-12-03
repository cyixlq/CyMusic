package top.cyixlq.cymusic.source

import org.json.JSONArray
import org.json.JSONObject
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.platform.kg.kgHashKeyOf

/**
 * 构造传给插件的 `musicInfo`（技术方案 5.2）。
 *
 * 对标项目把完整的 `MusicInfo` 对象原样交给插件，插件各平台实现会从中读取不同字段
 * （如 mg 读 `copyrightId`、kg 读各音质 `hash`、tx 读 `strMediaMid`）。因此这里除公用字段外，
 * 还要带上 `types`/`_types`（音质与各档文件的映射）以及平台相关的 `extra`。
 */
fun buildMusicInfo(song: Song, source: String? = null): JSONObject {
    val info = JSONObject()
        .put("id", song.id)
        .put("name", song.name)
        .put("singer", song.artist)
        .put("source", source ?: song.platform.id)
        .put("interval", formatInterval(song.duration))
        .put("songmid", song.id)

    song.album?.let { info.put("albumName", it) }
    song.cover?.let { info.put("img", it) }

    // 与对标一致：types 为音质数组，_types 为「音质 -> {size, hash?}」映射。
    val types = JSONArray()
    val typed = JSONObject()
    song.availableQualities.forEach { quality ->
        val entry = JSONObject().put("type", quality.id)
        types.put(entry)
        val detail = JSONObject()
        song.extra[quality.id]?.let { detail.put("size", it) }
        if (song.platform == Platform.KG) {
            song.extra[kgHashKeyOf(quality)]?.let { detail.put("hash", it) }
        }
        typed.put(quality.id, detail)
    }
    info.put("types", types)
    info.put("_types", typed)

    song.extra.forEach { (key, value) ->
        // 平台字段不得覆盖公用字段（id / name / source 等）。
        if (!info.has(key)) info.put(key, value)
    }
    return info
}

/** 与对标 `formatPlayTime` 一致：`mm:ss`。 */
private fun formatInterval(durationMillis: Long): String {
    val totalSeconds = durationMillis / 1000
    return "%02d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}

/** 供质量集合使用：把 [Quality] 转成插件识别的字符串（与 `Quality.id` 相同）。 */
internal fun Quality.pluginId(): String = id
