package top.cyixlq.cymusic.model.bean

import androidx.annotation.Keep


@Keep
data class BaseResponse<T>(
    val code: Int,
    val data: T?,
    val message: String
)