package top.cyixlq.cymusic.data.local

import androidx.room.ColumnInfo
import androidx.room.Embedded

data class PlaylistWithCount(
    @Embedded val playlist: PlaylistEntity,
    @ColumnInfo(name = "song_count") val songCount: Int,
)
