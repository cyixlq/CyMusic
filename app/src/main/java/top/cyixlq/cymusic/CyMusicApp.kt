package top.cyixlq.cymusic

import top.cyixlq.cymusic.utils.PlaybackRepository

import android.app.Application

class CyMusicApp : Application() {

    companion object {
        lateinit var instance: CyMusicApp
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        PlaybackRepository.initialize(this)
    }

}