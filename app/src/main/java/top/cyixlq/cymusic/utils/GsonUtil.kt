package top.cyixlq.cymusic.utils

import android.util.Log
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

object GsonUtil {

    private val mGson by lazy { Gson() }

    fun getGson(): Gson = mGson

    inline fun <reified T> fromJson(json: String): T? {
        return try {
            getGson().fromJson<T>(json, T::class.java)
        } catch (_: Exception) {
            null
        }
    }

    fun toJson(obj: Any): String = mGson.toJson(obj)

    inline fun <reified T> fromJsonByToken(json: String): T? {
        return try {
            val token = object : TypeToken<T>(){}.type
            getGson().fromJson(json, token)
        } catch (e: Exception) {
            Log.e("CYTAG", "fromJsonByToken error: ", e)
            null
        }
    }
}