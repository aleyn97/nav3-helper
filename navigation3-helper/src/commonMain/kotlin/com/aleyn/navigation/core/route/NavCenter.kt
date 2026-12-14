package com.aleyn.navigation.core.route

import com.aleyn.navigation.core.intercept.NavUrlInterceptor
import com.aleyn.navigation.core.navigator.NavBackStackController
import com.aleyn.navigation.core.util.duplicateRouteDetails

/**
 *  @author : Aleyn
 *  @date : 2026/2/25 16:36
 *
 * Global navigation entry.
 *
 * This object does not own navigation state. It holds global registries and interceptors, then
 * forwards destinations to the currently active host.
 *
 * Hosts are stacked: the most recently attached host wins, so a nested `NavDisplay` (dialog,
 * bottom sheet, secondary pane, desktop window) receives navigation while it is on screen, and
 * detaching it hands control back to the previous host.
 *
 * URL navigation requested before a host is available is queued and replayed once both a host and
 * the registry that owns the route are available. That is what makes deep links dispatched from
 * `Application.onCreate` (or from a cold-start intent) work regardless of whether the host or the
 * registries are created first.
 *
 * All methods are expected to be called from the main thread.
 */
object NavCenter {

    private val hosts = mutableListOf<NavBackStackController>()
    private val pendingUrls = mutableListOf<String>()

    private val _registries = linkedSetOf<NavRegistry>()
    private val routeRegistryIndex = linkedMapOf<String, NavRegistry>()

    /**
     * The registered registries.
     *
     * Reading this never triggers recomposition, so register every registry before the first
     * composition when you rely on `NavDisplayHelper`'s default registry set.
     */
    val registries: Set<NavRegistry> = _registries

    private val interceptors = mutableListOf<NavUrlInterceptor>()

    /**
     * The host that receives navigation right now, i.e. the most recently attached one.
     **/
    val activeHost: NavBackStackController? get() = hosts.lastOrNull()

    val hasHost: Boolean get() = hosts.isNotEmpty()

    /**
     * True while URL navigations are waiting for a host or for [setRegistries].
     **/
    val hasPendingNavigation: Boolean get() = pendingUrls.isNotEmpty()

    /**
     * Upper bound for queued cold-start URLs; the oldest one is dropped first.
     **/
    private const val MAX_PENDING_URLS = 16

    internal fun attachHost(host: NavBackStackController) {
        // Keep a single entry per host and give the re-attached host the highest priority.
        hosts.remove(host)
        hosts.add(host)
        dispatchPendingNavigation()
    }

    internal fun detachHost(host: NavBackStackController) {
        hosts.remove(host)
        // A nested host may have been covering another one: let it receive queued navigation.
        dispatchPendingNavigation()
    }

    /**
     * Replaces the registered registries.
     *
     * Call this once during application startup, before the first composition. Registries are read
     * while the entry provider is built, so changing them after a host has been attached would
     * silently leave that host with a stale screen set.
     *
     * @throws IllegalStateException when a host is already attached and the registries would
     * change. Use [addRegistries] during startup to compose several modules' registries.
     */
    fun setRegistries(registries: Set<NavRegistry>) {
        applyRegistries(registries, replace = true)
    }

    /**
     * Adds registries to the current set, keeping the ones registered before.
     *
     * Useful when several feature modules each expose their own `NavRegistry`. Same rules as
     * [setRegistries]: call it before the first composition.
     */
    fun addRegistries(registries: Set<NavRegistry>) {
        applyRegistries(registries, replace = false)
    }

    private fun applyRegistries(registries: Set<NavRegistry>, replace: Boolean) {
        val merged = if (replace) registries else _registries + registries

        val duplicatedRoutes = duplicateRouteDetails(merged)
        require(duplicatedRoutes.isEmpty()) {
            buildString {
                append("Duplicate navigation routes found:")
                duplicatedRoutes.forEach { (route, registryNames) ->
                    append("\n- ")
                    append(route)
                    append(" in ")
                    append(registryNames.joinToString())
                }
            }
        }

        check(hosts.isEmpty() || merged == _registries) {
            "NavCenter registries changed after a navigation host was attached. " +
                    "The entry provider is built from the registry set while the host composes, " +
                    "so a late change would leave the visible screens stale. " +
                    "Register every registry in Application.onCreate (before the first composition), " +
                    "or call NavCenter.clearRegistries() first if this is intentional (tests only)."
        }

        _registries.clear()
        _registries.addAll(merged)
        routeRegistryIndex.clear()
        merged.forEach { registry ->
            registry.routes.forEach { route ->
                routeRegistryIndex[routeKey(route)] = registry
            }
        }
        dispatchPendingNavigation()
    }

    fun clearRegistries() {
        _registries.clear()
        routeRegistryIndex.clear()
    }

    fun setInterceptors(interceptors: List<NavUrlInterceptor>) {
        this.interceptors.clear()
        this.interceptors.addAll(interceptors)
    }

    fun addInterceptor(interceptor: NavUrlInterceptor) {
        interceptors += interceptor
    }

    fun clearInterceptors() {
        interceptors.clear()
    }

    /** Drops every queued URL navigation. Useful for tests and for "cancel pending deep link". */
    fun clearPendingNavigation() {
        pendingUrls.clear()
    }

    fun resolve(url: String): NavScreen? {
        val finalUrl = interceptedUrl(url) ?: return null
        return resolveIntercepted(finalUrl)
    }

    /** Resolves a URL that has already passed through [interceptors]. */
    private fun resolveIntercepted(url: String): NavScreen? {
        val parsedRouteUrl = parseRouteUrl(url)
        val registry = routeRegistryIndex[parsedRouteUrl.routeKey] ?: return null
        return registry.resolve(parsedRouteUrl)
    }

    /**
     * Navigates to [url].
     *
     * Returns `true` when the navigation was dispatched immediately, or queued because no host or
     * no registry was available yet. Returns `false` when the URL is blank, was cancelled by an
     * interceptor, or cannot be resolved while the registries are already loaded (unknown route or
     * missing required argument), since retrying later would fail the same way.
     */
    fun navigate(url: String): Boolean {
        if (url.isBlank()) return false

        // Intercept exactly once. The queued value is replayed later, and running the chain again
        // would execute non-idempotent interceptors (one-time tokens, login redirects) twice.
        val intercepted = interceptedUrl(url) ?: return false

        val screen = resolveIntercepted(intercepted)
        if (screen != null) {
            val host = activeHost
            if (host != null) {
                host.navigate(screen)
                return true
            }
        } else if (routeRegistryIndex.isNotEmpty()) {
            return false
        }

        return enqueueUrl(intercepted)
    }

    /**
     * Navigates to [direction] on the active host.
     *
     * Returns `false` when no host is attached: a destination instance belongs to the current UI
     * and is never queued.
     */
    fun navigate(direction: NavScreen): Boolean {
        val host = activeHost ?: return false
        host.navigate(direction)
        return true
    }

    fun goBack(): Boolean {
        val host = activeHost ?: return false
        if (!host.canGoBack) return false
        host.goBack()
        return true
    }

    /**
     * Replaces the top entry of the active host.
     *
     * Always requires an attached host: a replace depends on the current stack, so there is
     * nothing sensible to queue when no host exists yet.
     */
    fun replace(direction: NavScreen): Boolean {
        val host = activeHost ?: return false
        host.replace(direction)
        return true
    }

    /**
     * Human readable snapshot of the global state, intended for logs and bug reports.
     */
    fun debugSnapshot(): String = buildString {
        append("NavCenter(")
        append("registries=")
        append(registries.map { it::class.simpleName ?: "UnknownRegistry" })
        append(", routes=")
        append(routeRegistryIndex.size)
        append(", interceptors=")
        append(interceptors.size)
        append(", hosts=")
        append(hosts.size)
        append(", activeEntries=")
        append(activeHost?.screens?.size ?: 0)
        append(", pendingUrls=")
        append(pendingUrls.size)
        append(')')
    }

    private fun enqueueUrl(url: String): Boolean {
        pendingUrls += url
        trimPendingUrls()
        return true
    }

    private fun trimPendingUrls() {
        while (pendingUrls.size > MAX_PENDING_URLS) {
            pendingUrls.removeAt(0)
        }
    }

    private fun dispatchPendingNavigation() {
        if (pendingUrls.isEmpty()) return
        if (hosts.isEmpty()) return

        // Snapshot + clear first: navigating may re-enter NavCenter.
        val queued = pendingUrls.toList()
        pendingUrls.clear()

        val unresolved = mutableListOf<String>()
        for ((index, url) in queued.withIndex()) {
            // Read the host on every iteration: navigating may attach a nested host that should
            // receive the remaining destinations instead of the one we started with.
            val host = activeHost
            if (host == null) {
                unresolved += queued.subList(index, queued.size)
                break
            }

            // Queued URLs already ran through the interceptors in [navigate]; do not run them again.
            val registriesLoaded = routeRegistryIndex.isNotEmpty()
            val screen = if (registriesLoaded) resolveIntercepted(url) else null
            when {
                screen != null -> host.navigate(screen)
                !registriesLoaded -> unresolved += url
                // Registries are loaded but the route no longer resolves: drop it, matching the
                // "unknown route returns false" behaviour of navigate().
            }
        }

        if (unresolved.isNotEmpty()) {
            // Keep unresolved URLs ahead of anything enqueued while dispatching.
            pendingUrls.addAll(0, unresolved)
            trimPendingUrls()
        }
    }

    private fun interceptedUrl(url: String): String? {
        var currentUrl: String? = url
        interceptors.toList().forEach { interceptor ->
            currentUrl = currentUrl?.let(interceptor::intercept) ?: return null
        }
        return currentUrl
    }
}
