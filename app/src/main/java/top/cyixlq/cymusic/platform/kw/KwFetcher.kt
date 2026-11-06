package top.cyixlq.cymusic.platform.kw

import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import top.cyixlq.cymusic.utils.GsonUtil
import java.io.IOException

class KwParseException(message: String) : IOException(message)

class KwFetcher(
    private val gson: Gson = GsonUtil.getGson(),
) {

    suspend fun <T> getJson(url: String, type: Class<T>): T {
        val text = fetchText(url)
        return gson.fromJson(text, type) ?: throw KwParseException("empty body")
    }

    suspend fun fetchText(url: String, headers: Map<String, String> = emptyMap()): String = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(url).get()
        headers.forEach { (key, value) -> builder.header(key, value) }
        val request = builder.build()
        KwHttp.client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            response.body?.string().orEmpty()
        }
    }

    suspend fun fetchBytes(url: String): ByteArray = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).get().build()
        KwHttp.client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            response.body?.bytes() ?: throw KwParseException("empty body")
        }
    }
}
