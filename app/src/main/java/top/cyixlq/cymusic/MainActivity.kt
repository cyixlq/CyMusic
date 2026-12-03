package top.cyixlq.cymusic

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.remember
import top.cyixlq.cymusic.navgation.AppNav
import top.cyixlq.cymusic.update.AndroidAppNavPlatformHooks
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
            // 导航层的平台切口（检查更新 / 跳更新链接）由 Activity 装配。
            // 传 Activity 而不是 applicationContext：跳转用的是裸 Intent（无 action、无 NEW_TASK），
            // 从 Application 上下文发出去会抛异常，更新按钮就成了静默失效。
            val hooks = remember { AndroidAppNavPlatformHooks(this) }
            AppNav(hooks)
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