package top.cyixlq.cymusic.model.network

import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import top.cyixlq.cymusic.model.BASE_URL
import java.util.concurrent.TimeUnit

object ApiManager {

    private val okhttpClient = OkHttpClient.Builder()
        .addInterceptor(CommonHeaderInterceptor())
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