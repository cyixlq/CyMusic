package top.cyixlq.cymusic.navgation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable
import top.cyixlq.cymusic.model.bean.SongInfo

sealed class Route: NavKey {

    @Serializable
    data object Home : Route()

    @Serializable
    data object Player : Route()

    @Serializable
    data object Search : Route()

}