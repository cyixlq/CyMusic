package top.cyixlq.cymusic.ui

import org.jetbrains.compose.resources.StringResource
import top.cyixlq.cymusic.ui.res.MessageType

/**
 * 一条待展示的提示。
 *
 * ViewModel 只负责「产生」提示，不负责「弹出」——`StringResource` 是普通对象，
 * ViewModel 可以安全持有；真正的解析（`getString`，挂起函数）与展示由 UI 层的
 * Sonner 完成。
 *
 * [id] 必须唯一且单调递增：Sonner 用它做去重与 dismiss 定位，重复 id 会让
 * 新消息覆盖旧消息，`consumeMessage(id)` 也会删错条目。
 */
data class UiMessage(
    val id: Long,
    val res: StringResource,
    val args: List<Any> = emptyList(),
    val type: MessageType = MessageType.NORMAL,
)
