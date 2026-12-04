package scoops

import java.io.File
import java.io.PrintStream
import java.time.LocalDateTime
import kotlin.system.exitProcess

/** Everything the CLI touches outside itself, so tests can replace it. */
class CliIo(
    val out: PrintStream = System.out,
    val err: PrintStream = System.err,
    val readLine: () -> String? = { kotlin.io.readlnOrNull() },
    val interactive: Boolean = isInteractiveTerminal(),
    val env: Map<String, String> = System.getenv(),
    val home: File = userHome(),
    val settingsFile: File = defaultSettingsFile(home),
    val logDir: File = logsDir(home),
    val http: (String) -> String? = { githubGet(it) },
)

data class CliOptions(
    val project: String? = null,
    val flavors: List<String>? = null,
    val all: Boolean = false,
    val apk: Boolean = false,
    val aab: Boolean = false,
    val output: String? = null,
    val keys: String? = null,
    val javaHome: String? = null,
    val workers: Int? = null,
    val list: Boolean = false,
    val dryRun: Boolean = false,
    val json: Boolean = false,
    val history: Boolean = false,
    val notes: String? = null,
    val help: Boolean = false,
    val version: Boolean = false,
    val checkUpdate: Boolean = false,
)

val CLI_HELP = """
    Usage: scoops [options]

    Builds the selected release flavors of an Android project in one Gradle run, after checking
    the JDK, the Android SDK and every keystore, and copies the APK/AAB files to the output folder.

    Options:
      --project DIR     Android project folder (default: the current folder)
      --flavors a,b     Flavors to build (see --list)
      --all             Build every flavor
      --apk             Build APKs
      --aab             Build app bundles (AAB). Without --apk or --aab, both are built.
      --output DIR      Output folder for this run. Placeholders: $OUTPUT_PLACEHOLDERS
      --keys DIR        Release keys folder for this run (projects that use one)
      --java-home DIR   JDK that starts Gradle, for this run
      --workers N       Gradle workers (default 2)
      --notes FILE      Release notes: write FILE as each built flavor's changelog, in
                        ~/.scoops/releases/<project>/<flavor>/en-US/changelogs/<versionCode>.txt
                        (fastlane/metadata/android/... with fastlane=true in scoops.properties)
      --list            Print the project's flavors and exit
      --dry-run         Check everything and print the Gradle command, but do not build
      --json            Print the result (or the --list flavors) as JSON on stdout; everything
                        else goes to stderr
      --history         Print what Scoops built for the project, newest first (with
                        --flavors: only those). With --json: the stored history lines
      --check-update    Tell whether a newer Scoops exists, and exit
      --version         Print the version
      --help            Show this help

    Settings are shared with the Scoops app (~/.scoops/settings.properties). --output, --keys and
    --java-home are one-off overrides and are not saved. $NOT_SCOOP_NOTE
""".trimIndent()

fun parseCliArgs(args: List<String>): CliOptions {
    var o = CliOptions()
    var i = 0
    fun value(name: String, inline: String?): String {
        if (inline != null) return inline
        i++
        return args.getOrNull(i)?.takeIf { !it.startsWith("--") }
            ?: throw ScoopsException("$name needs a value. See scoops --help.")
    }
    while (i < args.size) {
        val raw = args[i]
        val (name, inline) = if (raw.startsWith("--") && '=' in raw) raw.substringBefore('=') to raw.substringAfter('=') else raw to null
        o = when (name) {
            "--project" -> o.copy(project = value(name, inline))
            "--flavors" -> o.copy(flavors = value(name, inline).split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() })
            "--all" -> o.copy(all = true)
            "--apk" -> o.copy(apk = true)
            "--aab" -> o.copy(aab = true)
            "--output" -> o.copy(output = value(name, inline))
            "--keys" -> o.copy(keys = value(name, inline))
            "--java-home" -> o.copy(javaHome = value(name, inline))
            "--workers" -> o.copy(
                workers = value(name, inline).toIntOrNull()?.takeIf { it > 0 }
                    ?: throw ScoopsException("--workers needs a number greater than 0")
            )
            "--list" -> o.copy(list = true)
            "--dry-run" -> o.copy(dryRun = true)
            "--json" -> o.copy(json = true)
            "--history" -> o.copy(history = true)
            "--notes" -> o.copy(notes = value(name, inline))
            "--help", "-h" -> o.copy(help = true)
            "--version" -> o.copy(version = true)
            "--check-update" -> o.copy(checkUpdate = true)
            else -> throw ScoopsException("unknown option $raw. See scoops --help.")
        }
        i++
    }
    if (o.all && o.flavors != null) throw ScoopsException("use --flavors or --all, not both")
    if (o.history && (o.all || o.list || o.dryRun)) throw ScoopsException("--history works on its own, with --project, --flavors or --json")
    if (o.notes != null && (o.list || o.history)) throw ScoopsException("--notes goes with a build, not with --list or --history")
    if (o.json && o.dryRun) throw ScoopsException("--json works with a build or --list, not with --dry-run")
    return o
}

/** Parses an interactive answer: numbers (1-based), names, or `all`. */
fun parseFlavorAnswer(answer: String, flavors: List<String>): List<String> {
    val tokens = answer.split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() }
    if (tokens.any { it.equals("all", ignoreCase = true) }) return flavors
    val picked = tokens.map { t ->
        t.toIntOrNull()?.let { n -> flavors.getOrNull(n - 1) ?: throw ScoopsException("no flavor number $n") }
            ?: flavors.firstOrNull { it == t } ?: throw ScoopsException("unknown flavor(s): $t. Run scoops --list to see them.")
    }
    if (picked.isEmpty()) throw ScoopsException("no flavors selected")
    return picked.distinct()
}

fun main(args: Array<String>) {
    exitProcess(runCli(args.toList(), CliIo()))
}

/** Runs the CLI and returns the exit code. */
fun runCli(args: List<String>, io: CliIo): Int = try {
    cli(args, io)
} catch (e: ScoopsException) {
    io.err.println("error: ${e.message}")
    1
} catch (e: Exception) {
    io.err.println("error: ${e.message ?: e.javaClass.simpleName}")
    1
}

private fun cli(args: List<String>, io: CliIo): Int {
    val opts = parseCliArgs(args)
    if (opts.help) { io.out.println(CLI_HELP); return 0 }
    if (opts.version) { io.out.println("scoops ${ScoopsVersion.current}"); return 0 }
    if (opts.checkUpdate) {
        val update = checkForUpdate(ScoopsVersion.current, io.http)
        io.out.println(
            if (update != null) "Scoops ${update.latest} is available: ${update.downloadUrl}"
            else "Scoops is up to date (${ScoopsVersion.current})"
        )
        return 0
    }
    // With --json, stdout carries only the JSON; progress and Gradle output go to stderr.
    val out = if (opts.json) io.err else io.out

    // 1. Project, JDK, SDK, keys, git.
    val project = AndroidProject.open(resolveUserPath(opts.project ?: ".", File(".").absoluteFile, io.home))
    if (opts.history) return printHistory(project, opts, io)
    // Read the release notes before anything slow, so a wrong path fails fast.
    val notes = opts.notes?.let { path ->
        val f = resolveUserPath(path, File(".").absoluteFile, io.home)
        if (!f.isFile) throw ScoopsException("release notes file not found: $f")
        f.readText(Charsets.UTF_8)
    }
    if (notes != null && notesTooLong(notes)) {
        out.println("warning: the release notes are ${notesLength(notes)} characters; Google Play allows $PLAY_NOTES_LIMIT")
    }
    val settings = Settings(io.settingsFile)
    val saved = settings.prefs(project.root)
    val config = project.config

    val jdk = checkJdk(project.root, config, opts.javaHome ?: settings.javaHomeFor(project.root), io.env, io.home)
    jdk.jdk?.let { out.println("JDK ${it.fullVersion} (${it.label}) at ${it.home}") }
    jdk.notes.forEach { out.println("note: $it") }
    jdk.warnings.forEach { out.println("warning: $it") }
    if (jdk.problems.isNotEmpty()) throw ScoopsException(jdk.problems.joinToString("; "))

    val sdk = androidSdkDir(project.root, io.env) ?: throw ScoopsException(SDK_NOT_FOUND)
    out.println("SDK ${sdk.dir} (from ${sdk.source})")

    val keys = keysSetup(project, opts.keys ?: saved.keysDir, io.env, gradleUserHome(io.env, io.home), io.home)
    val git = gitState(project.root, keys.keysDir?.takeIf { config.keystoresInKeysDir })
    git.state?.let { out.println(it.summary()) }
    git.note?.let { out.println("note: $it") }
    git.warnings.forEach { out.println("warning: $it") }

    val redactor = Redactor(loadSecrets(keys))
    val env = gradleEnvironment(jdk.jdk, io.env)

    // 2. Flavors.
    val scanLog = RunLog.open(project.name, "scan", redactor, dir = io.logDir)
    val flavors = try {
        out.println("Reading flavors...")
        discoverFlavors(project, env, null, { scanLog.line(it) })
    } finally {
        scanLog.close()
    }
    settings.setPrefs(project.root, settings.prefs(project.root).copy(cachedFlavors = flavors))
    settings.save()
    if (opts.list) {
        if (opts.json) io.out.println(JsonWriter().arr { flavors.forEach { value(null, it) } })
        else flavors.forEach(out::println)
        return 0
    }

    // 3. Selection.
    val selected: List<String> = when {
        opts.all -> flavors
        opts.flavors != null -> {
            val unknown = opts.flavors.filter { it !in flavors }
            if (unknown.isNotEmpty()) throw ScoopsException("unknown flavor(s): ${unknown.joinToString(", ")}. Run scoops --list to see them.")
            if (opts.flavors.isEmpty()) throw ScoopsException("no flavors selected")
            opts.flavors.distinct()
        }
        io.interactive -> {
            flavors.forEachIndexed { i, f -> out.println("%3d  %s".format(i + 1, f)) }
            out.print("Flavors to build (numbers, names or all): ")
            out.flush()
            parseFlavorAnswer(io.readLine() ?: "", flavors)
        }
        else -> throw ScoopsException("choose flavors with --flavors a,b or --all (no terminal to ask)")
    }
    val apk = opts.apk || !opts.aab
    val aab = opts.aab || !opts.apk
    val workers = opts.workers ?: 2

    // 4-6. Output, keys, preflight.
    val template = pickOutputTemplate(opts.output, saved.outputDir, config.outputDir)
    keys.keysDir?.let { out.println("Keys $it (from ${keys.source})") }
    val now = LocalDateTime.now()
    val pre = preflight(project, selected, template, keys, jdk, sdk, git, null, now, io.home)
    for (f in pre.flavors) {
        when {
            !f.ok -> out.println("FAIL ${f.flavor} ${f.problems.joinToString("; ")}")
            f.warnings.isNotEmpty() -> out.println("WARN ${f.flavor} ${f.warnings.joinToString("; ")}")
            else -> out.println("OK   ${f.flavor} alias=${f.alias} keystore=${f.keystoreName} out=${f.outputDir}")
        }
        if (!f.ok && f.warnings.isNotEmpty()) out.println("WARN ${f.flavor} ${f.warnings.joinToString("; ")}")
    }
    debuggableInGradle(project)?.let { out.println("WARN ${it.message()}. $DEBUGGABLE_HINT") }
    if (!pre.ok) throw ScoopsException("preflight failed, nothing was built")

    settings.rememberProject(project.root.path)
    settings.setPrefs(
        project.root,
        settings.prefs(project.root).copy(flavors = selected, apk = apk, aab = aab, workers = workers),
    )
    settings.save()

    val tasksByFlavor = selected.associateWith { flavorTasks(project, it, apk, aab) }
    val command = gradleCommand(project, tasksByFlavor.values.flatten(), workers, keys)
    out.println("$ ${displayCommand(command)}")
    if (opts.dryRun) return 0

    // Build.
    val log = RunLog.open(project.name, "build", redactor, dir = io.logDir)
    val lines = mutableListOf<String>()
    val progress = BuildProgress(tasksByFlavor, project.config.buildType)
    val exit = try {
        log.line("$ ${displayCommand(command)}")
        runProcess(project.root, command, env, null) { raw ->
            val line = redactor.redact(raw)
            lines += line
            out.println(line)
            log.line(line)
            progress.line(line)?.let { f -> "Scoops: ${progress.event(f)}".let { out.println(it); log.line(it) } }
        }
    } catch (e: ScoopsException) {
        log.close(); throw e
    }
    val succeeded = succeededFlavors(selected, tasksByFlavor, TaskOutcomes.parse(lines), exit)
    val result = copyOutputs(project, selected, apk, aab, succeeded, template, now, git.state, io.home) {
        out.println(it); log.line(it)
    }
    for ((flavor, files) in result.copied) {
        val v = result.versions[flavor]?.label()?.let { " $it" } ?: ""
        files.forEach { out.println("  $flavor$v: ${it.name}") }
    }
    val signing = signingFailures(lines, selected, project.config.buildType)
    val jvmTarget = jvmTargetMismatches(lines, selected, project.config.buildType)
    val hints = failureHints(lines, selected, project.config.buildType, jdk.jdk)
    for (flavor in result.failed) {
        out.println("$flavor: failed"); log.line("$flavor: failed")
        hints[flavor].orEmpty().forEach { out.println("  hint: $it"); log.line("  hint: $it") }
    }
    for (flavor in result.missing) { out.println("$flavor: no output found"); log.line("$flavor: no output found") }
    val notesFiles = if (notes == null) emptyMap() else {
        for (flavor in result.copied.keys.filter { it !in result.versionCodes() }) {
            out.println("$flavor: no versionCode found, release notes not written"); log.line("$flavor: no versionCode found, release notes not written")
        }
        writeReleaseNotes(project, result.versionCodes(), notes, io.home).onEach { (flavor, f) ->
            out.println("Release notes $flavor -> $f"); log.line("Release notes $flavor -> $f")
        }
    }
    log.close()
    out.println("Log: ${log.file}")
    if (opts.json) io.out.println(buildResultJson(project, selected, result, signing, git.state, log.file, notesFiles, jvmTarget.keys))
    return if (result.ok) 0 else 1
}

/**
 * The `--json` result: one entry per selected flavor, in order. Built flavors use the build record's
 * field names, plus absolute paths; file hashes stay in the build record (`record`).
 */
fun buildResultJson(
    project: AndroidProject,
    flavors: List<String>,
    result: CopyResult,
    signingFailures: Set<String>,
    git: GitState?,
    log: File,
    releaseNotes: Map<String, File> = emptyMap(),
    jvmTargetMismatches: Set<String> = emptySet(),
): String = JsonWriter().obj {
    value("scoopsVersion", ScoopsVersion.current)
    value("project", project.name)
    value("buildType", project.config.buildType)
    value("ok", result.ok)
    value("gitCommit", git?.commit)
    value("gitBranch", git?.branch)
    value("gitDirty", git?.let { it.dirtyFiles > 0 })
    value("log", log.absolutePath)
    arr("flavors") {
        for (flavor in flavors) obj {
            value("flavor", flavor)
            val dir = result.dirs[flavor]
            val files = result.copied[flavor]
            when {
                dir != null && files != null -> {
                    value("status", "built")
                    value("versionName", result.versions[flavor]?.versionName)
                    value("versionCode", result.versions[flavor]?.versionCode)
                    value("debuggable", flavor in result.debuggable)
                    value("outputDir", dir.absolutePath)
                    value("record", buildRecordFile(dir, flavor).absolutePath)
                    value("releaseNotes", releaseNotes[flavor]?.absolutePath)
                    arr("files") {
                        for (f in files) obj {
                            value("name", f.name)
                            value("path", f.absolutePath)
                            value("bytes", f.length())
                        }
                    }
                }
                flavor in result.missing -> value("status", "no-output")
                else -> {
                    value("status", "failed")
                    value("signingMismatch", flavor in signingFailures)
                    value("jvmTargetMismatch", flavor in jvmTargetMismatches)
                }
            }
        }
    }
}.toString()

/** `--history`: the project's builds, newest first. */
private fun printHistory(project: AndroidProject, opts: CliOptions, io: CliIo): Int {
    val entries = readHistory(project.root, project.name, io.home)
        .filter { opts.flavors == null || it.flavor in opts.flavors }
    if (opts.json) {
        io.out.println(if (entries.isEmpty()) "[]" else entries.joinToString(",\n", "[\n", "\n]") { it.json })
    } else if (entries.isEmpty()) {
        io.out.println("No builds recorded for ${project.name} yet.")
    } else {
        entries.forEach { io.out.println(it.summary()) }
    }
    return 0
}
