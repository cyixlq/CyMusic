package top.cyixlq.cymusic.model.network

import okhttp3.Interceptor
import okhttp3.Response
import top.cyixlq.cymusic.model.BASE_URL
import top.cyixlq.cymusic.model.HOST
import top.cyixlq.cymusic.model.PLATFORM
import top.cyixlq.cymusic.model.UA
import top.cyixlq.cymusic.model.USER_AGENT

class CommonHeaderInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val originRequest = chain.request()
        val newRequest = originRequest.newBuilder()
            .addHeader("Referer", BASE_URL)
            .addHeader("User-Agent", USER_AGENT)
            .addHeader("Sec-Ch-Ua", UA)
            .addHeader("Sec-Ch-Ua-Platform", PLATFORM)
            .addHeader("Host", HOST)
            .build()
        return chain.proceed(newRequest)
    }
}