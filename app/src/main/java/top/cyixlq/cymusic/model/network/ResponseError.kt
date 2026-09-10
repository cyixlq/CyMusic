package top.cyixlq.cymusic.model.network

class ResponseError constructor(
    val code: Int,
    val msg: String
): RuntimeException()