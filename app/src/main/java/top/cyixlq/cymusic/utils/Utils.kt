package top.cyixlq.cymusic.utils

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.provider.Settings.EXTRA_APP_PACKAGE
import android.provider.Settings.EXTRA_CHANNEL_ID
import androidx.activity.ComponentActivity
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastRoundToInt
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import top.cyixlq.cymusic.CyMusicApp
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.model.PLAYBACK_NOTIFICATION_CHANNEL_ID
import java.util.Locale

object Utils {

    private const val REQUEST_CODE_NOTIFICATION_PERMISSION = 120

    private const val ProgressThreshold = 0.35f

    private val Int.ForOutgoing: Int
        get() = (this * ProgressThreshold).toInt()

    private val Int.ForIncoming: Int
        get() = this - this.ForOutgoing

    fun formatMusicTime(time: Long): String {
        val seconds = (time / 1000).toInt()
        val minutes = seconds / 60
        val remainingSeconds = seconds % 60
        return String.format(Locale.getDefault(), "%02d:%02d", minutes, remainingSeconds)
    }

    fun requestNotificationPermission(activity: ComponentActivity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    activity,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(
                    activity,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    REQUEST_CODE_NOTIFICATION_PERMISSION
                )
            }
        }
    }

    fun onPermissionResult(activity: ComponentActivity, requestCode: Int, permissions: Array<out String?>, grantResults: IntArray, deviceId: Int) {
        if (requestCode == REQUEST_CODE_NOTIFICATION_PERMISSION && grantResults.isNotEmpty()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                // 请求通知权限结果
                if (grantResults[0] != PackageManager.PERMISSION_GRANTED) {
                    // 未授权
                    val isPermissionRationale = ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)
                    AlertDialog.Builder(activity)
                        .setTitle(R.string.tip)
                        .setMessage(
                            if (isPermissionRationale) R.string.need_notification_permission
                            else R.string.reject_notification_permission_forever
                        )
                        .setPositiveButton(
                            if (isPermissionRationale) R.string.request_permission
                            else R.string.go_setting_notification
                        ) { _, _ ->
                            if (isPermissionRationale)
                                requestNotificationPermission(activity)
                            else
                                goAppNotificationSettings(activity)
                        }.setCancelable(false).show()
                }
            }
        }
    }

    private fun goAppNotificationSettings(activity: ComponentActivity) {
        val intent = Intent()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                intent.setAction(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                //这种方案适用于 API 26, 即8.0（含8.0）以上可以用
                intent.putExtra(EXTRA_APP_PACKAGE, activity.packageName)
                intent.putExtra(EXTRA_CHANNEL_ID, PLAYBACK_NOTIFICATION_CHANNEL_ID)
                activity.startActivity(intent)
            } catch (_: Exception) {
                activity.getString(R.string.go_setting_notification_error).toastShort()
            }
        }
    }

    fun startBrowserUrl(url: String) {
        val browserIntent = Intent(Intent.ACTION_VIEW, url.toUri())
        browserIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            CyMusicApp.instance.startActivity(browserIntent)
        } catch (_: Exception) {
        }
    }

    fun materialSharedAxisXIn(
        forward: Boolean,
        slideDistance: Int = 30.dp2px(),
        durationMillis: Int = 325,
    ): EnterTransition =
        slideInHorizontally(
            animationSpec =
                tween(
                    durationMillis = durationMillis,
                    easing = FastOutSlowInEasing,
                ),
            initialOffsetX = {
                if (forward) slideDistance else -slideDistance
            },
        ) +
                fadeIn(
                    animationSpec =
                        tween(
                            durationMillis = durationMillis.ForIncoming,
                            delayMillis = durationMillis.ForOutgoing,
                            easing = LinearOutSlowInEasing,
                        ),
                )

    fun materialSharedAxisXOut(
        forward: Boolean,
        slideDistance: Int = 30.dp2px(),
        durationMillis: Int = 325,
    ): ExitTransition =
        slideOutHorizontally(
            animationSpec =
                tween(
                    durationMillis = durationMillis,
                    easing = FastOutSlowInEasing,
                ),
            targetOffsetX = {
                if (forward) -slideDistance else slideDistance
            },
        ) +
                fadeOut(
                    animationSpec =
                        tween(
                            durationMillis = durationMillis.ForOutgoing,
                            delayMillis = 0,
                            easing = FastOutLinearInEasing,
                        ),
                )
}