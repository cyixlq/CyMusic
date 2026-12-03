package top.cyixlq.cymusic.navgation

import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.layout.PaneAdaptedValue
import androidx.compose.material3.adaptive.navigation3.LocalListDetailSceneScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable

/**
 * 当前 Composable 是否显示在「列表-详情」双窗格的详情窗格里。
 *
 * 用途只有一个：**双窗格时详情页不显示返回箭头**。
 * 宽屏下左侧列表一直可见，用户点另一项就能换内容，返回箭头既多余又误导
 * （它暗示「回到列表」，但列表本来就在旁边）。窄屏单栏时仍要返回箭头。
 *
 * 判定依据是 Material3 Adaptive 自己算出来的 scaffold 值，不手写宽度断点：
 * 列表映射到 Secondary、详情映射到 Primary（见 `ListDetailPaneScaffoldRole`），
 * 两个窗格同时 Expanded 就是并排显示。
 *
 * 读 `targetState` 而不是 `currentState`：转场动画期间按钮就该消失，
 * 等动画结束再消失会让用户看到一次多余的跳动。
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
@ReadOnlyComposable
fun isDetailPane(): Boolean {
    val scope = LocalListDetailSceneScope.current ?: return false
    val value = scope.scaffoldTransitionScope.scaffoldStateTransition.targetState
    return value.primary == PaneAdaptedValue.Expanded &&
        value.secondary == PaneAdaptedValue.Expanded
}
