package com.aleyn.navigation.core.navigator

import androidx.navigation3.runtime.NavBackStack
import com.aleyn.navigation.core.route.NavScreen

/**
 * @author: Aleyn
 * @date: 2026/04/29 16:09
 */
interface NavBackStackController {

    val startRoute: NavScreen

    val navBackStack: NavBackStack<NavScreen>

    val screens: List<NavScreen>

    val current: NavScreen?

    val previous: NavScreen?

    /**
     * True when the back stack has an entry above the start destination, i.e. [goBack] can pop
     * something without emptying the stack.
     */
    val canGoBack: Boolean get() = screens.size > 1

    operator fun contains(direction: NavScreen): Boolean = screens.contains(direction)

    fun indexOf(direction: NavScreen): Int = screens.indexOf(direction)

    fun navigate(direction: NavScreen)

    /**
     * Pops the top entry.
     *
     * The start destination is never popped: when only one entry is left this is a no-op, so the
     * back stack can never become empty ([androidx.navigation3.ui.NavDisplay] requires at least one
     * entry).
     *
     * This does not affect the system back gesture. `NavDisplay` only enables its back handler when
     * the current scene has previous entries, so on the start destination back is left to the
     * platform and the host (activity/window) can still be finished normally.
     *
     * For a back button in your own UI, check [canGoBack] first and finish the host when it is
     * `false`.
     */
    fun goBack()

    fun goBack(direction: NavScreen, inclusive: Boolean = false)

    fun replace(direction: NavScreen)

    fun remove(direction: NavScreen)

    fun resetToStart()

    fun setResult(key: String, value: Any?)

    fun peekResult(key: String): Any?

    fun consumeResult(key: String): Any?

    fun hasResult(key: String): Boolean

    /**
     * Number of results still queued for [key].
     *
     * Results are consumed in insertion order, so this is the number of values
     * [consumeResult] can still return. Implementations without a queue return 0 or 1.
     */
    fun pendingResultCount(key: String): Int = if (hasResult(key)) 1 else 0

    fun clearResult(key: String)
}
