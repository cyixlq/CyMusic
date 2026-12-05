package top.cyixlq.cymusic.desktop

/**
 * 播放失败提示的去重判定。
 *
 * 规则（用户指定）：**一首歌失败只提示一次；切到下一首仍失败则再提示；
 * 启动期错误（libVLC 起不来）用固定 key，只提示一次。**
 *
 * **为什么必须去重**：`PlaybackCoordinator` 只在失败时写 `errorMessage`，成功回调与切歌
 * 都**不清它**（`applySnapshot` / `syncQueueState` 都不碰该字段）。一次失败之后，
 * 这条文案会在整个会话里一直留在状态里，于是：
 * - 按帧判断 → 每次重组都弹一遍，刷屏；
 * - 只按 songKey 去重（brief 的初版写法）→ 自动切到下一首时 songKey 变了、文案还是
 *   上一首的，会把**上一首的错误**当成当前这首的弹出来。
 *
 * **实际采用的判据：文案变了才算一次新的失败。**
 * 能这样做是因为失败文案本身就带曲名与原因（`解析播放地址失败：<歌名>（<原因>）`、
 * `播放失败：<歌名>（…）`），换一首歌失败必然是另一条文案。反过来，文案不变就说明
 * 是**同一条**还挂在状态里的旧错误——既不该重复弹，也不该在切歌后记到新曲目名下。
 *
 * **为什么不做「播放成功后重置」**：控制器原始要求里有这一条，但它在本层**无法实现**。
 * `PlaybackState` 是 `StateFlow` 的值；`reportError` 写入相同字符串时 `copy()` 的结果与
 * 旧值相等，StateFlow 根本不会发射。因此「同一首歌、同一句文案，中间成功播放过一次后
 * 又失败」这个事件在 UI 侧完全观察不到。要区分它必须给共享播放状态加一个失败代数计数器，
 * 那属于 `PlaybackCoordinator` 的改动，不在本任务范围内。
 *
 * **已知可见局限**：VLC 引擎的错误文案是常量（`VLC 播放失败`，见 `VlcPlayerEngine.error`）。
 * 两首歌**以这句话连续失败**时，第二次会被判为同一条错误而不提示。宁可少一条，
 * 也不弹一条归属错误的提示；要修同样需要上面那个代数计数器。
 */
internal class PlaybackErrorDedupe {

    /** 上一帧见过的文案（已归一化：空白视为 null）。用来判断是不是一次新的失败。 */
    private var lastSeenMessage: String? = null

    /**
     * 处理一帧播放状态，返回需要展示的文案（`null` = 不展示）。
     *
     * @param message 当前错误文案；`null` 或空白表示没有错误。
     *   启动期错误传 `startupError`，歌曲错误传 `state.errorMessage`。
     */
    fun decide(message: String?): String? {
        val fresh = message?.takeIf { it.isNotBlank() }
        val isNewError = fresh != lastSeenMessage
        lastSeenMessage = fresh
        return if (isNewError) fresh else null
    }
}
