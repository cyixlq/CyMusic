package top.cyixlq.cymusic

import android.app.Application

class CyMusicApp : Application() {

    companion object {
        lateinit var instance: CyMusicApp
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

}