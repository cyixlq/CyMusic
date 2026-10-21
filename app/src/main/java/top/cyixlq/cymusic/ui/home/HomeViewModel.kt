package top.cyixlq.cymusic.ui.home

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import top.cyixlq.cymusic.model.CACHE_DURATION
import top.cyixlq.cymusic.model.CODE_OK
import top.cyixlq.cymusic.model.bean.SongInfo
import top.cyixlq.cymusic.model.network.ApiManager
import top.cyixlq.cymusic.model.network.ResponseError
import top.cyixlq.cymusic.utils.GsonUtil
import top.cyixlq.cymusic.utils.PreferenceManager

class HomeViewModel : ViewModel() {

    private val _isHotSongsLoading = MutableStateFlow(false)
    val isHotSongsLoading = _isHotSongsLoading.asStateFlow()

    private val _hotSongsError = MutableStateFlow<Throwable?>(null)
    val hotSongsError = _hotSongsError.asStateFlow()

    private val _hotSongs = MutableStateFlow(emptyList<SongInfo>())
    val hotSongs = _hotSongs.asStateFlow()

    private val _isNewSongsLoading = MutableStateFlow(false)
    val isNewSongsLoading = _isNewSongsLoading.asStateFlow()

    private val _newSongsError = MutableStateFlow<Throwable?>(null)
    val newSongsError = _newSongsError.asStateFlow()

    private val _newSongs = MutableStateFlow(emptyList<SongInfo>())
    val newSongs = _newSongs.asStateFlow()

    init {
        getNewSongs()
        getHotSongs()
    }

    fun getHotSongs(isRefresh: Boolean = false) {
        viewModelScope.launch {
            flow {
                val currentUpTime = SystemClock.uptimeMillis()
                if (!isRefresh) {
                    val updateTime = PreferenceManager.getLong("hot_songs_update", 0L)
                    if (currentUpTime - updateTime <= CACHE_DURATION) {
                        val json = PreferenceManager.getString("hot_songs_json", "")
                        if (json.isNotEmpty()) {
                            val data = GsonUtil.fromJsonByToken<MutableList<SongInfo>>(json)
                            if (data != null) {
                                emit(data)
                                return@flow
                            }
                        }
                    }
                }
                val response = ApiManager.getApiService().getHotSongs()
                if (response.code != CODE_OK || response.data == null) {
                    throw ResponseError(response.code, response.message)
                }
                PreferenceManager.putLong("hot_songs_update", currentUpTime)
                PreferenceManager.putString("hot_songs_json", GsonUtil.toJson(response.data))
                emit(response.data)
            }.flowOn(Dispatchers.IO).onStart {
                _isHotSongsLoading.value = true
            }.onCompletion {
                _isHotSongsLoading.value = false
            }.catch { error ->
                _hotSongsError.value = error
            }.collectLatest {
                _hotSongs.value = it
                _hotSongsError.value = null
            }
        }
    }

    fun getNewSongs(isRefresh: Boolean = false) {
        viewModelScope.launch {
            flow {
                val currentUpTime = SystemClock.uptimeMillis()
                if (!isRefresh) {
                    val updateTime = PreferenceManager.getLong("new_songs_update", 0L)
                    if (currentUpTime - updateTime <= CACHE_DURATION) {
                        val json = PreferenceManager.getString("new_songs_json", "")
                        if (json.isNotEmpty()) {
                            val data = GsonUtil.fromJsonByToken<MutableList<SongInfo>>(json)
                            if (data != null) {
                                emit(data)
                                return@flow
                            }
                        }
                    }
                }
                val response = ApiManager.getApiService().getNewSongs()
                if (response.code != CODE_OK || response.data == null) {
                    throw ResponseError(response.code, response.message)
                }
                PreferenceManager.putLong("new_songs_update", currentUpTime)
                PreferenceManager.putString("new_songs_json", GsonUtil.toJson(response.data))
                emit(response.data)
            }.flowOn(Dispatchers.IO).onStart {
                _isNewSongsLoading.value = true
            }.onCompletion {
                _isNewSongsLoading.value = false
            }.catch { error ->
                _newSongsError.value = error
            }.collectLatest {
                _newSongs.value = it
                _newSongsError.value = null
            }
        }
    }


}