package com.aleyn.nav.compiler.util

import com.google.devtools.ksp.KspExperimental
import com.google.devtools.ksp.containingFile
import com.google.devtools.ksp.isInternal
import com.google.devtools.ksp.isPublic
import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.symbol.FileLocation
import com.google.devtools.ksp.symbol.KSValueParameter
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader


/**
 * @author : Aleyn
 * @date : 2025/12/2 09:42
 * @desc : 默认参数读取
 *
 * 由于 KSP 一直没有提供获取默认值的方法,官方给出的原因是获取默认值性能开销太大了。参考了 compose-destinations 库的获取方法，从源文件中读取。
 * 虽然这种方式也不太好，但是是目前能找到的相对可靠的方式
 *
 * Reference : https://github.com/raamcosta/compose-destinations
 * File : https://github.com/raamcosta/compose-destinations/blob/main/compose-destinations-ksp/src/main/kotlin/com/ramcosta/composedestinations/ksp/commons/DefaultParameterValueReader.kt
 */

internal object DefaultParameterValueReader {

    fun readDefaultValue(
        resolver: (pckg: String, name: String) -> ResolvedSymbol?,
        srcCodeLines: List<String>,
        packageName: String,
        imports: List<String>,
        argName: String,
        argType: String,
    ): DefaultValue {
        var auxText = srcCodeLines
            .map { it.removeLineComments() }
            .joinToString("") { it.trim() }
            .removeMultilineComments()

        val anchors = arrayOf(argName, ":", argType, "=")

        var index: Int

        anchors.forEach {
            index = auxText.indexOf(it)
            auxText = auxText.removeRange(0, index)
        }
        auxText = auxText.removeRange(0, 1)

        index = auxText.indexOfFirst { it != ' ' }
        auxText = auxText.removeRange(0, index)

        return if (auxText.startsWith("\"")) {
            if (auxText.contains("\"\"\"")) {
                DefaultValue.Error(
                    IllegalDestinationsSetup("Multiline string literals are not supported as navigation argument defaults (near: '$auxText'")
                )
            } else {
                DefaultValue.Available(stringLiteralValue(auxText))
            }
        } else {
            importedDefaultValue(resolver, auxText, packageName, imports)
        }
    }

    private fun String.removeMultilineComments(): String {
        val idxOfMultiLineComment = this.indexOf("/*")
        return if (idxOfMultiLineComment != -1 && !this.isInsideString(idxOfMultiLineComment)) {
            this.removeFromTo("/*", "*/")
        } else {
            this
        }
    }

    private fun String.removeLineComments(): String {
        val idxOfLineComment = this.indexOf("//")
        return if (idxOfLineComment != -1 && !this.isInsideString(idxOfLineComment)) {
            this.replaceAfter("//", "")
                .removeSuffix("//")
        } else {
            this
        }
    }

    private fun stringLiteralValue(auxText: String): String {
        var finalText = auxText
        val splits = finalText.split("\"")
        finalText = splits[1]

        var i = 2
        while (finalText.endsWith('\\')) {
            finalText += "\"${splits[i]}"
            i++
        }

        return "\"$finalText\""
    }

    private fun importedDefaultValue(
        resolver: (pckg: String, name: String) -> ResolvedSymbol?,
        auxText: String,
        packageName: String,
        imports: List<String>
    ): DefaultValue {

        var result = auxText
        val indexOfFinalClosingParenthesis = result.indexOfFinalClosingParenthesis()
        if (indexOfFinalClosingParenthesis != null) {
            result = result.removeRange(indexOfFinalClosingParenthesis, result.length)
        }

        // ':' means its another parameter (I think.. I don't know what other meaning a ':' would have here..)
        val indexOfNextParam = result.indexOfFirst { it == ':' }.takeIf { it != -1 }

        if (result.firstParenthesisIsOpening() && // if first parenthesis is "(" then it is not closing list of function params
            result.contains("(") && // we have a "(" and it's before a ")"
            result.indexOf('(') < (indexOfNextParam
                ?: result.lastIndex) // "(" is before next param if it exists
        ) {
            if (indexOfNextParam != null) {
                result = result.removeRange(indexOfNextParam, result.length)
            }

            val commaIndex = result.indexOfLast { it == ',' }
            if (commaIndex != -1) {
                result = result.removeRange(commaIndex, result.length)
            }
        } else {
            val index = result.indexOfFirst { it == ' ' || it == ',' || it == ')' }
            if (index != -1)
                result = result.removeRange(index, result.length)
        }

        if (result == "true"
            || result == "false"
            || result == "null"
            || result.first().isDigit()
        ) {
            return DefaultValue.Available(result)
        }

        val importableAux = result.removeFromTo("(", ")")

        if (result.length - importableAux.length > 2) {
            //we detected a function call with args, we can't resolve this
            return DefaultValue.Error(
                IllegalDestinationsSetup(
                    "Navigation arguments using function calls with parameters as their default value " +
                            "are not currently supported (near: '$auxText')"
                )
            )
        }

        val importable = importableAux.split(".")[0]
        val defValueImports = imports.filter { it.endsWith(".$importable") }

        if (defValueImports.isNotEmpty()) {
            return DefaultValue.Available(result, defValueImports)
        }

        if (resolver.invoke(packageName, importable).existsAndIsAccessible()) {
            return DefaultValue.Available(result, listOf("${packageName}.$importable"))
        }

        val wholePackageImports = imports
            .filter { it.endsWith(".*") }

        val validImports = wholePackageImports
            .filter { resolver.invoke(it.removeSuffix(".*"), importable).existsAndIsAccessible() }

        if (validImports.size == 1) {
            return DefaultValue.Available(result, listOf(validImports[0]))
        }

        if (result.startsWith("arrayListOf(") //std kotlin lib
            || result.startsWith("arrayOf(") //std kotlin lib
        ) {
            return DefaultValue.Available(result)
        }

        if (resolver.invoke(packageName, importable).existsAndIsPrivate()) {
            return DefaultValue.Error(IllegalDestinationsSetup("Navigation arguments with default values which uses a private declaration are not currently supported (near: '$auxText')"))
        }

        return DefaultValue.Available(result, wholePackageImports)
    }
}

private fun String.isInsideString(idxToCheck: Int): Boolean {
    var isInsideString = false

    for (i in indices) {
        when (this[i]) {
            '"' -> isInsideString = !isInsideString
            else -> {
                if (i == idxToCheck) {
                    return isInsideString
                }
            }
        }
    }

    return isInsideString
}

private fun String.firstParenthesisIsOpening(): Boolean {
    val indexOfFirstOpening = this.indexOfFirst { it == '(' }
    val indexOfFirstClosing = this.indexOfFirst { it == ')' }

    return indexOfFirstClosing >= indexOfFirstOpening
}

private fun String.indexOfFinalClosingParenthesis(): Int? {
    var closingsExpected = 0

    for (i in this.indices) {
        when (this[i]) {
            '(' -> closingsExpected++

            ')' -> if (closingsExpected > 0) {
                closingsExpected--
            } else {
                return i
            }
        }
    }

    return null
}

@OptIn(KspExperimental::class)
internal class DefaultValueProvider(private val resolver: Resolver) {

    private val sources = mutableMapOf<String, Pair<List<String>, List<String>>>()
    private val values = mutableMapOf<String, DefaultValue>()

    /**
     * Reads (and caches) the default value of [parameter].
     *
     * The same parameter is requested twice per compilation - once for the generated destination
     * class and once for the route resolver - so the file content and the parsed value are cached
     * for the lifetime of this provider.
     */
    fun defaultValueOf(parameter: KSValueParameter): DefaultValue {
        if (!parameter.hasDefault) return DefaultValue.NonExistent

        val fileLocation = parameter.location as? FileLocation
            ?: return DefaultValue.Error(
                IllegalDestinationsSetup(
                    "Cannot detect the default value of navigation argument " +
                            "'${parameter.name?.asString()}' because its source is not available. " +
                            "Parameters declared in another module with default values are not " +
                            "supported."
                )
            )

        val parameterName = parameter.name?.asString().orEmpty()
        val cacheKey = "${fileLocation.filePath}:${fileLocation.lineNumber}:$parameterName"
        values[cacheKey]?.let { return it }

        val value = runCatching {
            val (lines, imports) = sourceOf(fileLocation.filePath)
            DefaultParameterValueReader.readDefaultValue(
                resolver = ::resolveSymbol,
                srcCodeLines = lines
                    .drop(fileLocation.lineNumber - 1)
                    .take(DEFAULT_VALUE_WINDOW_LINES),
                packageName = parameter.containingFile?.packageName?.asString().orEmpty(),
                imports = imports,
                argName = parameterName,
                argType = parameter.type.resolve().declaration.simpleName.asString()
            )
        }.getOrElse { throwable ->
            DefaultValue.Error(
                IllegalDestinationsSetup(
                    "Failed to read the default value of '$parameterName': " +
                            (throwable.message ?: throwable::class.simpleName.orEmpty()),
                    throwable
                )
            )
        }

        values[cacheKey] = value
        return value
    }

    private fun sourceOf(filePath: String): Pair<List<String>, List<String>> =
        sources.getOrPut(filePath) {
            // Read the file once per compilation, each parameter slices its own window.
            File(filePath).readLinesAndImports(1, Int.MAX_VALUE)
        }

    private fun resolveSymbol(packageName: String, name: String): ResolvedSymbol? =
        runCatching {
            resolver.getDeclarationsFromPackage(packageName)
                .firstOrNull { it.simpleName.asString().contains(name) }
                ?.let { ResolvedSymbol(it.isPublic() || it.isInternal()) }
        }.getOrNull()
}

private const val DEFAULT_VALUE_WINDOW_LINES = 10

internal class ResolvedSymbol(val isAccessible: Boolean)

private fun ResolvedSymbol?.existsAndIsAccessible() = this != null && this.isAccessible
private fun ResolvedSymbol?.existsAndIsPrivate() = this != null && !this.isAccessible


internal fun String.removeFromTo(from: String, to: String): String {
    val startIndex = indexOf(from)
    val endIndex = indexOf(to) + to.length

    return kotlin.runCatching { removeRange(startIndex, endIndex) }.getOrNull() ?: this
}

internal fun File.readLinesAndImports(
    startLineNumber: Int,
    endLineNumber: Int
): Pair<List<String>, List<String>> {
    val bufferedReader = BufferedReader(InputStreamReader(FileInputStream(this), Charsets.UTF_8))
    return bufferedReader
        .useLines { lines: Sequence<String> ->
            val linesList = lines
                .take(endLineNumber)
                .toList()

            val linesRes = linesList.takeLast(linesList.size - (startLineNumber - 1))
            val imports = linesList.filter { it.startsWith("import") }
                .map { it.removePrefix("import ") }

            linesRes to imports
        }
}


internal sealed interface DefaultValue {

    data class Error(val throwable: Throwable) : DefaultValue

    data object NonExistent : DefaultValue

    data class Available(
        val code: String,
        val imports: List<String> = emptyList()
    ) : DefaultValue
}

internal class IllegalDestinationsSetup(message: String, cause: Throwable? = null) :
    RuntimeException(message, cause)