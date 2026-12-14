package com.aleyn.navigation

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavBackStack
import com.aleyn.navigation.core.navigator.NavBackStackController
import com.aleyn.navigation.core.navigator.NavBackStackState
import com.aleyn.navigation.core.route.NavCenter
import com.aleyn.navigation.core.route.NavRegistry
import com.aleyn.navigation.core.route.NavScreen
import com.aleyn.navigation.core.route.ParsedRouteUrl
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NavCenterTest {

    @BeforeTest
    fun reset() {
        resetNavCenter()
    }

    @AfterTest
    fun tearDown() {
        resetNavCenter()
    }

    @Test
    fun navigate_is_queued_until_a_host_is_attached() {
        NavCenter.setRegistries(setOf(DetailRegistry))

        assertTrue(NavCenter.navigate("app://detail?value=queued"))
        assertTrue(NavCenter.hasPendingNavigation)

        val host = newHost()
        NavCenter.attachHost(host)
        try {
            assertEquals(listOf(CenterRoot, CenterDetail("queued")), host.screens)
            assertFalse(NavCenter.hasPendingNavigation)
        } finally {
            NavCenter.detachHost(host)
        }
    }

    @Test
    fun navigate_is_queued_until_registries_are_registered() {
        assertTrue(NavCenter.navigate("app://detail?value=late"))
        assertTrue(NavCenter.hasPendingNavigation)

        // Registries must be registered before a host composes: the entry provider is built from
        // the registry set, so a host attached earlier would keep an empty screen set.
        NavCenter.setRegistries(setOf(DetailRegistry))

        val host = newHost()
        assertEquals(listOf<NavScreen>(CenterRoot), host.screens)

        NavCenter.attachHost(host)
        try {
            assertEquals(listOf(CenterRoot, CenterDetail("late")), host.screens)
            assertFalse(NavCenter.hasPendingNavigation)
        } finally {
            NavCenter.detachHost(host)
        }
    }

    @Test
    fun registering_registries_after_a_host_attached_fails_fast() {
        val host = newHost()
        NavCenter.attachHost(host)
        try {
            assertFailsWith<IllegalStateException> {
                NavCenter.setRegistries(setOf(DetailRegistry))
            }
            assertTrue(NavCenter.registries.isEmpty())
        } finally {
            NavCenter.detachHost(host)
        }
    }

    @Test
    fun add_registries_merges_feature_modules() {
        NavCenter.addRegistries(setOf(DetailRegistry))
        NavCenter.addRegistries(setOf(OtherRegistry))

        assertTrue(NavCenter.registries.contains(DetailRegistry))
        assertTrue(NavCenter.registries.contains(OtherRegistry))
        assertEquals(NavCenter.resolve("app://other"), CenterDetail("other"))
    }

    @Test
    fun unknown_route_is_rejected_once_registries_are_loaded() {
        NavCenter.setRegistries(setOf(DetailRegistry))

        assertFalse(NavCenter.navigate("app://unknown"))
        assertFalse(NavCenter.hasPendingNavigation)
    }

    @Test
    fun screen_navigation_requires_an_attached_host() {
        assertFalse(NavCenter.navigate(CenterDetail("direct")))
        assertFalse(NavCenter.hasPendingNavigation)
    }

    @Test
    fun most_recent_host_wins_and_detach_restores_the_previous_one() {
        NavCenter.setRegistries(setOf(DetailRegistry))
        val parent = newHost()
        val nested = newHost()

        NavCenter.attachHost(parent)
        NavCenter.attachHost(nested)
        try {
            assertEquals(nested, NavCenter.activeHost)

            assertTrue(NavCenter.navigate("app://detail?value=nested"))
            assertEquals(CenterDetail("nested"), nested.current)
            assertEquals(CenterRoot, parent.current)

            NavCenter.detachHost(nested)
            assertEquals(parent, NavCenter.activeHost)

            assertTrue(NavCenter.navigate("app://detail?value=parent"))
            assertEquals(CenterDetail("parent"), parent.current)
        } finally {
            NavCenter.detachHost(nested)
            NavCenter.detachHost(parent)
        }
    }

    @Test
    fun interceptor_runs_once_for_a_queued_url() {
        var calls = 0
        NavCenter.addInterceptor { url ->
            calls++
            url
        }

        assertTrue(NavCenter.navigate("app://detail?value=queued"))
        assertEquals(1, calls)

        NavCenter.setRegistries(setOf(DetailRegistry))
        val host = newHost()
        NavCenter.attachHost(host)
        try {
            assertEquals(CenterDetail("queued"), host.current)
            assertEquals(1, calls)
        } finally {
            NavCenter.detachHost(host)
        }
    }

    @Test
    fun cancelled_url_is_neither_dispatched_nor_queued() {
        NavCenter.addInterceptor { null }

        assertFalse(NavCenter.navigate("app://detail?value=cancelled"))
        assertFalse(NavCenter.hasPendingNavigation)
    }

    @Test
    fun go_back_returns_false_at_the_start_destination() {
        val host = newHost()
        NavCenter.attachHost(host)
        try {
            assertFalse(NavCenter.goBack())
        } finally {
            NavCenter.detachHost(host)
        }
    }
}

private fun resetNavCenter() {
    NavCenter.clearInterceptors()
    NavCenter.clearPendingNavigation()
    NavCenter.clearRegistries()
}

private fun newHost(): NavBackStackController =
    NavBackStackState(CenterRoot, NavBackStack(CenterRoot))

private object OtherRegistry : NavRegistry {
    override val routes: Set<String> = setOf("app://other")

    override fun entryProvider(scope: EntryProviderScope<NavScreen>) = Unit

    override fun resolve(parsedRouteUrl: ParsedRouteUrl): NavScreen =
        CenterDetail(parsedRouteUrl.queryParameters["value"] ?: "other")
}

private object DetailRegistry : NavRegistry {
    override val routes: Set<String> = setOf("app://detail")

    override fun entryProvider(scope: EntryProviderScope<NavScreen>) = Unit

    override fun resolve(parsedRouteUrl: ParsedRouteUrl): NavScreen? {
        val value = parsedRouteUrl.queryParameters["value"] ?: return null
        return CenterDetail(value)
    }
}

@kotlinx.serialization.Serializable
private data object CenterRoot : NavScreen

@kotlinx.serialization.Serializable
private data class CenterDetail(val value: String) : NavScreen
