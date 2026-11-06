package top.cyixlq.cymusic.platform.kw

import com.google.gson.annotations.SerializedName

data class KwCommentResponse(
    @SerializedName("code") val code: String? = null,
    @SerializedName("comments") val comments: List<KwComment> = emptyList(),
    @SerializedName("hot_comments") val hotComments: List<KwComment> = emptyList(),
    @SerializedName("comments_counts") val commentsCounts: String? = null,
    @SerializedName("hot_comments_counts") val hotCommentsCounts: String? = null,
)

data class KwComment(
    @SerializedName("id") val id: String = "",
    /** 评论正文，可能含换行与转义字符。 */
    @SerializedName("msg") val msg: String = "",
    /** Unix 秒时间戳（字符串）。 */
    @SerializedName("time") val time: String? = null,
    @SerializedName("u_name") val userName: String = "",
    @SerializedName("u_pic") val userPic: String? = null,
    @SerializedName("like_num") val likeNum: String? = null,
    @SerializedName("child_comments") val childComments: List<KwComment> = emptyList(),
)
