package top.cyixlq.cymusic.model.network

import retrofit2.http.GET
import retrofit2.http.Query
import top.cyixlq.cymusic.model.bean.BaseResponse
import top.cyixlq.cymusic.model.bean.PlayInfo
import top.cyixlq.cymusic.model.bean.SongInfo

interface ApiService {

    @GET("api/songs.php?type=new")
    suspend fun getNewSongs(): BaseResponse<List<SongInfo>>

    @GET("api/songs.php")
    suspend fun getHotSongs(): BaseResponse<List<SongInfo>>

    @GET("api/songs.php?type=search")
    suspend fun searchSong(@Query("keyword") keyword: String): BaseResponse<List<SongInfo>>

    @GET("api/kw.php?type=json&level=exhigh&lrc=true")
    suspend fun getSongPlayInfo(@Query("rid") rid: String): BaseResponse<PlayInfo>

}