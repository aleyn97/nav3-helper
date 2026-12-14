package com.aleyn.navigation.core.route

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class RouteUrlTest {

    @Test
    fun plus_is_kept_literal_in_path_segments() {
        assertEquals("user/a+b", routeKey("user/a+b"))
    }

    @Test
    fun plus_is_decoded_as_space_in_query() {
        val parsed = parseRouteUrl("app://user?q=a+b")

        assertEquals("a b", parsed.queryParameters["q"])
    }

    @Test
    fun encoded_slash_stays_part_of_its_segment() {
        assertEquals("app://user/a%2Fb", routeKey("app://user/a%2Fb"))
        assertNotEquals(routeKey("app://user/a/b"), routeKey("app://user/a%2Fb"))
    }

    @Test
    fun unicode_path_segments_are_decoded() {
        assertEquals("app://user/详情", routeKey("app://user/%E8%AF%A6%E6%83%85"))
    }

    @Test
    fun invalid_escape_is_kept_literal_and_decoding_continues() {
        assertEquals("app://user/a b%ZZc", routeKey("app://user/a%20b%ZZc"))
    }

    @Test
    fun route_key_ignores_query_and_fragment() {
        assertEquals(
            routeKey("app://user/detail"),
            routeKey("app://user/detail?id=1#section")
        )
    }

    @Test
    fun query_parameters_are_decoded_once() {
        val parsed = parseRouteUrl("app://user?name=Aleyn%20Developer&tag=a%26b")

        assertEquals("Aleyn Developer", parsed.queryParameters["name"])
        assertEquals("a&b", parsed.queryParameters["tag"])
    }
}
