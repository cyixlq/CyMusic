package top.cyixlq.cymusic

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import top.cyixlq.cymusic.navgation.AppNav
import top.cyixlq.cymusic.utils.PlaybackRepository
import top.cyixlq.cymusic.utils.Utils

class MainActivity : ComponentActivity() {

    override fun onStart() {
        super.onStart()
        PlaybackRepository.connect()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AppNav()
        }
        Utils.requestNotificationPermission(this)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
        deviceId: Int
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults, deviceId)
        Utils.onPermissionResult(this, requestCode, permissions, grantResults, deviceId)
    }
}