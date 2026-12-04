package scoops

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.util.UUID

/** Every user-facing failure. */
class ScoopsException(message: String) : Exception(message)

class AndroidProject private constructor(val root: File, val config: ProjectConfig, windows: Boolean) {
    val moduleDir: File = File(root, config.module.trim(':').replace(':', File.separatorChar))
    val gradlew: File = gradlewFile(root, windows)
    val name: String get() = root.name

    /** `:app` (or `:libs:app` for a nested module). */
    val modulePath: String get() = ":" + config.module.trim(':')

    companion object {
        fun open(path: File, windows: Boolean = isWindows): AndroidProject {
            if (!path.isDirectory) throw ScoopsException("project folder not found: $path")
            val root = path.canonicalFile
            val config = try {
                loadProjectConfig(root)
            } catch (e: IllegalArgumentException) {
                throw ScoopsException(e.message ?: "invalid $CONFIG_FILE")
            }
            val project = AndroidProject(root, config, windows)
            if (!project.moduleDir.isDirectory) {
                throw ScoopsException("module folder not found: ${project.moduleDir} (module=${config.module} in $CONFIG_FILE)")
            }
            if (!project.gradlew.isFile) throw ScoopsException("${project.gradlew.name} not found in $root")
            if (!windows && !project.gradlew.canExecute()) {
                throw ScoopsException("gradlew is not executable. Run: chmod +x gradlew")
            }
            return project
        }

        fun open(path: String, windows: Boolean = isWindows): AndroidProject =
            open(resolveUserPath(path, File(".").absoluteFile), windows)
    }
}

/**
 * Stops a running Gradle. On Windows the direct child is cmd.exe, so its descendants are killed first,
 * or Gradle would keep running. This can also stop a Gradle daemon this run started (the next build
 * then starts cold); that trade-off is accepted.
 */
class Cancellation {
    @Volatile
    var cancelled = false
        private set

    @Volatile
    private var process: Process? = null

    fun attach(p: Process) {
        process = p
        if (cancelled) kill(p)
    }

    fun detach(p: Process) {
        if (process === p) process = null
    }

    fun cancel() {
        cancelled = true
        process?.let(::kill)
    }

    private fun kill(p: Process) {
        val children = runCatching { p.descendants().toList() }.getOrDefault(emptyList())
        children.reversed().forEach { runCatching { it.destroyForcibly() } }
        p.destroyForcibly()
    }
}

/** Runs [command] with stderr merged into stdout and streams each line to [onLine]. Returns the exit code. */
fun runProcess(
    dir: File,
    command: List<String>,
    env: Map<String, String>,
    cancellation: Cancellation?,
    onLine: (String) -> Unit,
): Int {
    if (cancellation?.cancelled == true) throw ScoopsException("cancelled")
    val pb = ProcessBuilder(command).directory(dir).redirectErrorStream(true)
    pb.environment().clear()
    pb.environment().putAll(env)
    val p = try {
        pb.start()
    } catch (e: IOException) {
        throw ScoopsException("could not start ${command.first()}: ${e.message}")
    }
    cancellation?.attach(p)
    try {
        runCatching { p.outputStream.close() }
        p.inputStream.bufferedReader(consoleCharset()).use { r ->
            while (true) {
                val line = r.readLine() ?: break
                onLine(line)
            }
        }
        val code = p.waitFor()
        if (cancellation?.cancelled == true) throw ScoopsException("cancelled")
        return code
    } catch (e: IOException) {
        if (cancellation?.cancelled == true) throw ScoopsException("cancelled")
        throw e
    } finally {
        cancellation?.detach(p)
    }
}

/** Lists the project's flavors for its build type: `gradlew :<module>:tasks --all --console=plain -q`. */
fun discoverFlavors(
    project: AndroidProject,
    env: Map<String, String>,
    cancellation: Cancellation?,
    onLine: (String) -> Unit,
    windows: Boolean = isWindows,
): List<String> {
    val command = gradlewCommand(project.root, windows) +
        listOf("${project.modulePath}:tasks", "--all", "--console=plain", "-q")
    val out = StringBuilder()
    val code = runProcess(project.root, command, env, cancellation) { line ->
        out.append(line).append('\n')
        onLine(line)
    }
    if (code != 0) {
        throw ScoopsException("the flavor scan failed (exit code $code):\n" + out.takeLast(4000).toString().trim())
    }
    val flavors = parseFlavors(out.toString(), project.config.buildType)
    if (flavors.isEmpty()) throw ScoopsException("no ${project.config.buildType} flavors found in ${project.modulePath}")
    return flavors
}

// ---------------------------------------------------------------- keys folder

data class KeysSetup(
    val keysDir: File?,
    val source: String?,
    val keystoresFile: File,
    /** Relative storeFile paths resolve from here: the module folder, like Gradle's `file()`, or the keys folder. */
    val storeBase: File,
)

/**
 * Characters cmd.exe treats specially. On Windows Gradle starts through `cmd.exe /c gradlew.bat`, and
 * the keys folder goes on that command line as `-P<prop>=<path>`: `&` or `|` would split it, `%`
 * expands variables even inside quotes.
 */
private const val CMD_UNSAFE = "&|<>^%\""

/**
 * Finds the release keys folder the same way the project's Gradle does: the Scoops setting, then
 * `<keysDirProperty>` in the Gradle user home `gradle.properties`, then in the project's
 * `gradle.properties`, then the `keysDirEnv` environment variable.
 */
fun keysSetup(
    project: AndroidProject,
    keysDir: String?,
    env: Map<String, String> = System.getenv(),
    gradleHome: File = gradleUserHome(env),
    home: File = userHome(),
    windows: Boolean = isWindows,
): KeysSetup {
    val config = project.config
    val default = KeysSetup(null, null, File(project.root, KEYSTORES_FILE), project.moduleDir)
    val prop = config.keysDirProperty
    if (prop == null) {
        if (!keysDir.isNullOrBlank()) {
            throw ScoopsException(
                "this project keeps its keys in the project (no keysDirProperty in $CONFIG_FILE), " +
                    "so a release keys folder cannot be used"
            )
        }
        return default
    }
    val userProps = File(gradleHome, "gradle.properties")
    val found: Pair<String, String>? =
        keysDir?.takeIf { it.isNotBlank() }?.let { it to "Scoops setting" }
            ?: readGradleProperty(userProps, prop)?.let { it to userProps.path }
            ?: readGradleProperty(File(project.root, "gradle.properties"), prop)?.let { it to "gradle.properties" }
            ?: config.keysDirEnv?.let { name -> env[name]?.takeIf { it.isNotBlank() }?.let { it to name } }

    if (found == null) {
        if (config.keysDirRequired) {
            throw ScoopsException("this project needs a release keys folder. Clone the keys repo and set its folder.")
        }
        return default
    }
    val (value, source) = found
    val dir = resolveUserPath(value, project.root, home)
    if (!dir.isDirectory) throw ScoopsException("release keys folder not found: $dir (from $source)")
    if (windows) {
        val bad = dir.absolutePath.filter { it in CMD_UNSAFE }.toSet()
        if (bad.isNotEmpty()) {
            throw ScoopsException(
                "the release keys folder path contains ${bad.joinToString(" ")}, which cmd.exe cannot pass to " +
                    "Gradle safely: $dir (from $source). Rename or move the folder."
            )
        }
    }
    val inKeys = File(dir, KEYSTORES_FILE)
    val keystores = if (config.keystoresInKeysDir && inKeys.isFile) inKeys else File(project.root, KEYSTORES_FILE)
    return KeysSetup(dir, source, keystores, dir)
}

/** The passwords loaded for this run, for the [Redactor]. */
fun loadSecrets(keys: KeysSetup): List<String> = loadKeystores(keys.keystoresFile).values.mapNotNull { it.password }

// ---------------------------------------------------------------- preflight

data class FlavorCheck(
    val flavor: String,
    val alias: String?,
    val keystoreName: String?,
    val outputDir: File?,
    val problems: List<String>,
    val warnings: List<String>,
) {
    val ok get() = problems.isEmpty()
}

fun storeFileFor(keys: KeysSetup, storeFile: String): File {
    val f = File(storeFile)
    return (if (f.isAbsolute) f else File(keys.storeBase, storeFile)).toPath().normalize().toFile()
}

/**
 * Checks each flavor's alias, keystore entry, keystore, password and (with [checkOutput]) output folder.
 * Never returns passwords.
 */
fun checkFlavors(
    project: AndroidProject,
    flavors: List<String>,
    outputTemplate: String,
    now: LocalDateTime,
    keys: KeysSetup,
    keystoreCache: KeystoreCheckCache?,
    home: File = userHome(),
    checkOutput: Boolean = true,
): List<FlavorCheck> {
    val entries = loadKeystores(keys.keystoresFile)
    val buildType = project.config.buildType
    return flavors.map { flavor ->
        val problems = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        val alias = project.config.aliases[flavor]
        if (alias == null) problems += "no alias in $CONFIG_FILE (add $flavor.alias=...)"
        val entry = entries[flavor]
        var store: File? = null
        if (entry == null) {
            problems += "no entry in ${keys.keystoresFile}"
        } else {
            if (entry.storeFile == null) {
                problems += "no $flavor.storeFile in $KEYSTORES_FILE"
            } else {
                store = storeFileFor(keys, entry.storeFile)
                if (!store.isFile) problems += "keystore not found: $store"
            }
            if (entry.password == null) problems += "no $flavor.password in $KEYSTORES_FILE"
        }
        val outDir = resolveOutputDir(outputTemplate, project.root, buildType, flavor, now, home, keepVersionPlaceholders = true)
        if (checkOutput) {
            outputDirProblem(outputCheckDir(outputTemplate, project.root, buildType, flavor, now, home))?.let { problems += it }
        }

        if (alias != null && store != null && store.isFile && entry?.password != null) {
            val check = keystoreCache?.check(flavor, store, entry.password, alias, keys.keystoresFile)
                ?: checkKeystore(flavor, store, entry.password, alias)
            problems += check.problems
            warnings += check.warnings
        }
        FlavorCheck(flavor, alias, store?.name, outDir, problems, warnings)
    }
}

data class Preflight(
    val jdk: JdkCheck,
    val sdk: SdkInfo?,
    val git: GitCheck?,
    val keys: KeysSetup,
    val flavors: List<FlavorCheck>,
    val warnings: List<String>,
) {
    val ok get() = jdk.ok && sdk != null && flavors.all { it.ok }

    /** Short reasons the build cannot start. */
    fun blockers(): List<String> =
        jdk.problems.map { "JDK: $it" } +
            (if (sdk == null) listOf(SDK_NOT_FOUND) else emptyList()) +
            flavors.filter { !it.ok }.map { "${it.flavor}: ${it.problems.joinToString("; ")}" }
}

fun preflight(
    project: AndroidProject,
    flavors: List<String>,
    outputTemplate: String,
    keys: KeysSetup,
    jdk: JdkCheck,
    sdk: SdkInfo?,
    git: GitCheck?,
    keystoreCache: KeystoreCheckCache?,
    now: LocalDateTime = LocalDateTime.now(),
    home: File = userHome(),
): Preflight {
    val checks = checkFlavors(project, flavors, outputTemplate, now, keys, keystoreCache, home)
    return Preflight(jdk, sdk, git, keys, checks, git?.warnings ?: emptyList())
}

// ---------------------------------------------------------------- Gradle

/** `brandUKRelease`: the variant name in Gradle's folder names. Task names use it capitalized. */
fun variantName(flavor: String, buildType: String): String = flavor + buildType.capitalizeFirst()

/**
 * Tells which of [flavors] a Gradle task belongs to, by the variant in its name. Longest variant first,
 * so `assembleBrandUKPlusRelease` is never taken for `brandUK`.
 */
class VariantMatcher(flavors: Collection<String>, buildType: String) {
    private val variants = flavors.map { it to variantName(it, buildType).capitalizeFirst() }.sortedByDescending { it.second.length }

    /** The flavor of a task name or path (`:app:packageBrandUKRelease`), or null. */
    fun flavorOf(task: String): String? {
        val name = task.substringAfterLast(':')
        return variants.firstOrNull { name.contains(it.second) }?.first
    }
}

fun flavorTasks(project: AndroidProject, flavor: String, apk: Boolean, aab: Boolean): List<String> {
    val variant = variantName(flavor, project.config.buildType).capitalizeFirst()
    return listOfNotNull(
        if (apk) "${project.modulePath}:assemble$variant" else null,
        if (aab) "${project.modulePath}:bundle$variant" else null,
    )
}

fun gradleTasks(project: AndroidProject, flavors: List<String>, apk: Boolean, aab: Boolean): List<String> =
    flavors.flatMap { flavorTasks(project, it, apk, aab) }

/**
 * `gradlew <tasks> [-P<keysDirProperty>=<keysDir>] --continue --max-workers=N --console=plain`, as an
 * argument list. `-P` is always passed when a keys folder was found, so Gradle cannot pick another one.
 * `--continue` lets the other flavors build when one fails. Never `-q`: task results are parsed.
 */
fun gradleCommand(
    project: AndroidProject,
    tasks: List<String>,
    workers: Int,
    keys: KeysSetup,
    windows: Boolean = isWindows,
): List<String> {
    val cmd = gradlewCommand(project.root, windows).toMutableList()
    cmd += tasks
    val prop = project.config.keysDirProperty
    if (prop != null && keys.keysDir != null) cmd += "-P$prop=${keys.keysDir.absolutePath}"
    cmd += listOf("--continue", "--max-workers=$workers", "--console=plain")
    return cmd
}

/** Quotes a command for display only. Commands are always run as argument lists. */
fun displayCommand(command: List<String>): String =
    command.joinToString(" ") { if (it.any { c -> c.isWhitespace() || c == '"' }) "\"" + it.replace("\"", "\\\"") + "\"" else it }

/** `> Task :app:assembleXRelease [UP-TO-DATE|FROM-CACHE|NO-SOURCE|SKIPPED|FAILED]`; null outcome = executed. */
class TaskOutcomes(val outcomes: Map<String, String?>) {
    fun ran(task: String) = task in outcomes
    fun failed(task: String) = outcomes[task] == "FAILED"

    companion object {
        private val LINE = Regex("""^> Task (:\S+)(?: (UP-TO-DATE|FROM-CACHE|NO-SOURCE|SKIPPED|FAILED))?$""")

        /** The task path and outcome of a `> Task` line, else null. */
        fun task(line: String): Pair<String, String?>? =
            LINE.find(line.trim())?.let { it.groupValues[1] to it.groups[2]?.value }

        fun parse(lines: Iterable<String>): TaskOutcomes {
            val map = linkedMapOf<String, String?>()
            for (line in lines) {
                val (path, status) = task(line) ?: continue
                // A later FAILED line wins over the first "started" line.
                if (status != null || path !in map) map[path] = status
            }
            return TaskOutcomes(map)
        }
    }
}

/**
 * Progress while Gradle runs, from its `> Task` lines: a flavor is done once each of its requested tasks
 * has appeared, and failed as soon as any task of its variant fails. The final result still comes from
 * [succeededFlavors]. Gradle builds several flavors at once, so the count can jump.
 */
class BuildProgress(private val tasksByFlavor: Map<String, List<String>>, buildType: String) {
    private val matcher = VariantMatcher(tasksByFlavor.keys, buildType)
    private val seen = mutableSetOf<String>()
    val done = linkedSetOf<String>()
    val failed = linkedSetOf<String>()
    val total get() = tasksByFlavor.size

    /** Reads one Gradle line. Returns the flavor it finished or failed, else null. */
    fun line(line: String): String? {
        val (task, status) = TaskOutcomes.task(line) ?: return null
        val flavor = matcher.flavorOf(task) ?: return null
        if (flavor in done || flavor in failed) return null
        if (status == "FAILED") { failed += flavor; return flavor }
        seen += task
        if (tasksByFlavor.getValue(flavor).all { it in seen }) { done += flavor; return flavor }
        return null
    }

    /** `3/8 flavor(s) done, 1 failed`. */
    fun summary(): String = "${done.size}/$total flavor(s) done" + if (failed.isEmpty()) "" else ", ${failed.size} failed"

    /** `brandUK built (3/8 flavor(s) done)` for the flavor [line] just returned. */
    fun event(flavor: String): String = "$flavor ${if (flavor in failed) "failed" else "built"} (${summary()})"
}

/**
 * Exit code 0: every flavor succeeded. Otherwise a flavor succeeded only if each of its requested tasks
 * appears and none FAILED (the assemble/bundle task only runs when everything it depends on worked).
 */
fun succeededFlavors(
    flavors: List<String>,
    tasksByFlavor: Map<String, List<String>>,
    outcomes: TaskOutcomes,
    exitCode: Int,
): Set<String> {
    if (exitCode == 0) return flavors.toSet()
    return flavors.filter { f ->
        val tasks = tasksByFlavor[f].orEmpty()
        tasks.isNotEmpty() && tasks.all { outcomes.ran(it) && !outcomes.failed(it) }
    }.toSet()
}

/** Shown under a flavor whose Gradle build failed with a signing error. */
const val SIGNING_MISMATCH_HINT =
    "Gradle could not sign it, but Scoops opened the same keystore with the same alias and password. " +
        "The Gradle signing config probably reads a different file, alias or password than " +
        "scoops.properties / keystores.properties."

private val FAILED_TASK = Regex("""^Execution failed for task '(:\S+)'""")

/** Lowercase fragments of the Android Gradle Plugin's signing errors. */
private val SIGNING_ERRORS = listOf(
    "keystore was tampered with",
    "failed to read key",
    "no key with alias",
    "cannot recover key",
    "keytoolexception",
    "not found for signing config",
    "signingconfig \"",
)

/**
 * Flavors whose build failed with a signing error, read from Gradle's failure summary: an
 * `Execution failed for task ':app:packageBrandUKRelease'.` line, then the cause lines below it up to
 * the next `* ` heading. The task is matched to the longest `<Flavor><BuildType>` it contains. Scoops
 * already checked these keystores, so a signing error here means Gradle reads something else.
 */
fun signingFailures(lines: List<String>, flavors: List<String>, buildType: String): Set<String> {
    val matcher = VariantMatcher(flavors, buildType)
    val found = mutableSetOf<String>()
    var current: String? = null
    for (raw in lines) {
        val line = raw.trim()
        val task = FAILED_TASK.find(line)?.groupValues?.get(1)
        when {
            task != null -> current = matcher.flavorOf(task)
            line.startsWith("* ") -> current = null
            current != null && SIGNING_ERRORS.any { line.lowercase().contains(it) } -> found += current
        }
    }
    return flavors.filter { it in found }.toSet()
}

/** Java's and Kotlin's JVM targets from Gradle's "Inconsistent JVM-target compatibility" error. */
data class JvmTargetMismatch(val java: String, val kotlin: String)

private val JVM_TARGET_MISMATCH =
    Regex("""Inconsistent JVM-target compatibility detected for tasks '(\S+)' \(([\d.]+)\) and '(\S+)' \(([\d.]+)\)""", RegexOption.IGNORE_CASE)

/**
 * Flavors whose build failed because Java and Kotlin compile for different JVM versions. Without a
 * `jvmTarget` or toolchain, Kotlin follows the JDK that runs Gradle, so a newer JDK than the project is
 * built with elsewhere causes it. A task without a selected variant in its name (a library module's
 * `compileReleaseKotlin`) counts for every flavor.
 */
fun jvmTargetMismatches(lines: List<String>, flavors: List<String>, buildType: String): Map<String, JvmTargetMismatch> {
    val matcher = VariantMatcher(flavors, buildType)
    val found = linkedMapOf<String, JvmTargetMismatch>()
    for (line in lines) {
        val m = JVM_TARGET_MISMATCH.find(line) ?: continue
        val (task1, target1, task2, target2) = m.destructured
        val mismatch = if (task1.endsWith("Kotlin")) JvmTargetMismatch(target2, target1) else JvmTargetMismatch(target1, target2)
        val flavor = matcher.flavorOf(task1) ?: matcher.flavorOf(task2)
        if (flavor != null) found.putIfAbsent(flavor, mismatch) else flavors.forEach { found.putIfAbsent(it, mismatch) }
    }
    return flavors.filter { it in found }.associateWith { found.getValue(it) }
}

fun jvmTargetHint(m: JvmTargetMismatch, jdk: JdkInfo?): String =
    "Java compiles for JVM ${m.java} but Kotlin for ${m.kotlin}: without a Kotlin jvmTarget, Kotlin follows the JDK " +
        "that runs Gradle${jdk?.let { " (here JDK ${it.feature})" } ?: ""}. Set jdkVersion=${m.java} in $CONFIG_FILE or " +
        "choose a JDK ${m.java} for Gradle, or add kotlin { jvmToolchain(${m.java}) } to the module's build.gradle."

/** What to show under each failed flavor, by flavor: a signing mismatch and/or a JVM-target mismatch. */
fun failureHints(lines: List<String>, flavors: List<String>, buildType: String, jdk: JdkInfo?): Map<String, List<String>> {
    val signing = signingFailures(lines, flavors, buildType)
    val jvm = jvmTargetMismatches(lines, flavors, buildType)
    return flavors.associateWith { f ->
        listOfNotNull(SIGNING_MISMATCH_HINT.takeIf { f in signing }, jvm[f]?.let { jvmTargetHint(it, jdk) })
    }.filterValues { it.isNotEmpty() }
}

// ---------------------------------------------------------------- copying outputs

data class CopyResult(
    val copied: Map<String, List<File>>,
    val failed: List<String>,
    val missing: List<String>,
    val versions: Map<String, FlavorVersion?>,
    val dirs: Map<String, File>,
    /** Built flavors whose merged manifest has `android:debuggable="true"`. */
    val debuggable: List<String> = emptyList(),
) {
    val fileCount get() = copied.values.sumOf { it.size }
    val ok get() = failed.isEmpty() && missing.isEmpty()

    /** Built flavors that have a versionCode, which names their changelog file. */
    fun versionCodes(): Map<String, String> =
        copied.keys.mapNotNull { f -> versions[f]?.versionCode?.let { f to it } }.toMap()
}

/** The APKs Gradle wrote last: the files in `output-metadata.json`, else every `.apk` in the folder. */
fun apkOutputs(dir: File): List<File> {
    val meta = File(dir, "output-metadata.json")
    if (meta.isFile) {
        return jsonStrings(meta.readText(), "outputFile").map { File(dir, it) }.filter { it.isFile }.distinct()
    }
    return dir.listFiles { f -> f.isFile && f.name.endsWith(".apk", ignoreCase = true) }?.sortedBy { it.name } ?: emptyList()
}

/**
 * Copies the outputs of succeeded flavors. Failed flavors copy NOTHING, so a failed flavor never
 * ships an old build. The destination is resolved per flavor after Gradle, so version placeholders
 * can be filled; the build record is written next to the files.
 */
fun copyOutputs(
    project: AndroidProject,
    flavors: List<String>,
    apk: Boolean,
    aab: Boolean,
    succeeded: Set<String>,
    outputTemplate: String,
    now: LocalDateTime,
    git: GitState? = null,
    home: File = userHome(),
    onLog: (String) -> Unit = {},
): CopyResult {
    val copied = linkedMapOf<String, List<File>>()
    val failed = mutableListOf<String>()
    val missing = mutableListOf<String>()
    val versions = linkedMapOf<String, FlavorVersion?>()
    val dirs = linkedMapOf<String, File>()
    val debuggable = mutableListOf<String>()
    val buildType = project.config.buildType
    val buildId = UUID.randomUUID().toString() // groups this build's history lines

    for (flavor in flavors) {
        if (flavor !in succeeded) {
            failed += flavor
            continue
        }
        val sources = mutableListOf<File>()
        if (apk) sources += apkOutputs(apkDir(project, flavor))
        if (aab) {
            val aabs = bundleDir(project, flavor)
                .listFiles { f -> f.isFile && f.name.endsWith(".aab", ignoreCase = true) }
                ?.sortedByDescending { it.lastModified() }.orEmpty()
            aabs.firstOrNull()?.let { newest ->
                if (aabs.size > 1) onLog("$flavor: several .aab files, copied the newest (${newest.name})")
                sources += newest
            }
        }
        if (sources.isEmpty()) {
            missing += flavor
            continue
        }
        val version = readVersion(project, flavor)
        versions[flavor] = version
        val dest = resolveOutputDir(outputTemplate, project.root, buildType, flavor, now, home, version)
        try {
            Files.createDirectories(dest.toPath())
            val out = sources.map { src ->
                val target = File(dest, src.name)
                Files.copy(src.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                target
            }
            val record = BuildRecord(ScoopsVersion.current, project.name, flavor, buildType, version, git, OffsetDateTime.now(), out)
            writeBuildRecord(dest, record)
            try {
                appendHistory(record, dest, project.root, home, buildId)
            } catch (e: IOException) {
                onLog("$flavor: could not write the build history: ${e.message}")
            }
            copied[flavor] = out
            dirs[flavor] = dest
            val v = version?.label()?.let { " $it" } ?: ""
            onLog("Copied $flavor$v -> $dest")
            if (builtDebuggable(project, flavor)) {
                debuggable += flavor
                onLog("$flavor: warning: debuggable build. $DEBUGGABLE_HINT")
            }
        } catch (e: IOException) {
            onLog("$flavor: copy failed: ${e.message}")
            failed += flavor
        }
    }
    return CopyResult(copied, failed, missing, versions, dirs, debuggable)
}
