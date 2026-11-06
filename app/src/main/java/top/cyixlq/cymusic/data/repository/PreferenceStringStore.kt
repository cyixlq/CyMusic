package top.cyixlq.cymusic.data.repository

import top.cyixlq.cymusic.utils.PreferenceManager

object PreferenceStringStore : StringStore {
    override fun getString(key: String): String? = PreferenceManager.getString(key, "")
    override fun putString(key: String, value: String) = PreferenceManager.putString(key, value)
}
