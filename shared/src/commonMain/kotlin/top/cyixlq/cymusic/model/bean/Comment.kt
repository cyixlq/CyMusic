package top.cyixlq.cymusic.model.bean

/** 评论类型（R6：热门 / 最新两个视图）。 */
enum class CommentKind { HOT, LATEST }

/**
 * 公用评论实体（UI 只依赖它，不引用平台 DTO）。
 *
 * [time] 为可直接展示的时间文本；各平台时间格式不同，由数据层统一格式化。
 */
data class Comment(
    val id: String,
    val userName: String,
    val content: String,
    val time: String,
    val avatarUrl: String?,
    val likeCount: Int,
    val replies: List<Comment> = emptyList(),
)
