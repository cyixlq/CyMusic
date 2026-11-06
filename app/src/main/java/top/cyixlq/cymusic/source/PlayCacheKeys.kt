package top.cyixlq.cymusic.source

object PlayCacheKeys {

    fun format(platform: String, songId: String, quality: String): String = "$platform:$songId:$quality"

    fun parse(key: String): Triple<String, String, String>? {
        val first = key.indexOf(':')
        val last = key.lastIndexOf(':')
        if (first <= 0 || last <= first) return null
        return Triple(key.substring(0, first), key.substring(first + 1, last), key.substring(last + 1))
    }
}
