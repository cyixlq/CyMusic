package top.cyixlq.cymusic.platform.kw

import top.cyixlq.cymusic.model.bean.Comment
import top.cyixlq.cymusic.platform.formatCommentTime

internal fun KwComment.toComment(nowSeconds: Long): Comment = Comment(
    id = id,
    userName = KwText.decode(userName),
    content = KwText.decode(msg).replace("\r\n", "\n").trim(),
    time = formatCommentTime(time, nowSeconds),
    avatarUrl = userPic?.takeIf { it.isNotBlank() }?.toHttps(),
    likeCount = likeNum?.toIntOrNull() ?: 0,
    replies = childComments.map { it.toComment(nowSeconds) },
)
