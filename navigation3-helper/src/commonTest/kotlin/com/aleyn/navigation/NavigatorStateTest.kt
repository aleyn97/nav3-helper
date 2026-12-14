package com.aleyn.navigation

import androidx.navigation3.runtime.NavBackStack
import com.aleyn.navigation.core.route.NavScreen
import com.aleyn.navigation.core.navigator.NavBackStackState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NavigatorStateTest {

    @Test
    fun navigator_instances_keep_separate_back_stacks() {
        val first = navigatorState()
        val second = navigatorState()

        first.navigate(TestDetail("first"))
        second.navigate(TestDetail("second"))

        assertEquals(listOf(TestRoot, TestDetail("first")), first.screens)
        assertEquals(listOf(TestRoot, TestDetail("second")), second.screens)
    }

    @Test
    fun go_back_to_target_removes_entries_above_target() {
        val navigator = navigatorState()
        val detail = TestDetail("detail")
        val result = TestDetail("result")

        navigator.navigate(detail)
        navigator.navigate(result)
        navigator.goBack(detail)

        assertEquals(listOf(TestRoot, detail), navigator.screens)
    }

    @Test
    fun inclusive_go_back_removes_target_too() {
        val navigator = navigatorState()
        val detail = TestDetail("detail")

        navigator.navigate(detail)
        navigator.goBack(detail, inclusive = true)

        assertEquals(listOf(TestRoot), navigator.screens)
    }

    @Test
    fun replace_updates_top_of_back_stack() {
        val navigator = navigatorState()

        navigator.navigate(TestDetail("detail"))
        navigator.replace(TestDetail("replacement"))

        assertEquals(listOf(TestRoot, TestDetail("replacement")), navigator.screens)
    }

    @Test
    fun remove_deletes_matching_entry_without_touching_others() {
        val navigator = navigatorState()
        val detail = TestDetail("detail")
        val another = TestDetail("another")

        navigator.navigate(detail)
        navigator.navigate(another)
        navigator.remove(detail)

        assertEquals(listOf(TestRoot, another), navigator.screens)
    }

    @Test
    fun go_back_does_not_remove_root_entry() {
        val navigator = navigatorState()

        navigator.goBack()

        assertEquals(listOf(TestRoot), navigator.screens)
    }

    @Test
    fun remove_does_not_clear_last_root_entry() {
        val navigator = navigatorState()

        navigator.remove(TestRoot)

        assertEquals(listOf(TestRoot), navigator.screens)
    }

    @Test
    fun reset_to_start_restores_root_only() {
        val navigator = navigatorState()

        navigator.navigate(TestDetail("detail"))
        navigator.navigate(TestDetail("another"))
        navigator.resetToStart()

        assertEquals(listOf(TestRoot), navigator.screens)
        assertEquals(TestRoot, navigator.current)
    }

    @Test
    fun query_properties_expose_root_previous_and_membership() {
        val navigator = navigatorState()
        val detail = TestDetail("detail")

        navigator.navigate(detail)

        assertEquals(detail, navigator.current)
        assertEquals(TestRoot, navigator.previous)
        assertTrue(detail in navigator)
        assertEquals(1, navigator.indexOf(detail))
    }

    @Test
    fun can_go_back_is_false_until_something_is_pushed() {
        val navigator = navigatorState()
        assertFalse(navigator.canGoBack)

        navigator.navigate(TestDetail("detail"))

        assertTrue(navigator.canGoBack)
    }

    @Test
    fun go_back_to_duplicated_destination_uses_the_latest_entry() {
        val navigator = navigatorState()
        val duplicated = TestDetail("duplicated")
        val other = TestDetail("other")

        navigator.navigate(duplicated)
        navigator.navigate(other)
        navigator.navigate(duplicated)
        navigator.navigate(TestDetail("top"))
        navigator.goBack(duplicated)

        assertEquals(listOf(TestRoot, duplicated, other, duplicated), navigator.screens)
    }

    @Test
    fun remove_deletes_the_latest_matching_entry() {
        val navigator = navigatorState()
        val duplicated = TestDetail("duplicated")
        val other = TestDetail("other")

        navigator.navigate(duplicated)
        navigator.navigate(other)
        navigator.navigate(duplicated)
        navigator.remove(duplicated)

        assertEquals(listOf(TestRoot, duplicated, other), navigator.screens)
    }

    @Test
    fun remove_never_deletes_the_start_destination() {
        val navigator = navigatorState()
        navigator.navigate(TestDetail("detail"))

        navigator.remove(TestRoot)

        assertEquals(listOf(TestRoot, TestDetail("detail")), navigator.screens)
    }

    @Test
    fun result_is_consumed_once() {
        val navigator = navigatorState()
        navigator.setResult("key", "value")

        assertEquals("value", navigator.consumeResult("key"))
        assertFalse(navigator.hasResult("key"))
    }

    @Test
    fun multiple_results_for_same_key_are_consumed_in_order() {
        val navigator = navigatorState()
        navigator.setResult("key", "first")
        navigator.setResult("key", "second")

        assertEquals(2, navigator.pendingResultCount("key"))
        assertEquals("first", navigator.peekResult("key"))
        assertEquals("first", navigator.consumeResult("key"))
        assertEquals(1, navigator.pendingResultCount("key"))
        assertEquals("second", navigator.consumeResult("key"))
        assertFalse(navigator.hasResult("key"))
        assertEquals(0, navigator.pendingResultCount("key"))
    }

    @Test
    fun result_survives_the_pop_it_was_created_for() {
        val navigator = navigatorState()
        navigator.navigate(TestDetail("detail"))
        navigator.setResult("key", "value")

        navigator.goBack()

        assertEquals("value", navigator.consumeResult("key"))
    }

    @Test
    fun result_is_dropped_when_its_target_page_leaves_the_stack() {
        val navigator = navigatorState()
        val target = TestDetail("target")
        navigator.navigate(target)
        navigator.navigate(TestDetail("child"))
        navigator.setResult("key", "value")

        navigator.remove(target)

        assertFalse(navigator.hasResult("key"))
        assertNull(navigator.consumeResult("key"))
    }

    @Test
    fun reset_to_start_drops_results_owned_by_removed_pages() {
        val navigator = navigatorState()
        navigator.navigate(TestDetail("target"))
        navigator.navigate(TestDetail("child"))
        navigator.setResult("key", "value")

        navigator.resetToStart()

        assertFalse(navigator.hasResult("key"))
    }

    @Test
    fun null_result_is_removed_when_consumed() {
        val navigator = navigatorState()
        navigator.setResult("key", null)

        assertTrue(navigator.hasResult("key"))
        assertNull(navigator.consumeResult("key"))
        assertFalse(navigator.hasResult("key"))
    }
}

@kotlinx.serialization.Serializable
private data object TestRoot : NavScreen

@kotlinx.serialization.Serializable
private data class TestDetail(val value: String) : NavScreen

private fun navigatorState() = NavBackStackState(TestRoot, NavBackStack(TestRoot))
