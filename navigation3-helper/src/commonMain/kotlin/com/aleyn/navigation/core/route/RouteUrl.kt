package com.aleyn.navigation.core.route

import kotlinx.serialization.json.Json

/**
 *  @author : Aleyn
 *  @date : 2026/3/2 15:48
 */

/**
 * Parsed route data reused across the resolve pipeline so the same route string does not need to
 * be normalized and split multiple times during a single navigation.
 */
data class ParsedRouteUrl(
    val rawUrl: String,
    val routeKey: String,
    val queryParameters: Map<String, String?>
)

val NavRouteJson: Json = Json {
    ignoreUnknownKeys = true
}

private data class ParsedRoute(
    val scheme: String?,
    val authority: String?,
    val pathSegments: List<String>,
    val queryParameters: Map<String, String?>
)

/**
 * Parses a runtime route string into a normalized key plus decoded query parameters.
 *
 * The query string is not part of [ParsedRouteUrl.routeKey], so `user/detail?id=1` and
 * `user/detail?id=2` resolve to the same page identity.
 *
 * Normalization rules:
 *
 * - query parameters and fragments do not participate in the route key
 * - empty path segments are ignored, so trailing slashes do not change the key
 * - scheme and authority are normalized to lowercase
 * - when the same query key appears multiple times, the last value wins
 */
fun parseRouteUrl(route: String): ParsedRouteUrl {
    val parsedRoute = parseRoute(route)
    return ParsedRouteUrl(
        rawUrl = route,
        routeKey = buildRouteKey(parsedRoute),
        queryParameters = parsedRoute.queryParameters
    )
}

fun routeKey(route: String): String {
    return parseRouteUrl(route).routeKey
}

fun encodeRouteQueryValue(value: String): String {
    if (value.isEmpty()) return value

    val out = StringBuilder(value.length * 2)
    value.encodeToByteArray().forEach { byte ->
        val code = byte.toInt() and 0xFF
        val char = code.toChar()
        if (char.isRouteQueryUnreserved()) {
            out.append(char)
        } else {
            out.append('%')
            out.append(HEX_DIGITS[code ushr 4])
            out.append(HEX_DIGITS[code and 0x0F])
        }
    }
    return out.toString()
}

inline fun <reified T> serializeRouteQueryValue(
    value: T,
    json: Json = NavRouteJson
): String {
    return encodeRouteQueryValue(json.encodeToString(value))
}

inline fun <reified T> deserializeRouteQueryValue(
    value: String?,
    json: Json = NavRouteJson
): T? {
    val source = value ?: return null
    return runCatching {
        json.decodeFromString<T>(source)
    }.getOrNull()
}

private fun parseRoute(route: String): ParsedRoute {
    val normalized = route.substringBefore('#')
    val queryIndex = normalized.indexOf('?')
    val basePart = if (queryIndex >= 0) normalized.substring(0, queryIndex) else normalized
    val queryPart = if (queryIndex >= 0) normalized.substring(queryIndex + 1) else ""

    val schemeIndex = basePart.indexOf("://")
    val scheme = if (schemeIndex >= 0) basePart.substring(0, schemeIndex) else null
    val remainder = if (schemeIndex >= 0) basePart.substring(schemeIndex + 3) else basePart
    val authority = if (schemeIndex >= 0) remainder.substringBefore('/') else null
    val rawPath = if (schemeIndex >= 0) remainder.substringAfter('/', "") else remainder
    val pathSegments = rawPath
        .split('/')
        .filter { it.isNotEmpty() }
        .map { decodeComponent(it, plusAsSpace = false, decodeSlash = false) }

    return ParsedRoute(
        scheme = scheme,
        authority = authority,
        pathSegments = pathSegments,
        queryParameters = parseQueryParameters(queryPart)
    )
}

private fun buildRouteKey(parsedRoute: ParsedRoute): String {
    return buildString {
        if (parsedRoute.scheme != null) {
            append(parsedRoute.scheme.lowercase())
            append("://")
            parsedRoute.authority?.lowercase()?.let(::append)
            if (parsedRoute.pathSegments.isNotEmpty()) {
                append('/')
            }
        }
        append(parsedRoute.pathSegments.joinToString("/"))
    }
}

private fun parseQueryParameters(query: String): Map<String, String?> {
    if (query.isBlank()) return emptyMap()

    return buildMap {
        query.split('&')
            .filter { it.isNotBlank() }
            .forEach { entry ->
                val equalsIndex = entry.indexOf('=')
                val rawKey = if (equalsIndex >= 0) entry.substring(0, equalsIndex) else entry
                val rawValue = if (equalsIndex >= 0) entry.substring(equalsIndex + 1) else null
                put(
                    decodeComponent(rawKey, plusAsSpace = true, decodeSlash = true),
                    rawValue?.let { decodeComponent(it, plusAsSpace = true, decodeSlash = true) }
                )
            }
    }
}

private fun decodeComponent(
    value: String,
    plusAsSpace: Boolean,
    decodeSlash: Boolean
): String {
    if ('%' !in value && (!plusAsSpace || '+' !in value)) return value

    val out = StringBuilder(value.length)
    val bytes = mutableListOf<Byte>()

    fun flushBytes() {
        if (bytes.isEmpty()) return
        out.append(bytes.toByteArray().decodeToString())
        bytes.clear()
    }

    var index = 0
    while (index < value.length) {
        when (val ch = value[index]) {
            '%' -> {
                val code = value.substringOrNull(index + 1, index + 3)?.toIntOrNull(16)
                if (code == null) {
                    // Invalid escape: keep the percent sign as a literal and keep decoding.
                    flushBytes()
                    out.append(ch)
                    index++
                    continue
                }
                if (!decodeSlash && (code == '/'.code || code == '\\'.code)) {
                    // Keep %2F encoded: decoding it would make `a%2Fb` and `a/b` share a route key.
                    flushBytes()
                    out.append(value, index, index + 3)
                    index += 3
                    continue
                }
                bytes += code.toByte()
                index += 3
            }

            '+' -> {
                flushBytes()
                out.append(if (plusAsSpace) ' ' else '+')
                index++
            }

            else -> {
                flushBytes()
                out.append(ch)
                index++
            }
        }
    }
    flushBytes()
    return out.toString()
}

private fun String.substringOrNull(start: Int, end: Int): String? =
    if (start >= 0 && start < end && end <= length) substring(start, end) else null

private fun Char.isRouteQueryUnreserved(): Boolean {
    return this in 'a'..'z'
            || this in 'A'..'Z'
            || this in '0'..'9'
            || this == '-'
            || this == '.'
            || this == '_'
            || this == '~'
}

private const val HEX_DIGITS = "0123456789ABCDEF"
