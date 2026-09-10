package top.cyixlq.cymusic.model

import androidx.annotation.IntDef
import androidx.media3.common.Player

const val BASE_URL = "https://www.qqmp3.vip/"
const val HOST = "www.qqmp3.vip"
const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"
const val UA = "Chromium\";v=\"122\", \"Not(A:Brand\";v=\"24\", \"Google Chrome\";v=\"122"
const val PLATFORM = "Windows"
const val CODE_OK = 200
const val CACHE_DURATION = 60 * 60 * 1000 // 缓存时长60分钟
const val PLAYBACK_NOTIFICATION_CHANNEL_ID = "media_session_channel"

object PlayMode {
    const val SEQUENTIAL_ORDER = Player.REPEAT_MODE_OFF
    const val REPEAT_ONE_ORDER = Player.REPEAT_MODE_ONE
    const val REPEAT_ALL_ORDER = Player.REPEAT_MODE_ALL
    const val SHUFFLE_ORDER = 3
}

@Retention(AnnotationRetention.SOURCE)
@IntDef(PlayMode.SEQUENTIAL_ORDER, PlayMode.REPEAT_ALL_ORDER, PlayMode.REPEAT_ONE_ORDER, PlayMode.SHUFFLE_ORDER)
@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD)
annotation class PlayModeType
