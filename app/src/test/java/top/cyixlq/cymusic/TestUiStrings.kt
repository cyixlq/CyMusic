package top.cyixlq.cymusic

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import top.cyixlq.cymusic.ui.res.LocalIconTable
import top.cyixlq.cymusic.ui.res.LocalStringTable

/**
 * 给 Compose 测试注入 Android 真实的文案与图标表。
 *
 * 共享组件（`:shared`）通过 `CompositionLocal` 取文案，缺省是键名占位；
 * 测试要断言「确定删除吗？」这类真实文案，就必须显式 provide。
 * Robolectric 下 `stringResource` / `painterResource` 走 app 的 `R`，可用。
 */
@Composable
fun WithTestUiStrings(content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalStringTable provides AndroidStringTable,
        LocalIconTable provides AndroidIconTable,
        content = content,
    )
}
