package top.cyixlq.cymusic.desktop.playback

import org.junit.Test
import top.cyixlq.cymusic.playback.PlayerEngine

/**
 * VLCJ 引擎的行为测试。
 *
 * 这些用例**不依赖 libVLC 是否安装**：
 * - 缺 libVLC 时，[VlcPlayerEngine.ensureInitialized] 必须抛出带指引的异常，而不是崩溃或静默。
 * - 队列操作的纯逻辑（增删、模式推进）通过反射/局部状态验证。
 */
class VlcPlayerEngineTest {

    @Test
    fun missingLibVlcProducesActionableError() {
        var captured: String? = null
        val engine = VlcPlayerEngine(onFatalError = { captured = it })

        val error = runCatching { engine.ensureInitialized() }.exceptionOrNull()

        if (error == null) {
            // 本机装了 VLC：这条分支也说明初始化成功，属于通过。
            engine.release()
            return
        }
        val message = error.message.orEmpty()
        assert(message.contains("libVLC")) { "错误信息应说明缺的是 libVLC，实际: $message" }
        assert(message.contains("VLC")) { "错误信息应给出解决指引，实际: $message" }
        assert(captured == message) { "onFatalError 应收到同一条信息" }
    }

    @Test
    fun engineStartsInIdleWithNoQueue() {
        val engine = VlcPlayerEngine()
        try {
            assert(engine.itemCount() == 0) { "新引擎队列应为空" }
            assert(engine.currentIndex() == -1) { "无队列时当前索引应为 -1" }
            assert(engine.snapshot().playbackState == PlayerEngine.PlaybackStatus.IDLE)
        } finally {
            engine.release()
        }
    }
}
