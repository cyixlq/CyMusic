package top.cyixlq.cymusic.model

/**
 * Android 平台专属常量。
 *
 * 共享模块（`:shared`）不感知通知、渠道等 Android 概念，
 * 这些只留在 App 层；`model/Const.kt` 里只保留了跨平台部分。
 */
const val PLAYBACK_NOTIFICATION_CHANNEL_ID = "media_session_channel"
