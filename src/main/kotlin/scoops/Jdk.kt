package scoops

import java.io.File

data class JdkInfo(val home: File, val feature: Int, val fullVersion: String, val label: String)

/** Parses a `release` file's JAVA_VERSION: `17.0.12` is 17, `1.8.0_412` is 8. */
fun javaFeatureVersion(version: String): Int? {
    val parts = version.trim().split('.', '_', '-', '+')
    val first = parts.firstOrNull()?.toIntOrNull() ?: return null
    return if (first == 1) parts.getOrNull(1)?.toIntOrNull() else first
}

/**
 * Reads a JDK folder: `<home>/release` (JAVA_VERSION) plus `bin/java` or `bin\java.exe`. Returns null
 * when the folder is not a JDK. A macOS `.jdk` bundle folder is accepted and its `Contents/Home` used.
 */
fun readJdk(home: File, label: String = home.name): JdkInfo? {
    val bundleHome = File(home, "Contents/Home")
    val dir = if (bundleHome.isDirectory) bundleHome else home
    val release = File(dir, "release")
    if (!release.isFile) return null
    if (!File(dir, "bin/java").isFile && !File(dir, "bin/java.exe").isFile) return null
    // A broken release file only means this folder is not a usable JDK.
    val props = runCatching { readProperties(release) }.getOrNull() ?: return null
    val full = props.getProperty("JAVA_VERSION")?.trim()?.removeSurrounding("\"") ?: return null
    val feature = javaFeatureVersion(full) ?: return null
    return JdkInfo(dir, feature, full, label)
}

/** One place JDKs are kept. With [children], every subfolder is a candidate. */
data class JdkLocation(val path: File, val label: String?, val children: Boolean = false)

fun jdkLocations(home: File = userHome(), env: Map<String, String> = System.getenv()): List<JdkLocation> {
    val list = mutableListOf<JdkLocation>()
    fun direct(path: String, label: String) = list.add(JdkLocation(File(path), label))
    fun kids(path: String, label: String?) = list.add(JdkLocation(File(path), label, children = true))
    val h = home.path
    // Android Studio's bundled JBR.
    direct("/Applications/Android Studio.app/Contents/jbr/Contents/Home", "Android Studio")
    direct("$h/Applications/Android Studio.app/Contents/jbr/Contents/Home", "Android Studio")
    direct("C:\\Program Files\\Android\\Android Studio\\jbr", "Android Studio")
    env["LOCALAPPDATA"]?.let { direct("$it\\Programs\\Android Studio\\jbr", "Android Studio") }
    direct("/opt/android-studio/jbr", "Android Studio")
    direct("$h/android-studio/jbr", "Android Studio")
    // macOS.
    kids("/Library/Java/JavaVirtualMachines", null)
    kids("$h/Library/Java/JavaVirtualMachines", null)
    // Windows vendor folders.
    kids("C:\\Program Files\\Java", "Java")
    kids("C:\\Program Files\\Eclipse Adoptium", "Eclipse Adoptium")
    kids("C:\\Program Files\\Microsoft", "Microsoft")
    kids("C:\\Program Files\\Zulu", "Zulu")
    kids("C:\\Program Files\\Amazon Corretto", "Amazon Corretto")
    // Both.
    kids(File(gradleUserHome(env, home), "jdks").path, "Gradle")
    kids("$h/.sdkman/candidates/java", "SDKMAN")
    kids("$h/.jdks", "IntelliJ")
    env["JAVA_HOME"]?.takeIf { it.isNotBlank() }?.let { direct(it, "JAVA_HOME") }
    return list
}

/** Every JDK found in [locations], distinct by canonical path, newest feature version first. */
fun findJdks(locations: List<JdkLocation> = jdkLocations()): List<JdkInfo> {
    val found = mutableListOf<JdkInfo>()
    for (loc in locations) {
        if (loc.children) {
            val subs = loc.path.listFiles()?.filter { it.isDirectory }?.sortedBy { it.name } ?: continue
            for (sub in subs) {
                if (loc.label == "Microsoft" && !sub.name.startsWith("jdk-")) continue
                readJdk(sub, loc.label ?: sub.name.removeSuffix(".jdk"))?.let(found::add)
            }
        } else {
            readJdk(loc.path, loc.label ?: loc.path.name)?.let(found::add)
        }
    }
    return found
        .distinctBy { runCatching { it.home.canonicalPath }.getOrDefault(it.home.absolutePath) }
        .sortedByDescending { it.feature }
}

data class RequiredJdk(val version: Int, val source: String)

const val DAEMON_JVM_FILE = "gradle/gradle-daemon-jvm.properties"

/** The JDK version the project asks for: Gradle's daemon JVM criteria, else `jdkVersion`, else none. */
fun requiredJdk(root: File, config: ProjectConfig): RequiredJdk? {
    val daemon = File(root, DAEMON_JVM_FILE)
    readGradleProperty(daemon, "toolchainVersion")?.let { v ->
        javaFeatureVersion(v)?.let { return RequiredJdk(it, DAEMON_JVM_FILE) }
    }
    config.jdkVersion?.let { return RequiredJdk(it, CONFIG_FILE) }
    return null
}

/** The Gradle version from the wrapper's `distributionUrl`, or null. */
fun wrapperGradleVersion(root: File): String? {
    val url = readGradleProperty(File(root, "gradle/wrapper/gradle-wrapper.properties"), "distributionUrl")
        ?: return null
    return Regex("""gradle-([\d.]+)-(bin|all)\.zip""").find(url)?.groupValues?.get(1)
}

/**
 * The newest JDK each Gradle version can run on (Gradle's compatibility page, "Support for running
 * Gradle"). Keep the table in this one place.
 */
val GRADLE_MAX_JDK: List<Pair<String, Int>> = listOf(
    "5.0" to 11, "5.4" to 12, "6.0" to 13, "6.3" to 14, "6.7" to 15, "7.0" to 16,
    "7.3" to 17, "7.6" to 19, "8.3" to 20, "8.5" to 21, "8.8" to 22, "8.10" to 23,
    "8.14" to 24, "9.1" to 25, "9.4" to 26,
)

fun compareVersions(a: String, b: String): Int {
    val x = a.trim().removePrefix("v").split('.', '-').map { it.toIntOrNull() ?: 0 }
    val y = b.trim().removePrefix("v").split('.', '-').map { it.toIntOrNull() ?: 0 }
    for (i in 0 until maxOf(x.size, y.size)) {
        val c = (x.getOrElse(i) { 0 }).compareTo(y.getOrElse(i) { 0 })
        if (c != 0) return c
    }
    return 0
}

fun maxJdkForGradle(gradleVersion: String): Int? =
    GRADLE_MAX_JDK.lastOrNull { compareVersions(gradleVersion, it.first) >= 0 }?.second

data class JdkCheck(
    val jdk: JdkInfo?,
    val source: String,
    val required: Int?,
    val requiredSource: String?,
    val problems: List<String>,
    val warnings: List<String>,
    val notes: List<String>,
) {
    val ok get() = problems.isEmpty() && jdk != null
}

/**
 * Chooses the JDK that starts Gradle and checks it against what the project needs.
 * [chosenJavaHome] is the user's setting; blank or null means auto-detect.
 */
fun checkJdk(
    root: File,
    config: ProjectConfig,
    chosenJavaHome: String?,
    env: Map<String, String> = System.getenv(),
    home: File = userHome(),
    found: () -> List<JdkInfo> = { findJdks(jdkLocations(home, env)) },
): JdkCheck {
    val problems = mutableListOf<String>()
    val warnings = mutableListOf<String>()
    val notes = mutableListOf<String>()
    val required = requiredJdk(root, config)

    var source: String
    val jdk: JdkInfo? = if (!chosenJavaHome.isNullOrBlank()) {
        source = "setting"
        val dir = resolveUserPath(chosenJavaHome, root, home)
        readJdk(dir, "chosen").also { if (it == null) problems += "not a JDK: $dir" }
    } else {
        source = "auto-detected"
        val all = found()
        val javaHomeEnv = env["JAVA_HOME"]?.takeIf { it.isNotBlank() }?.let { readJdk(File(it), "JAVA_HOME") }
        (required?.let { r -> all.firstOrNull { it.feature == r.version } }
            ?: javaHomeEnv
            ?: all.firstOrNull { it.label == "Android Studio" }
            ?: all.firstOrNull())
            .also { if (it == null) problems += "no JDK found. Install JDK ${required?.version ?: 17} or set the JDK folder." }
    }

    // org.gradle.java.home overrides the JDK for the build itself.
    for (file in listOf(File(root, "gradle.properties"), File(gradleUserHome(env, home), "gradle.properties"))) {
        val value = readGradleProperty(file, "org.gradle.java.home") ?: continue
        notes += "Gradle uses org.gradle.java.home=$value from ${file.path}; the JDK setting only starts the Gradle client."
        if (!File(value).isDirectory) problems += "org.gradle.java.home folder not found: $value (from ${file.path})"
        break
    }

    val hasDaemonCriteria = File(root, DAEMON_JVM_FILE).isFile
    if (hasDaemonCriteria && required != null) {
        notes += "Gradle picks JDK ${required.version} for the build itself ($DAEMON_JVM_FILE)"
    } else if (required != null && jdk != null && jdk.feature != required.version) {
        problems += "JDK ${jdk.feature} selected but this project needs ${required.version} (${required.source})"
    }

    val gradle = wrapperGradleVersion(root)
    if (gradle != null && jdk != null) {
        val max = maxJdkForGradle(gradle)
        if (max != null && jdk.feature > max) {
            warnings += "JDK ${jdk.feature} is newer than Gradle $gradle supports (up to $max). " +
                "Expect \"Unsupported class file major version\"."
        }
        if (compareVersions(gradle, "9.0") >= 0 && jdk.feature < 17) {
            warnings += "Gradle $gradle needs JDK 17 or newer to run, but JDK ${jdk.feature} is selected."
        }
    }

    return JdkCheck(jdk, source, required?.version, required?.source, problems, warnings, notes)
}

/** The environment Gradle runs with: the current one plus JAVA_HOME = the chosen JDK. */
fun gradleEnvironment(jdk: JdkInfo?, base: Map<String, String> = System.getenv()): Map<String, String> {
    val env = base.toMutableMap()
    if (jdk != null) env["JAVA_HOME"] = jdk.home.absolutePath
    return env
}
