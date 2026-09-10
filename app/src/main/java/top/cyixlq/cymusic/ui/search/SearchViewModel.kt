package top.cyixlq.cymusic.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import top.cyixlq.cymusic.model.CODE_OK
import top.cyixlq.cymusic.model.bean.SongInfo
import top.cyixlq.cymusic.model.network.ApiManager
import top.cyixlq.cymusic.model.network.ResponseError

@OptIn(FlowPreview::class)
@ExperimentalCoroutinesApi
class SearchViewModel : ViewModel() {

    private var keyword = ""

    private val _isLoading = MutableStateFlow(false)
    val isLoading = _isLoading.asStateFlow()

    private val _error: MutableStateFlow<ResponseError?> = MutableStateFlow(null)
    val error = _error.asStateFlow()

    private val _searchResult = MutableStateFlow(emptyList<SongInfo>())
    val searchResult = _searchResult

    fun searchSong(keyword: String = this.keyword) {
        this.keyword = keyword
        viewModelScope.launch {
            flow {
                val response = ApiManager.getApiService().searchSong(keyword)
                if (response.code != CODE_OK || response.data == null) {
                    throw ResponseError(response.code, response.message)
                }
                emit(response.data)
            }.onStart {
                _isLoading.value = true
            }.onCompletion {
                _isLoading.value = false
            }.catch {
                _error.value = it as? ResponseError
                _searchResult.value = emptyList()
            }.collectLatest {
                _error.value = null
                _searchResult.value = it
            }
        }
    }
}