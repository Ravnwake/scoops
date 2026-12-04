package scoops

import java.io.File
import java.util.Properties

/** `scoops.properties`: committed in the Android project root, not secret. */
data class ProjectConfig(
    val module: String = "app",
    val buildType: String = "release",
    val aliases: Map<String, String> = emptyMap(),
    val outputDir: String? = null,
    val jdkVersion: Int? = null,
    val keysDirProperty: String? = null,
    val keysDirEnv: String? = null,
    val keysDirRequired: Boolean = false,
    val keystoresInKeysDir: Boolean = false,
    /** Write release notes into fastlane's metadata folder instead of `~/.scoops/releases`. */
    val fastlane: Boolean = false,
)

const val CONFIG_FILE = "scoops.properties"
const val KEYSTORES_FILE = "keystores.properties"

/** Reads `scoops.properties`. Throws [IllegalArgumentException] with a user-facing message. */
fun loadProjectConfig(projectDir: File): ProjectConfig {
    val file = File(projectDir, CONFIG_FILE)
    require(file.isFile) { "Missing ${file.path}. Add it to the project root." }
    val props = readProperties(file, utf8 = true)

    fun value(key: String): String? = props.getProperty(key)?.trim()?.takeIf { it.isNotEmpty() }
    fun flag(key: String): Boolean = value(key)?.equals("true", ignoreCase = true) ?: false

    val aliases = props.stringPropertyNames()
        .filter { it.endsWith(".alias") && it.length > ".alias".length }
        .mapNotNull { key -> value(key)?.let { key.removeSuffix(".alias").trim() to it } }
        .toMap()

    val jdkVersion = value("jdkVersion")?.let {
        it.toIntOrNull() ?: throw IllegalArgumentException(
            "jdkVersion in $CONFIG_FILE must be a whole number like 17, not '$it'"
        )
    }

    return ProjectConfig(
        module = value("module") ?: "app",
        buildType = value("buildType") ?: "release",
        aliases = aliases,
        outputDir = value("outputDir"),
        jdkVersion = jdkVersion,
        keysDirProperty = value("keysDirProperty"),
        keysDirEnv = value("keysDirEnv"),
        keysDirRequired = flag("keysDirRequired"),
        keystoresInKeysDir = flag("keystoresInKeysDir"),
        fastlane = flag("fastlane"),
    )
}

/** One flavor's line pair in `keystores.properties`. Never logged. */
data class KeystoreEntry(val storeFile: String?, val password: String?) {
    override fun toString(): String = "KeystoreEntry(storeFile=$storeFile, password=****)"
}

/**
 * `keystores.properties` (gitignored, per developer): `<flavor>.storeFile` and `<flavor>.password`.
 * Read as an InputStream, exactly like the Gradle snippet does, so both see the same password.
 */
fun loadKeystores(file: File): Map<String, KeystoreEntry> {
    if (!file.isFile) return emptyMap()
    val props = readProperties(file)
    val grouped = mutableMapOf<String, MutableMap<String, String>>()
    for (key in props.stringPropertyNames()) {
        val dot = key.lastIndexOf('.')
        if (dot <= 0) continue
        grouped.getOrPut(key.substring(0, dot).trim()) { mutableMapOf() }[key.substring(dot + 1).trim()] =
            props.getProperty(key).trim()
    }
    return grouped.mapValues { (_, v) ->
        KeystoreEntry(v["storeFile"]?.takeIf { it.isNotEmpty() }, v["password"]?.takeIf { it.isNotEmpty() })
    }
}

fun String.capitalizeFirst(): String = if (isEmpty()) this else this[0].uppercaseChar() + substring(1)
/**
 * Capitalises a message for display, but only when it starts with a plain lowercase word, so file
 * names (`keystores.properties`) and flavor names (`brandFR`) keep their spelling.
 */
fun String.capitalizeMessage(): String {
    val word = takeWhile { it.isLetterOrDigit() }
    val next = getOrNull(word.length)
    val isFileName = next == '.' && getOrNull(word.length + 1)?.isLetterOrDigit() == true
    val plain = word.isNotEmpty() && word.all { it in 'a'..'z' } && !isFileName
    return if (plain) capitalizeFirst() else this
}

fun String.decapitalizeFirst(): String = if (isEmpty()) this else this[0].lowercaseChar() + substring(1)

/** Flavor names from `gradlew :app:tasks --all` output, for one build type. */
fun parseFlavors(tasksOutput: String, buildType: String): List<String> {
    val regex = Regex("""^(?:\S*:)?(?:assemble|bundle)(\w+?)${Regex.escape(buildType.capitalizeFirst())}\b""")
    return tasksOutput.lineSequence()
        .mapNotNull { regex.find(it.trim())?.groupValues?.get(1) }
        .map { it.decapitalizeFirst() }
        .distinct()
        .sorted()
        .toList()
}

/** One key from a `gradle.properties` file, or null. */
fun readGradleProperty(file: File, name: String): String? {
    if (!file.isFile) return null
    return readProperties(file).getProperty(name)?.trim()?.takeIf { it.isNotEmpty() }
}

/**
 * Loads a `.properties` file: ISO-8859-1 like Gradle and Java read them, or UTF-8 with [utf8]. A malformed
 * file becomes a [ScoopsException] naming it; the usual cause is a hand-written Windows path, where
 * `C:\users` reads as a broken `\u` escape.
 */
fun readProperties(file: File, utf8: Boolean = false): Properties = Properties().also { props ->
    try {
        if (utf8) file.reader(Charsets.UTF_8).use { props.load(it) } else file.inputStream().use { props.load(it) }
    } catch (e: IllegalArgumentException) {
        throw ScoopsException("could not read ${file.path}: ${e.message?.trimEnd('.')}. Write backslashes as \\\\ or use /")
    }
}
