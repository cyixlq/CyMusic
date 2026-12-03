package top.cyixlq.cymusic.data.local

/**
 * 下载任务状态。
 *
 * 阶段 6 从 `DownloadTaskEntity.kt` 搬入共享层：它就是几个字符串常量，
 * 与 Room 无关，而界面（下载列表、本地页）与 `DownloadTask` 的默认值都要用。
 *
 * 包名保持 `data.local` 不变，是为了让 Android 侧与既有测试的 import 一行都不用改；
 * 真正的 Room 实体（`DownloadTaskEntity`）仍留在 `:app`，阶段 7 再处理。
 */
object DownloadStatus {
    const val QUEUED = "queued"
    const val RUNNING = "running"
    const val DONE = "done"
    const val FAILED = "failed"
}
