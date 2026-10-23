package top.cyixlq.cymusic.utils

import android.annotation.SuppressLint
import android.content.Context
import top.cyixlq.cymusic.CyMusicApp
import androidx.core.content.edit

object PreferenceManager {

    private const val PREF_NAME = "cy_music_uu"
    private val mContext = CyMusicApp.instance

    private val mPref by lazy { mContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE) }

    fun getString(key: String, defaultValue: String): String = mPref.getString(key, defaultValue) ?: ""

    fun putString(key: String, value: String) = mPref.edit { putString(key, value) }

    @SuppressLint("UseKtx")
    fun putStringSync(key: String, value: String): Boolean =
        mPref.edit().putString(key, value).commit()

    fun getLong(key: String, defaultValue: Long): Long = mPref.getLong(key, defaultValue)

    fun putLong(key: String, value: Long) = mPref.edit { putLong(key, value) }

}