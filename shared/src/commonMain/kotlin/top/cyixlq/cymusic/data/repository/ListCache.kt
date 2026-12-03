package top.cyixlq.cymusic.data.repository

import com.google.gson.annotations.SerializedName
import com.google.gson.reflect.TypeToken
import top.cyixlq.cymusic.model.CACHE_DURATION
import top.cyixlq.cymusic.utils.GsonUtil
import java.lang.reflect.Type

interface StringStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String)

    /**
     * 同步落盘：方法返回后值必须已经在磁盘上（或至少已提交给系统）。
     *
     * 只有「进程即将消失」的写入点需要它——典型是播放快照：
     * Android 的 `SharedPreferences.apply()` 是异步的，`onDestroy` 之后的那次写
     * 很可能随进程一起丢掉，于是用户重启后回到上一首而不是关掉应用前那一首。
     *
     * 默认实现等同 [putString]：桌面端的 `Properties` 写文件本来就是同步的。
     * Android 实现覆盖为 `commit()`。
     */
    fun putStringSync(key: String, value: String) {
        putString(key, value)
    }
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
