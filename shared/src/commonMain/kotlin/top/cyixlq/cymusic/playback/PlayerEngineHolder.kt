package top.cyixlq.cymusic.playback

/**
 * 当前播放引擎的持有者。
 *
 * 平台入口在启动时装入具体实现：
 * - Android：连接到 `MusicPlayerService` 后装入 `Media3PlayerEngine`
 * - 桌面：`main` 里装入 `VlcPlayerEngine`
 *
 * 仓库层只通过这里取引擎，不再直接引用 Media3 的 `MediaController`，
 * 这是把业务逻辑与播放内核解耦的关键点。
 */
object PlayerEngineHolder {

    @Volatile
    private var engine: PlayerEngine? = null

    /** 装入引擎。传 null 表示断开（如服务被解绑）。 */
    fun install(engine: PlayerEngine?) {
        this.engine = engine
    }

    /** 当前引擎；未装入时为 null。 */
    fun current(): PlayerEngine? = engine
}
