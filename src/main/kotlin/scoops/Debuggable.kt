package scoops

import java.io.File

/** Where the module's Gradle file turns `debuggable` on for the build type. */
data class DebuggableSetting(val file: File, val line: Int, val buildType: String) {
    fun message(): String = "${file.name} line $line makes the $buildType build debuggable"
}

/** Shown with a debuggable build, before and after. */
const val DEBUGGABLE_HINT = "A debuggable build should not be released, and Google Play rejects it."

private val BUILD_TYPES = Regex("""\bbuildTypes\s*\{""")
private val DEBUGGABLE_TRUE = Regex("""\b(?:isDebuggable|debuggable)\s*(?:=\s*|\(\s*|\s+)true\b""")
private val DEBUGGABLE_ATTRIBUTE = Regex("""android:debuggable\s*=\s*"true"""")

/**
 * Reads the module's `build.gradle` or `build.gradle.kts` for `debuggable true`, `debuggable = true` or
 * `isDebuggable = true` in the configured build type's block (`release {`, `getByName("release") {`, ...)
 * inside `buildTypes { }`. Text only, so a value from a variable or a convention plugin is missed; the
 * merged manifest is checked after the build as well ([builtDebuggable]).
 */
fun debuggableInGradle(project: AndroidProject): DebuggableSetting? {
    val file = listOf("build.gradle", "build.gradle.kts").map { File(project.moduleDir, it) }.firstOrNull { it.isFile }
        ?: return null
    val text = stripGradleComments(runCatching { file.readText() }.getOrNull() ?: return null)
    val buildType = project.config.buildType
    val name = Regex.escape(buildType)
    val typeBlock = Regex("""(?<![\w.])(?:$name|(?:getByName|named|create|maybeCreate|register)\s*\(\s*["']$name["']\s*\))\s*\{""")
    for (types in BUILD_TYPES.findAll(text)) {
        val inTypes = blockContent(text, types.range.last) ?: continue
        for (type in typeBlock.findAll(text.substring(0, inTypes.last + 1), inTypes.first)) {
            val inType = blockContent(text, type.range.last) ?: continue
            val hit = DEBUGGABLE_TRUE.find(text.substring(0, inType.last + 1), inType.first) ?: continue
            return DebuggableSetting(file, text.substring(0, hit.range.first).count { it == '\n' } + 1, buildType)
        }
    }
    return null
}

/** Whether the flavor's merged manifest from the last build has `android:debuggable="true"`. */
fun builtDebuggable(project: AndroidProject, flavor: String): Boolean =
    mergedManifest(project, flavor)?.readText()?.let { DEBUGGABLE_ATTRIBUTE.containsMatchIn(it) } == true

/** The text between the `{` at [open] and its matching `}`, as indexes; null if it is never closed. */
private fun blockContent(text: String, open: Int): IntRange? {
    var depth = 0
    for (i in open until text.length) {
        when (text[i]) {
            '{' -> depth++
            '}' -> if (--depth == 0) return open + 1 until i
        }
    }
    return null
}

/** Removes `//` and `/* */` comments outside of string literals, keeping line breaks so line numbers stay. */
internal fun stripGradleComments(s: String): String {
    val out = StringBuilder(s.length)
    var quote: Char? = null
    var i = 0
    while (i < s.length) {
        val c = s[i]
        when {
            quote != null -> {
                out.append(c)
                if (c == '\\' && i + 1 < s.length) out.append(s[++i])
                else if (c == quote || c == '\n') quote = null
            }
            c == '"' || c == '\'' -> { quote = c; out.append(c) }
            s.startsWith("//", i) -> { while (i < s.length && s[i] != '\n') i++; continue }
            s.startsWith("/*", i) -> {
                val end = s.indexOf("*/", i + 2).let { if (it < 0) s.length else it + 2 }
                repeat(s.substring(i, end).count { it == '\n' }) { out.append('\n') }
                i = end
                continue
            }
            else -> out.append(c)
        }
        i++
    }
    return out.toString()
}
