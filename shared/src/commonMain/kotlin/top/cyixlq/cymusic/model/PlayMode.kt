package top.cyixlq.cymusic.model

/**
 * 播放模式。
 *
 * 改造前这里直接复用了 Media3 `Player.REPEAT_MODE_*` 的常量值（0/1/2），
 * 共享层不能依赖 Media3，因此改为自有常量，**数值保持不变**：
 * 已持久化到偏好里的旧值可以原样读取。
 *
 * Android 侧把它映射到 `Player.REPEAT_MODE_*` 时数值恰好一致，无需转换。
 */
object PlayMode {
    const val SEQUENTIAL_ORDER = 0
    const val REPEAT_ONE_ORDER = 1
    const val REPEAT_ALL_ORDER = 2
    const val SHUFFLE_ORDER = 3
}
