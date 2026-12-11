package top.cyixlq.cymusic.update

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 一次「应用进入」内的检查更新会话。
 *
 * ## 为什么需要它
 *
 * 检查更新挂在 `AppNav` 的组合里。`MainActivity` 没有声明 `configChanges`，
 * 转屏会**销毁并重建 Activity**，整套组合重新跑一遍——直接写
 * `LaunchedEffect(Unit) { checkUpdate() }` 的话，每转一次屏就再请求一次接口，
 * 有更新就再弹一次弹框。
 *
 * 「只在应用进入时检测一次」的边界是**进程**，不是 Activity 组合。
 * 因此结果与「是否已发过请求」都放在进程级实例里（[ProcessUpdateCheckSession]），
 * 重组 / 重建 Activity / 转屏都不会再触发网络请求；用户关掉弹框后
 * [dismiss] 也把结果清掉，转屏回来不会再弹。
 *
 * [result] 用 Compose 的 `mutableStateOf`：`AppNav` 直接读它就能在结果到达时重组，
 * 不需要额外再传一层回调。
 */
class UpdateCheckSession {

    /** 本次进程的检查结果；`null` 表示「还没检查完」或「已处理过/用户已关闭」。 */
    var result: UpdateCheckResult? by mutableStateOf(null)
        private set

    /** 是否已经发起过检查。用于保证一个进程只请求一次。 */
    var started: Boolean = false
        private set

    /**
     * 确保本次会话发起过检查。
     *
     * 重复调用不会重复执行 [load]——[started] 在挂起之前就置位，
     * 因此并发/连续调用也只会请求一次。
     */
    suspend fun ensureChecked(load: suspend () -> UpdateCheckResult?) {
        if (started) return
        started = true
        result = load()
    }

    /** 用户处理完弹框（关闭 / 已跳转更新）。之后转屏回来不会再弹。 */
    fun dismiss() {
        result = null
    }
}

/**
 * 进程级实例。
 *
 * 不放进 `remember`：`remember` 的生命周期是**组合**，转屏重建 Activity 时会丢，
 * 而那正是要防的场景。放在顶层对象里，生命周期才会跟着进程走到应用退出。
 *
 * 桌面端同样是进程级——那边的窗口重建很少见，但语义一致：一次进入只查一次。
 */
val ProcessUpdateCheckSession = UpdateCheckSession()
