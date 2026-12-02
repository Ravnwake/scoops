package scoops

import java.io.File
import java.io.Console
import java.nio.charset.Charset
import java.util.Properties

private val osName: String = System.getProperty("os.name") ?: ""

val isWindows: Boolean = osName.lowercase().startsWith("windows")
val isMac: Boolean = osName.lowercase().let { it.startsWith("mac") || it.contains("darwin") }

fun userHome(): File = File(System.getProperty("user.home"))

/**
 * The command that starts the project's Gradle wrapper. On Windows the relative name is run through
 * cmd.exe with the project root as working directory, which avoids quoting a path with spaces.
 * The `.\` prefix matters: with NoDefaultCurrentDirectoryInExePath set, cmd.exe does not look in the
 * working directory for a bare `gradlew.bat`.
 */
fun gradlewCommand(root: File, windows: Boolean = isWindows): List<String> =
    if (windows) listOf("cmd.exe", "/d", "/c", ".\\gradlew.bat")
    else listOf(File(root, "gradlew").absolutePath)

fun gradlewFile(root: File, windows: Boolean = isWindows): File =
    File(root, if (windows) "gradlew.bat" else "gradlew")

/** The charset the OS console uses, so Gradle output on Windows is not garbled. */
fun consoleCharset(): Charset {
    val name = System.getProperty("native.encoding") ?: return Charset.defaultCharset()
    return runCatching { Charset.forName(name) }.getOrDefault(Charset.defaultCharset())
}

/**
 * True when stdin/stdout are a real terminal. Since JDK 22 `System.console()` is non-null even when
 * output is redirected, so `Console.isTerminal()` (JDK 22+) is called by reflection as well.
 */
fun isInteractiveTerminal(): Boolean {
    val console: Console = System.console() ?: return false
    val isTerminal = runCatching { Console::class.java.getMethod("isTerminal") }.getOrNull()
        ?: return true
    return runCatching { isTerminal.invoke(console) as Boolean }.getOrDefault(true)
}

fun gradleUserHome(env: Map<String, String> = System.getenv(), home: File = userHome()): File =
    env["GRADLE_USER_HOME"]?.takeIf { it.isNotBlank() }?.let(::File) ?: File(home, ".gradle")

/** Extra places to look for git. Apps started from Finder or the Start menu get a minimal PATH. */
val GIT_EXTRA_PATHS = listOf(
    "/usr/bin/git",
    "/opt/homebrew/bin/git",
    "/usr/local/bin/git",
    "C:\\Program Files\\Git\\cmd\\git.exe",
)

/** Finds an executable on PATH, then in [extraPaths]. */
fun findTool(
    name: String,
    extraPaths: List<String> = emptyList(),
    env: Map<String, String> = System.getenv(),
    windows: Boolean = isWindows,
): File? {
    val path = env["PATH"] ?: env["Path"] ?: ""
    val names = if (windows) {
        val exts = (env["PATHEXT"] ?: ".EXE;.CMD;.BAT").split(';').filter { it.isNotBlank() }
        listOf(name) + exts.map { name + it.lowercase() } + exts.map { name + it }
    } else listOf(name)
    for (dir in path.split(File.pathSeparatorChar).filter { it.isNotBlank() }) {
        for (n in names) {
            val f = File(dir, n)
            if (f.isFile && (windows || f.canExecute())) return f
        }
    }
    return extraPaths.map(::File).firstOrNull { it.isFile && (windows || it.canExecute()) }
}

/** Where the Android SDK was found, and from which setting. */
data class SdkInfo(val dir: File, val source: String)

const val SDK_NOT_FOUND = "Android SDK not found. Open the project once in Android Studio, or set ANDROID_HOME."

/**
 * `sdk.dir` from `local.properties` (Java Properties handles the `C\:\\...` escaping), else
 * `ANDROID_HOME`, else `ANDROID_SDK_ROOT`. Returns null when none points at an existing folder.
 */
fun androidSdkDir(root: File, env: Map<String, String> = System.getenv()): SdkInfo? {
    val local = File(root, "local.properties")
    if (local.isFile) {
        val props = Properties()
        local.inputStream().use { props.load(it) }
        props.getProperty("sdk.dir")?.trim()?.takeIf { it.isNotEmpty() }?.let { File(it) }
            ?.takeIf { it.isDirectory }?.let { return SdkInfo(it, "local.properties") }
    }
    for (name in listOf("ANDROID_HOME", "ANDROID_SDK_ROOT")) {
        env[name]?.trim()?.takeIf { it.isNotEmpty() }?.let { File(it) }
            ?.takeIf { it.isDirectory }?.let { return SdkInfo(it, name) }
    }
    return null
}
