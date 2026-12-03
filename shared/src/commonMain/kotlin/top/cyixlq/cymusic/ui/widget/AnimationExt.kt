package top.cyixlq.cymusic.ui.widget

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
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 水平 shared-axis 进场动画。
 *
 * 原实现在 `app/utils/Utils.kt`，用 `30.dp2px()` 取像素，那是 Android 专有 API；
 * 这里改成 `@Composable` + `LocalDensity`，两端都能用。调用点都在 Composable
 * 作用域内（`AnimatedVisibility(enter = ...)` 的参数），加 `@Composable` 不影响使用。
 */
@Composable
fun materialSharedAxisXIn(
    forward: Boolean,
    slideDistance: Dp = 30.dp,
    durationMillis: Int = 325,
): EnterTransition {
    val distancePx = with(LocalDensity.current) { slideDistance.roundToPx() }
    val outgoing = (durationMillis * 0.35f).toInt()
    val incoming = durationMillis - outgoing
    return slideInHorizontally(
        animationSpec = tween(durationMillis = durationMillis, easing = FastOutSlowInEasing),
        initialOffsetX = { if (forward) distancePx else -distancePx },
    ) + fadeIn(
        animationSpec = tween(
            durationMillis = incoming,
            delayMillis = outgoing,
            easing = LinearOutSlowInEasing,
        ),
    )
}

/** 水平 shared-axis 退场动画，与 [materialSharedAxisXIn] 对称。 */
@Composable
fun materialSharedAxisXOut(
    forward: Boolean,
    slideDistance: Dp = 30.dp,
    durationMillis: Int = 325,
): ExitTransition {
    val distancePx = with(LocalDensity.current) { slideDistance.roundToPx() }
    val outgoing = (durationMillis * 0.35f).toInt()
    return slideOutHorizontally(
        animationSpec = tween(durationMillis = durationMillis, easing = FastOutSlowInEasing),
        targetOffsetX = { if (forward) -distancePx else distancePx },
    ) + fadeOut(
        animationSpec = tween(
            durationMillis = outgoing,
            delayMillis = 0,
            easing = FastOutLinearInEasing,
        ),
    )
}
