package top.cyixlq.cymusic.data.repository

import com.google.gson.annotations.SerializedName
import com.google.gson.reflect.TypeToken
import top.cyixlq.cymusic.model.CACHE_DURATION
import top.cyixlq.cymusic.utils.GsonUtil
import java.lang.reflect.Type

interface StringStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
}

class ListCache(
    private val store: StringStore,
    private val now: () -> Long = { System.currentTimeMillis() },
) {

    fun <T> read(key: String, valueType: Type): T? {
        val raw = store.getString(key)?.takeIf { it.isNotEmpty() } ?: return null
        val wrapperType = TypeToken.getParameterized(CachedValue::class.java, valueType).type
        val cached = runCatching<CachedValue<T>?> {
            GsonUtil.getGson().fromJson(raw, wrapperType)
        }.getOrNull() ?: return null
        val value = cached.value ?: return null
        return value.takeIf { now() - cached.savedAt <= CACHE_DURATION }
    }

    fun <T> write(key: String, value: T) {
        store.putString(key, GsonUtil.toJson(CachedValue(now(), value)))
    }
}

data class CachedValue<T>(
    @SerializedName("savedAt") val savedAt: Long,
    @SerializedName("value") val value: T?,
)
