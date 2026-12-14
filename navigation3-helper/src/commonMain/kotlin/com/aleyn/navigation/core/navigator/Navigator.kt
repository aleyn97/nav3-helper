package com.aleyn.navigation.core.navigator

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.savedstate.serialization.SavedStateConfiguration
import com.aleyn.navigation.core.route.NavRegistry
import com.aleyn.navigation.core.route.NavScreen
import com.aleyn.navigation.core.util.navSerializersModule
import kotlinx.serialization.modules.SerializersModule

/**
 * @author : Aleyn
 * @date : 2025/12/2 20:17
 */

@Stable
class NavBackStackState internal constructor(
    override val startRoute: NavScreen,
    internal val entries: NavBackStack<NavScreen>
) : NavBackStackController {
    /**
     * A queued result plus the screen that is supposed to consume it.
     *
     * [owner] is the entry below the page that produced the result, i.e. the page the user returns
     * to. Keeping it lets [pruneResults] drop results whose target page is gone.
     */
    private data class PendingResult(val value: Any?, val owner: NavScreen?)

    /**
     * Pending results per key. Values are queued in insertion order.
     *
     * The map values must stay immutable: replacing the list creates a snapshot write that Compose
     * can observe, while mutating a list in place would not invalidate readers.
     */
    private val resultStore = mutableStateMapOf<String, List<PendingResult>>()

    override val navBackStack: NavBackStack<NavScreen> get() = entries

    override val screens: List<NavScreen> get() = entries

    override val current: NavScreen? get() = entries.lastOrNull()

    override val previous: NavScreen? get() = entries.getOrNull(entries.lastIndex - 1)

    override fun navigate(direction: NavScreen) {
        entries.add(direction)
    }

    override fun goBack() {
        // The start destination is the anchor of the back stack: never pop it.
        if (!canGoBack) return
        entries.removeLastOrNull()
        pruneResults()
    }

    override fun goBack(direction: NavScreen, inclusive: Boolean) {
        val index = entries.lastIndexOf(direction)
        if (index == -1) return

        val fromIndex = if (inclusive) index else index + 1
        if (fromIndex >= entries.size) return

        // Keep at least the start destination.
        val keepSize = fromIndex.coerceAtLeast(1)
        if (keepSize < entries.size) {
            entries.subList(keepSize, entries.size).clear()
            pruneResults()
        }
    }

    override fun replace(direction: NavScreen) {
        entries.lastOrNull() ?: return
        entries[entries.lastIndex] = direction
        pruneResults()
    }

    override fun remove(direction: NavScreen) {
        val index = entries.lastIndexOf(direction)
        // index 0 is the start destination and must stay on the stack.
        if (index <= 0) return
        entries.removeAt(index)
        pruneResults()
    }

    override fun resetToStart() {
        entries.clear()
        entries.add(startRoute)
        pruneResults()
    }

    /**
     * 设置返回值。
     *
     * 同一个 key 多次调用会按调用顺序排队，[consumeResult] 每次只取最早的一个。
     */
    override fun setResult(key: String, value: Any?) {
        val owner = entries.getOrNull(entries.lastIndex - 1)
        resultStore[key] = resultStore[key].orEmpty() + PendingResult(value, owner)
    }

    override fun peekResult(key: String): Any? {
        return resultStore[key]?.firstOrNull()?.value
    }

    override fun consumeResult(key: String): Any? {
        val pending = resultStore[key] ?: return null
        if (pending.isEmpty()) return null

        val value = pending.first()
        val rest = pending.subList(1, pending.size).toList()
        if (rest.isEmpty()) {
            resultStore.remove(key)
        } else {
            resultStore[key] = rest
        }
        return value.value
    }

    override fun hasResult(key: String): Boolean = resultStore[key]?.isNotEmpty() == true

    override fun clearResult(key: String) {
        resultStore.remove(key)
    }

    override fun pendingResultCount(key: String): Int = resultStore[key]?.size ?: 0

    /**
     * Drops queued results whose target page is no longer on the back stack.
     *
     * A result is owned by the entry below the page that produced it, which is normally the page
     * that consumes it. Without this, a flow that is abandoned (the page is popped again before the
     * result is read) would keep the payload alive for the whole process lifetime.
     *
     * Ownership is matched with [NavScreen.equals], so a result survives while any equal
     * destination is still on the stack.
     */
    private fun pruneResults() {
        if (resultStore.isEmpty()) return

        val alive = entries.toHashSet()
        resultStore.keys.toList().forEach { key ->
            val pending = resultStore[key] ?: return@forEach
            val kept = pending.filter { (it.owner == null) || (it.owner in alive) }
            when {
                kept.isEmpty() -> resultStore.remove(key)
                kept.size != pending.size -> resultStore[key] = kept
            }
        }
    }
}

val LocalNavBackStackState = compositionLocalOf<NavBackStackController> {
    error("NavBackStackController not found. Provide LocalNavBackStackState manually or use NavDisplayHelper.")
}

/**
 * Creates a restorable back stack from the shared host state.
 *
 * This is the recommended entry point because it reuses the same serializer configuration that the
 * host uses for destination resolution.
 */
@Composable
fun rememberHelperBackStack(
    startRoute: NavScreen,
    navRegistrySet: Set<NavRegistry>
): NavBackStackState {

    val serializersModule = remember(navRegistrySet) {
        navSerializersModule(navRegistrySet)
    }
    return rememberHelperBackStack(startRoute, serializersModule)
}

@Composable
fun rememberHelperBackStack(
    startRoute: NavScreen,
    serializersModule: SerializersModule
): NavBackStackState {
    val configuration = remember(serializersModule) {
        SavedStateConfiguration {
            this.serializersModule = serializersModule
        }
    }
    return rememberHelperBackStack(startRoute, configuration)
}

/**
 * Creates a restorable back stack with a caller-provided [SavedStateConfiguration].
 *
 * Prefer a serializers-module aware overload unless you need advanced serialization customization.
 */
@Suppress("UNCHECKED_CAST")
@Composable
fun rememberHelperBackStack(
    startRoute: NavScreen,
    configuration: SavedStateConfiguration
): NavBackStackState {
    val entries = rememberNavBackStack(configuration, startRoute)

    return remember(startRoute, entries) {
        NavBackStackState(
            startRoute,
            entries as NavBackStack<NavScreen>
        )
    }
}
