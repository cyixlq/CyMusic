package top.cyixlq.cymusic.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import top.cyixlq.cymusic.utils.CLog

/**
 * 把「一次播放失败」变成一条 Sonner 提示。
 *
 * 判据是 [top.cyixlq.cymusic.playback.PlaybackState.errorSeq] 而不是错误文案：
 *
 * - `errorMessage` 是 `StateFlow` 的值，重复写同一句不会发射（同一首歌连续失败两次
 *   只看得见第一次）；
 * - 按文案去重也不行——VLC 对所有失败都发同一句 `VLC 播放失败`，连续两首坏流会被压成一条。
 *
 * 计数器每失败一次就变，因此**一首歌失败弹一次、自动切歌后下一首再失败再弹一次**
 * 都能精确达成。播放成功不推进计数器，所以「播放成功就不弹」自动成立，
 * 不需要任何「成功时重置」的逻辑；同一首歌重试再失败就是又一次自增，自然再弹。
 *
 * 本组件必须处在 `SonnerToasterProvider` 的**内部**（`AppNav` 里），
 * 否则读到的 `LocalToaster` 是 [NoopToaster]，提示静默丢弃。
 */
@Composable
fun PlaybackErrorToasts() {
    val playbackUi = LocalPlaybackUi.current
    val toaster = LocalToaster.current

    // 已经提示过的代数。用 `rememberSaveable` 而不是 `remember`：Android 转屏会重建
    // 整个组合（`MainActivity` 没声明 `configChanges`），而播放状态在进程里存活。
    // 只用 `remember` 的话，一次失败之后转屏会把那条旧提示再弹一遍。
    var handledSeq by rememberSaveable { mutableStateOf(0L) }

    LaunchedEffect(playbackUi) {
        playbackUi.state.collect { state ->
            val seq = state.errorSeq
            // 代数**倒退**说明播放层被重建了（Android 断线重连会把桥接状态重置成
            // `PlaybackState()`，代数回到 0）。此时把记忆量归零，
            // 否则新的失败在代数追平原值之前都弹不出来。
            if (seq < handledSeq) handledSeq = 0
            if (seq <= handledSeq) return@collect
            handledSeq = seq
            val message = state.errorMessage?.takeIf { it.isNotBlank() } ?: return@collect
            CLog.w(TAG, "playback error: $message")
            toaster.show(message)
        }
    }
}

private const val TAG = "PlaybackError"
