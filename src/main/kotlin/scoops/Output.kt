package scoops

import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

const val DEFAULT_OUTPUT_DIR = "build/queued-releases"
const val OUTPUT_PLACEHOLDERS = "{project} {date} {time} {buildType} {flavor} {versionName} {versionCode}"
const val UNKNOWN_VERSION = "unknown-version"

private val VERSION_PLACEHOLDERS = listOf("{versionName}", "{versionCode}")
private val DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd")
private val TIME = DateTimeFormatter.ofPattern("HHmmss")

/** `~`, `~/...` and `~\...` become [home]; relative paths resolve from [base]; the result is normalized. */
fun resolveUserPath(path: String, base: File, home: File = userHome()): File {
    val p = path.trim()
    val file = when {
        p == "~" -> home
        p.startsWith("~/") || p.startsWith("~\\") -> File(home, p.substring(2))
        else -> File(p).let { if (it.isAbsolute) it else File(base, p) }
    }
    return file.toPath().normalize().toFile()
}

/** First non-blank candidate, else the built-in default. */
fun pickOutputTemplate(vararg candidates: String?): String =
    candidates.firstOrNull { !it.isNullOrBlank() }?.trim() ?: DEFAULT_OUTPUT_DIR

/** Characters Windows does not allow in folder names. */
fun safeFolderPart(value: String): String = value.replace(Regex("""[<>:"/\\|?*\x00-\x1F]"""), "_")

fun hasVersionPlaceholder(template: String) = VERSION_PLACEHOLDERS.any { it in template }

private fun substitute(
    template: String,
    projectRoot: File,
    buildType: String,
    flavor: String,
    now: LocalDateTime,
    version: FlavorVersion?,
    keepVersion: Boolean,
): String {
    var s = template
        .replace("{project}", safeFolderPart(projectRoot.name))
        .replace("{date}", now.format(DATE))
        .replace("{time}", now.format(TIME))
        .replace("{buildType}", safeFolderPart(buildType))
        .replace("{flavor}", safeFolderPart(flavor))
    if (!keepVersion) {
        s = s.replace("{versionName}", safeFolderPart(version?.versionName ?: UNKNOWN_VERSION))
            .replace("{versionCode}", safeFolderPart(version?.versionCode ?: UNKNOWN_VERSION))
    }
    return s
}

/**
 * The folder a flavor's files go to. Relative templates resolve from the project root. A `/<flavor>`
 * subfolder is appended unless the template contains `{flavor}`. With [keepVersionPlaceholders] the
 * version placeholders stay as written (used before the build, when the version is not known).
 */
fun resolveOutputDir(
    template: String,
    projectRoot: File,
    buildType: String,
    flavor: String,
    now: LocalDateTime,
    home: File = userHome(),
    version: FlavorVersion? = null,
    keepVersionPlaceholders: Boolean = false,
): File {
    val s = substitute(template, projectRoot, buildType, flavor, now, version, keepVersionPlaceholders)
    val dir = resolveUserPath(s, projectRoot, home)
    return if ("{flavor}" in template) dir else File(dir, safeFolderPart(flavor))
}

/**
 * The folder that must be creatable before the build. For a template with version placeholders this
 * is the folder above the first one, because the rest is only known after Gradle ran.
 */
fun outputCheckDir(
    template: String,
    projectRoot: File,
    buildType: String,
    flavor: String,
    now: LocalDateTime,
    home: File = userHome(),
): File {
    val first = VERSION_PLACEHOLDERS.map { template.indexOf(it) }.filter { it >= 0 }.minOrNull()
        ?: return resolveOutputDir(template, projectRoot, buildType, flavor, now, home)
    val prefix = template.substring(0, first)
    val endsAtSeparator = prefix.isEmpty() || prefix.endsWith("/") || prefix.endsWith("\\")
    val s = substitute(prefix, projectRoot, buildType, flavor, now, null, keepVersion = true)
    val dir = resolveUserPath(s.ifEmpty { "." }, projectRoot, home)
    return if (endsAtSeparator) dir else (dir.parentFile ?: dir)
}

/**
 * Whether [dir] could be created, checked WITHOUT creating anything: walk up to the first existing
 * folder, which must be a writable directory. Returns a problem message, or null when fine.
 */
fun outputDirProblem(dir: File): String? {
    var cur: File? = dir.absoluteFile
    while (cur != null && !cur.exists()) cur = cur.parentFile
    return when {
        cur == null -> "output folder cannot be created: $dir"
        !cur.isDirectory -> "output folder cannot be created: $cur is a file"
        !cur.canWrite() -> "output folder cannot be created: $cur is not writable"
        else -> null
    }
}
