package top.cyixlq.cymusic.model.network

import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import top.cyixlq.cymusic.model.BASE_URL
import top.cyixlq.cymusic.utils.CLog
import java.util.concurrent.TimeUnit

object ApiManager {

    private val httpLoggingInterceptor = HttpLoggingInterceptor { message ->
        CLog.d("OkHttp", message)
    }.apply {
        level = HttpLoggingInterceptor.Level.BODY
    }

    private val okhttpClient = OkHttpClient.Builder()
        .addInterceptor(CommonHeaderInterceptor())
        .addInterceptor(Interceptor { chain ->
            if (CLog.isEnabled) {
                httpLoggingInterceptor.intercept(chain)
            } else {
                chain.proceed(chain.request())
            }
        })
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()

    private val retrofit = Retrofit.Builder()
        .baseUrl(BASE_URL)
        .client(okhttpClient)
        .addConverterFactory(GsonConverterFactory.create())
        .build()

    private val apiService = retrofit.create<ApiService>(ApiService::class.java)

    fun getApiService() = apiService

}