package top.cyixlq.cymusic.navgation

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey

object LocalNavController {

    private var navBackStack: NavBackStack<NavKey>? = null

    fun set(backStack: NavBackStack<NavKey>) {
        navBackStack = backStack
    }

    fun get(): NavBackStack<NavKey>? = navBackStack

}