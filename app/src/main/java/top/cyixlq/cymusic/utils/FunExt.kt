package top.cyixlq.cymusic.utils

import android.util.TypedValue
import android.widget.Toast
import top.cyixlq.cymusic.CyMusicApp

fun String.toastShort() =
    Toast.makeText(CyMusicApp.instance, this, Toast.LENGTH_SHORT).show()


fun String.toastLong() =
    Toast.makeText(CyMusicApp.instance, this, Toast.LENGTH_LONG).show()

fun Int.dp2px(): Int =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, this.toFloat(), CyMusicApp.instance.resources.displayMetrics).toInt()

fun Int.getString(): String =
    CyMusicApp.instance.getString(this)

fun Int.getString(vararg args: Any): String =
    CyMusicApp.instance.getString(this, *args)