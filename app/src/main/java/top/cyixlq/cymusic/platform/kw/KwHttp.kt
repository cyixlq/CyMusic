package top.cyixlq.cymusic.platform.kw

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

object KwHttp {

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()
}
