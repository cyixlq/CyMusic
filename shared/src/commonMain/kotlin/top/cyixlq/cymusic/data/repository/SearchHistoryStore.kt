package top.cyixlq.cymusic.data.repository

import com.google.gson.reflect.TypeToken
import top.cyixlq.cymusic.utils.GsonUtil

/**
 * 搜索历史（本地持久化，按最近使用倒序）。
 *
 * 只保留文本关键词，最多 [MAX_SIZE] 条：与主流音乐应用一致，重复搜索会提到最前，
 * 超出上限时丢弃最旧的一条。存储格式为 JSON 数组，解析失败按空历史处理。
 */
class SearchHistoryStore(
    private val store: StringStore,
) {

    fun read(): List<String> {
        val raw = store.getString(KEY)?.takeIf { it.isNotEmpty() } ?: return emptyList()
        return runCatching<List<String>?> {
            GsonUtil.getGson().fromJson(raw, object : TypeToken<List<String>>() {}.type)
        }.getOrNull()
            ?.filter { it.isNotBlank() }
            .orEmpty()
            .distinct()
            .take(MAX_SIZE)
    }

    /** 记录一次搜索：已存在则提到最前，否则插入最前，并截断到上限。 */
    fun add(keyword: String): List<String> {
        val word = keyword.trim()
        if (word.isEmpty()) return read()
        val next = (listOf(word) + read().filterNot { it.equals(word, ignoreCase = true) })
            .take(MAX_SIZE)
        write(next)
        return next
    }

    fun remove(keyword: String): List<String> {
        val next = read().filterNot { it == keyword }
        write(next)
        return next
    }

    fun clear(): List<String> {
        write(emptyList())
        return emptyList()
    }

    private fun write(value: List<String>) = store.putString(KEY, GsonUtil.toJson(value))

    companion object {
        private const val KEY = "search_history_v1"
        const val MAX_SIZE = 20
    }
}
