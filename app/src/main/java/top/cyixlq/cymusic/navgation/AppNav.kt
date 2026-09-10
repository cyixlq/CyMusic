package top.cyixlq.cymusic.navgation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import top.cyixlq.cymusic.ui.player.PlayerScreen
import top.cyixlq.cymusic.ui.home.HomeScreen
import top.cyixlq.cymusic.ui.search.SearchScreen
import top.cyixlq.cymusic.ui.theme.CyMusicTheme

@Composable
fun AppNav() {
    val backStack = rememberNavBackStack(Route.Home)
    LocalNavController.set(backStack)
    CyMusicTheme {
        NavDisplay(
            entryDecorators = listOf(
                // Add the default decorators for managing scenes and saving state
                rememberSaveableStateHolderNavEntryDecorator(),
                // Then add the view model store decorator
                rememberViewModelStoreNavEntryDecorator()
            ),
            backStack = backStack,
            onBack = { backStack.removeLastOrNull() },
            transitionSpec = {
                slideInHorizontally{ it } togetherWith scaleOut(targetScale = 0.92f)
            },
            popTransitionSpec = {
                scaleIn(initialScale = 0.92f) togetherWith slideOutHorizontally { it }
            },
            predictivePopTransitionSpec = {
                // 可预测性返回动画和退出动画保持一致
                scaleIn(initialScale = 0.92f) togetherWith slideOutHorizontally { it }
            },
            entryProvider = { key ->
                when(key) {
                    is Route.Home -> NavEntry(key) {
                        HomeScreen()
                    }
                    is Route.Search -> NavEntry(key) {
                        SearchScreen()
                    }
                    is Route.Player -> NavEntry(
                        key = key,
                        metadata = NavDisplay.transitionSpec {
                            slideInVertically { it } togetherWith scaleOut(targetScale = 0.92f)
                        } + NavDisplay.popTransitionSpec {
                            scaleIn(initialScale = 0.92f) togetherWith slideOutVertically { it }
                        } + NavDisplay.predictivePopTransitionSpec {
                            scaleIn(initialScale = 0.92f) togetherWith slideOutVertically { it }
                        }
                    ) {
                        PlayerScreen()
                    }
                    else -> NavEntry(key) { Text("Unknown route") }
                }
            }
        )
    }
}