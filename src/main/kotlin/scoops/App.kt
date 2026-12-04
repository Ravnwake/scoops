package scoops

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.net.URI
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentLinkedQueue
import javax.swing.JFileChooser
import javax.swing.UIManager

/** `(title, start folder) -> chosen folder or null`. A parameter so the UI can render headless. */
typealias FolderPicker = (title: String, start: String?) -> String?

enum class Mark { OK, WARN, ERROR }

data class StatusLine(val text: String, val kind: Mark)

/** What a flavor row shows: its keystore mark and any messages under it. */
data class FlavorStatus(val mark: Mark?, val lines: List<StatusLine>)

private fun FlavorCheck.toStatus(verbose: Boolean): FlavorStatus {
    val mark = when {
        problems.isNotEmpty() -> Mark.ERROR
        warnings.isNotEmpty() -> Mark.WARN
        else -> Mark.OK
    }
    val lines = problems.map { StatusLine(it.capitalizeMessage(), Mark.ERROR) } +
        warnings.map { StatusLine(it.capitalizeMessage(), Mark.WARN) } +
        if (verbose && ok) listOf(StatusLine("OK, alias $alias, keystore $keystoreName", Mark.OK)) else emptyList()
    return FlavorStatus(mark, lines)
}

/** The folder "Open output folder" opens: a shared parent if there is one, else the first existing folder or ancestor. */
fun outputFolderToOpen(dirs: Collection<File>): File? {
    if (dirs.isEmpty()) return null
    val parents = dirs.map { it.parentFile }.distinct()
    val candidate = if (dirs.size > 1 && parents.size == 1) parents.single() else dirs.first()
    var f: File? = candidate
    while (f != null && !f.exists()) f = f.parentFile
    return f
}

/** All Compose state and actions of the desktop app. */
class AppState(
    private val scope: CoroutineScope,
    val settings: Settings = Settings(),
    private val home: File = userHome(),
    private val env: Map<String, String> = System.getenv(),
    private val http: (String) -> String? = { githubGet(it) },
    private val logDir: File = logsDir(home),
) {
    // Project
    var projectPath by mutableStateOf("")
    var project by mutableStateOf<AndroidProject?>(null); private set
    var projectError by mutableStateOf<String?>(null); private set
    var sdk by mutableStateOf<SdkInfo?>(null); private set
    var git by mutableStateOf<GitCheck?>(null); private set
    var recent by mutableStateOf(settings.recentProjects); private set

    // Flavors
    val flavors = mutableStateListOf<String>()
    val selected = mutableStateListOf<String>()
    val flavorStatus = mutableStateMapOf<String, FlavorStatus>()
    var filter by mutableStateOf("")
    var checkingKeystores by mutableStateOf(false); private set

    // Options
    var apk by mutableStateOf(true)
    var aab by mutableStateOf(true)
    var workersText by mutableStateOf("2")
    var outputDir by mutableStateOf("")
    var keysDir by mutableStateOf("")
    var keys by mutableStateOf<KeysSetup?>(null); private set
    var keysError by mutableStateOf<String?>(null); private set
    var keysFoundElsewhere by mutableStateOf<KeysSetup?>(null); private set
    var javaHome by mutableStateOf("")
    var jdkCheck by mutableStateOf<JdkCheck?>(null); private set
    var detectedJdks by mutableStateOf<List<JdkInfo>>(emptyList()); private set

    // Run state
    var busy by mutableStateOf(false); private set
    var status by mutableStateOf(""); private set
    var statusError by mutableStateOf(false); private set
    var lastLogFile by mutableStateOf<File?>(null); private set
    var outputFolders by mutableStateOf<List<File>>(emptyList()); private set
    val log = mutableStateListOf<String>()

    /** The open project's builds, newest first. */
    var history by mutableStateOf<List<HistoryEntry>>(emptyList()); private set
    val historyFolder: File get() = historyDir(home)

    /** Flavors of the last build that have a versionCode, so release notes can be written for them. */
    var builtVersionCodes by mutableStateOf<Map<String, String>>(emptyMap()); private set
    /** Flavors of the last build without a versionCode (no changelog file for them). */
    var builtWithoutCode by mutableStateOf<List<String>>(emptyList()); private set
    /** The release notes being edited, or null when the dialog is closed. */
    var notesDraft by mutableStateOf<NotesDraft?>(null); private set
    /** Set when Build finds the build type debuggable in the module's Gradle file: asks before building. */
    var debuggableWarning by mutableStateOf<DebuggableSetting?>(null); private set
    /** Where release notes are saved, for display (see [changelogPattern]). */
    val notesPattern: String get() = project?.let { changelogPattern(it, home) }.orEmpty()

    // Updates
    var update by mutableStateOf<UpdateInfo?>(null); private set
    var checkForUpdates by mutableStateOf(settings.checkForUpdates)
    var aboutCheckResult by mutableStateOf<String?>(null); private set

    /** The current long-running job, so tests can wait for it. */
    var job: Job? = null; private set
    var keystoreJob: Job? = null; private set

    private var cancellation: Cancellation? = null
    private val pending = ConcurrentLinkedQueue<String>()
    private val keystoreCache = KeystoreCheckCache()

    init {
        // Flush Gradle output to the screen every 100 ms, capped at 5000 lines.
        scope.launch {
            while (isActive) {
                delay(100)
                flushLog()
            }
        }
    }

    private fun flushLog() {
        if (pending.isEmpty()) return
        val batch = mutableListOf<String>()
        while (true) batch += pending.poll() ?: break
        log.addAll(batch)
        if (log.size > SCREEN_LOG_LINES) log.removeRange(0, log.size - SCREEN_LOG_LINES)
    }

    private fun logLine(line: String) {
        pending.add(line)
    }

    private fun setStatus(message: String, error: Boolean = false) {
        status = message.capitalizeMessage()
        statusError = error
    }

    val visibleFlavors: List<String>
        get() = if (filter.isBlank()) flavors else flavors.filter { it.contains(filter.trim(), ignoreCase = true) }

    val workers: Int? get() = workersText.toIntOrNull()?.takeIf { it > 0 }

    val outputTemplate: String get() = pickOutputTemplate(outputDir, project?.config?.outputDir)

    /** The template the output field falls back to, with where it comes from. */
    val outputPlaceholder: String
        get() = project?.config?.outputDir?.let { "$it (team default)" } ?: "$DEFAULT_OUTPUT_DIR (default)"

    val outputHelp: String
        get() {
            val p = project ?: return "Placeholders: $OUTPUT_PLACEHOLDERS"
            val flavor = selected.firstOrNull() ?: flavors.firstOrNull() ?: "<flavor>"
            val dir = resolveOutputDir(outputTemplate, p.root, p.config.buildType, flavor, LocalDateTime.now(), home, keepVersionPlaceholders = true)
            return "Files go to $dir. Placeholders: $OUTPUT_PLACEHOLDERS"
        }

    fun toggle(flavor: String) {
        if (flavor in selected) selected.remove(flavor) else selected.add(flavor)
    }

    fun selectAllVisible() {
        visibleFlavors.filter { it !in selected }.forEach(selected::add)
    }

    fun selectNoneVisible() {
        selected.removeAll(visibleFlavors.toSet())
    }

    /**
     * Runs [block] on the IO dispatcher while [busy] disables the inputs. Only one at a time.
     * Returns the job, or null when another run is going.
     */
    fun runBusy(label: String, block: suspend (Cancellation) -> Unit): Job? {
        if (busy) return null
        val c = Cancellation()
        cancellation = c
        busy = true
        setStatus(label)
        val j = scope.launch {
            try {
                withContext(Dispatchers.IO) { block(c) }
            } catch (e: ScoopsException) {
                if (c.cancelled) setStatus("Cancelled.") else setStatus(e.message ?: "failed", error = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Anything else would escape the job and close the app; show it instead.
                setStatus(e.message ?: e.javaClass.simpleName, error = true)
            } finally {
                flushLog()
                cancellation = null
                busy = false
            }
        }
        job = j
        return j
    }

    fun cancel() {
        cancellation?.cancel()
    }

    // ---------------------------------------------------------------- project

    fun start() {
        settings.recentProjects.firstOrNull()?.let { openProject(it) }
        settings.knownUpdate?.takeIf { isNewerVersion(it.latest, ScoopsVersion.current) && it.latest != settings.dismissedUpdate }
            ?.let { update = it }
        if (checkForUpdates && updateCheckDue(settings.lastUpdateCheck, System.currentTimeMillis())) {
            scope.launch { checkUpdatesNow(quiet = true) }
        }
    }

    suspend fun checkUpdatesNow(quiet: Boolean) {
        val info = withContext(Dispatchers.IO) { checkForUpdate(ScoopsVersion.current, http) }
        settings.lastUpdateCheck = System.currentTimeMillis()
        if (info != null) settings.knownUpdate = info
        runCatching { settings.save() }
        if (info != null && (!quiet || info.latest != settings.dismissedUpdate)) update = info
        if (!quiet) {
            aboutCheckResult = if (info != null) "Scoops ${info.latest} is available." else "Scoops is up to date (${ScoopsVersion.current}), or GitHub could not be reached."
        }
    }

    fun dismissUpdate() {
        update?.let { settings.dismissedUpdate = it.latest; runCatching { settings.save() } }
        update = null
    }

    fun setUpdateChecks(on: Boolean) {
        checkForUpdates = on
        settings.checkForUpdates = on
        runCatching { settings.save() }
    }

    fun openProject(path: String = projectPath): Job? {
        if (path.isBlank()) return null
        projectPath = path
        return runBusy("Opening project...") { c ->
            val p = try {
                AndroidProject.open(resolveUserPath(path, File(".").absoluteFile, home))
            } catch (e: ScoopsException) {
                project = null
                projectError = e.message?.capitalizeMessage()
                flavors.clear(); selected.clear(); flavorStatus.clear()
                history = emptyList()
                throw e
            }
            projectError = null
            project = p
            projectPath = p.root.path
            settings.rememberProject(p.root.path)
            recent = settings.recentProjects
            val prefs = settings.prefs(p.root)
            apk = prefs.apk; aab = prefs.aab; workersText = prefs.workers.toString()
            outputDir = prefs.outputDir; keysDir = prefs.keysDir; javaHome = prefs.javaHome
            settings.save()

            flavorStatus.clear()
            outputFolders = emptyList()
            builtVersionCodes = emptyMap(); builtWithoutCode = emptyList()
            loadHistory(p)
            detectedJdks = findJdks(jdkLocations(home, env))
            refreshJdk()
            sdk = androidSdkDir(p.root, env)
            refreshKeys()
            git = gitState(p.root, keys?.keysDir?.takeIf { p.config.keystoresInKeysDir })

            if (prefs.cachedFlavors.isNotEmpty()) {
                flavors.clear(); flavors.addAll(prefs.cachedFlavors)
                selected.clear(); selected.addAll(prefs.flavors.filter { it in flavors })
                setStatus("${flavors.size} flavors from the last scan. Use Refresh flavors if the project changed.")
                startKeystoreCheck()
            } else {
                selected.clear(); selected.addAll(prefs.flavors)
                scan(p, c)
            }
        }
    }

    fun refreshFlavors(): Job? {
        if (project == null) return openProject()
        val p = reloadProject() ?: return null
        return runBusy("Reading flavors...") { c ->
            scan(p, c)
            savePrefs()
        }
    }

    private fun scan(p: AndroidProject, c: Cancellation) {
        refreshJdk()
        val jdk = jdkCheck!!
        if (!jdk.ok) throw ScoopsException("JDK: " + jdk.problems.joinToString("; "))
        setStatus("Reading flavors (this can take a minute)...")
        val runLog = RunLog.open(p.name, "scan", Redactor(secrets()), dir = logDir)
        lastLogFile = runLog.file
        val found = try {
            discoverFlavors(p, gradleEnvironment(jdk.jdk, env), c, { runLog.line(it); logLine(it) })
        } finally {
            runLog.close()
        }
        val keep = selected.filter { it in found }
        flavors.clear(); flavors.addAll(found)
        selected.clear(); selected.addAll(keep)
        settings.setPrefs(p.root, settings.prefs(p.root).copy(cachedFlavors = found))
        settings.save()
        setStatus("Found ${found.size} flavors.")
        startKeystoreCheck()
    }

    private fun secrets(): List<String> = keys?.let { runCatching { loadSecrets(it) }.getOrNull() } ?: emptyList()

    /** Re-runs the JDK check (no Gradle run). */
    fun refreshJdk() {
        val p = project ?: return
        jdkCheck = try {
            checkJdk(p.root, p.config, javaHome.ifBlank { settings.javaHome }, env, home) { detectedJdks }
        } catch (e: ScoopsException) {
            JdkCheck(null, "", null, null, listOf(e.message ?: "JDK check failed"), emptyList(), emptyList())
        }
    }

    fun onJavaHomeChange(value: String) {
        javaHome = value
        refreshJdk()
    }

    fun refreshKeys() {
        val p = project ?: return
        try {
            keys = keysSetup(p, keysDir, env, gradleUserHome(env, home), home)
            keysError = null
        } catch (e: ScoopsException) {
            keys = null
            keysError = e.message?.capitalizeMessage()
        }
        keysFoundElsewhere = runCatching { keysSetup(p, null, env, gradleUserHome(env, home), home) }.getOrNull()
            ?.takeIf { it.keysDir != null }
    }

    fun onKeysDirChange(value: String) {
        keysDir = value
        refreshKeys()
        startKeystoreCheck()
    }

    /** The **Check keystores** button: every flavor, selected or not, without the cache, summed up in the status. */
    fun checkKeystores(): Job? = startKeystoreCheck(clearCache = true, report = true)

    /**
     * Checks every flavor's keystore in the background (through the cache). Does not block the inputs.
     * With [report], the status sums up the result, so a click always gets an answer.
     */
    fun startKeystoreCheck(clearCache: Boolean = false, report: Boolean = false): Job? {
        val p = project ?: return null
        val list = flavors.toList()
        if (clearCache) keystoreCache.clear()
        keystoreJob?.cancel()
        val k = keys
        if (k == null || list.isEmpty()) {
            list.forEach { flavorStatus.remove(it) }
            return null
        }
        checkingKeystores = true
        val j = scope.launch {
            try {
                val checks = withContext(Dispatchers.IO) {
                    checkFlavors(p, list, outputTemplate, LocalDateTime.now(), k, keystoreCache, home, checkOutput = false)
                }
                for (c in checks) flavorStatus[c.flavor] = c.toStatus(verbose = false)
                if (report) {
                    val problems = checks.count { it.problems.isNotEmpty() }
                    val warnings = checks.count { it.problems.isEmpty() && it.warnings.isNotEmpty() }
                    val parts = listOfNotNull(
                        "${checks.size - problems - warnings} OK",
                        warnings.takeIf { it > 0 }?.let { "$it with a warning" },
                        problems.takeIf { it > 0 }?.let { "$it with a problem" },
                    )
                    val result = if (problems + warnings == 0) "all OK" else parts.joinToString(", ")
                    setStatus("Checked ${checks.size} keystore(s): $result.", error = problems > 0)
                }
            } catch (e: CancellationException) {
                throw e // replaced by a newer check, which reports instead
            } catch (e: Exception) {
                // Quietly in the background: a broken keystores file shows up again on Check only / Build.
                if (report) setStatus("Keystore check failed: ${e.message ?: e.javaClass.simpleName}", error = true)
            } finally {
                if (keystoreJob === coroutineContext[Job]) checkingKeystores = false
            }
        }
        keystoreJob = j
        return j
    }

    fun savePrefs() {
        val p = project ?: return
        settings.setPrefs(
            p.root,
            ProjectPrefs(
                flavors = selected.toList(), apk = apk, aab = aab, workers = workers ?: 2,
                outputDir = outputDir, keysDir = keysDir, javaHome = javaHome, cachedFlavors = flavors.toList(),
            ),
        )
        runCatching { settings.save() }
    }

    // ---------------------------------------------------------------- check and build

    private fun validate(): String? = when {
        project == null -> "Open an Android project first."
        selected.isEmpty() -> "Select at least one flavor."
        !apk && !aab -> "Choose APK, AAB or both."
        workers == null -> "Gradle workers must be a number greater than 0."
        else -> null
    }

    private fun selectedInOrder(): List<String> = flavors.filter { it in selected }

    private fun runPreflight(p: AndroidProject): Preflight {
        refreshJdk()
        sdk = androidSdkDir(p.root, env)
        refreshKeys()
        val k = keys ?: throw ScoopsException(keysError ?: "release keys folder problem")
        git = gitState(p.root, k.keysDir?.takeIf { p.config.keystoresInKeysDir })
        val pre = preflight(p, selectedInOrder(), outputTemplate, k, jdkCheck!!, sdk, git, keystoreCache, LocalDateTime.now(), home)
        for (c in pre.flavors) flavorStatus[c.flavor] = c.toStatus(verbose = true)
        return pre
    }

    /**
     * Reads `scoops.properties` again (and re-checks the project folder), so edits apply on the next Check only,
     * Build or Refresh flavors without reopening the project. Null, with the error in the status, if it no
     * longer opens.
     */
    private fun reloadProject(): AndroidProject? {
        val p = project ?: return null
        val fresh = try {
            AndroidProject.open(p.root)
        } catch (e: ScoopsException) {
            setStatus(e.message?.capitalizeMessage() ?: "The project could not be opened.", error = true)
            return null
        }
        if (fresh.config != p.config) {
            project = fresh
            logLine("$CONFIG_FILE changed, reloaded.")
        }
        return project
    }

    fun check(): Job? {
        validate()?.let { setStatus(it, error = true); return null }
        val p = reloadProject() ?: return null
        savePrefs()
        return runBusy("Checking...") {
            val pre = runPreflight(p)
            val tasks = gradleTasks(p, selectedInOrder(), apk, aab)
            logLine("$ " + displayCommand(gradleCommand(p, tasks, workers!!, pre.keys)))
            if (!pre.ok) throw ScoopsException(pre.blockers().joinToString(" · "))
            val debuggable = debuggableInGradle(p)?.message()
            debuggable?.let { logLine("Warning: $it. $DEBUGGABLE_HINT") }
            setStatus("Ready to build ${pre.flavors.size} flavor(s)." + (debuggable?.let { " Warning: $it." } ?: ""))
        }
    }

    /** Builds the selected flavors; first asks via [debuggableWarning] unless [debuggableConfirmed]. */
    fun build(debuggableConfirmed: Boolean = false): Job? {
        validate()?.let { setStatus(it, error = true); return null }
        val p = reloadProject() ?: return null
        if (!debuggableConfirmed) debuggableInGradle(p)?.let { debuggableWarning = it; return null }
        savePrefs()
        return runBusy("Checking before the build...") { c ->
            val pre = runPreflight(p)
            if (!pre.ok) throw ScoopsException(pre.blockers().joinToString(" · "))
            val chosen = selectedInOrder()
            val tasksByFlavor = chosen.associateWith { flavorTasks(p, it, apk, aab) }
            val command = gradleCommand(p, tasksByFlavor.values.flatten(), workers!!, pre.keys)
            val redactor = Redactor(loadSecrets(pre.keys))
            val runLog = RunLog.open(p.name, "build", redactor, dir = logDir)
            lastLogFile = runLog.file
            val gradleLines = mutableListOf<String>()
            val now = LocalDateTime.now()
            try {
                val shown = "$ " + displayCommand(command)
                logLine(shown); runLog.line(shown)
                val progress = BuildProgress(tasksByFlavor, p.config.buildType)
                setStatus("Building... ${progress.summary()}")
                val exit = runProcess(p.root, command, gradleEnvironment(pre.jdk.jdk, env), c) { raw ->
                    val line = redactor.redact(raw)
                    gradleLines += line
                    logLine(line)
                    runLog.line(line)
                    progress.line(line)?.let { f ->
                        val event = "Scoops: ${progress.event(f)}"
                        logLine(event); runLog.line(event)
                        setStatus("Building... ${progress.summary()}")
                    }
                }
                val succeeded = succeededFlavors(chosen, tasksByFlavor, TaskOutcomes.parse(gradleLines), exit)
                val result = copyOutputs(p, chosen, apk, aab, succeeded, outputTemplate, now, git?.state, home) {
                    logLine(it); runLog.line(it)
                }
                val hints = failureHints(gradleLines, chosen, p.config.buildType, pre.jdk.jdk)
                for (f in result.failed) {
                    val hint = hints[f].orEmpty()
                    flavorStatus[f] = FlavorStatus(Mark.ERROR, listOf(StatusLine("Build failed. See the log.", Mark.ERROR)) + hint.map { StatusLine(it, Mark.WARN) })
                    hint.forEach { logLine("$f: hint: $it"); runLog.line("$f: hint: $it") }
                }
                for (f in result.missing) flavorStatus[f] = FlavorStatus(Mark.ERROR, listOf(StatusLine("No output found.", Mark.ERROR)))
                for (f in result.debuggable) flavorStatus[f] = FlavorStatus(Mark.WARN, listOf(StatusLine("Built, but debuggable. $DEBUGGABLE_HINT", Mark.WARN)))
                val debuggableNote = result.debuggable.takeIf { it.isNotEmpty() }?.let { " Debuggable: ${it.joinToString(", ")}." } ?: ""
                outputFolders = result.dirs.values.toList()
                builtVersionCodes = result.versionCodes()
                builtWithoutCode = result.copied.keys.filter { it !in builtVersionCodes }
                loadHistory(p)
                if (result.failed.isEmpty() && result.missing.isEmpty()) {
                    setStatus("Done. Copied ${result.fileCount} file(s).$debuggableNote")
                } else {
                    val parts = listOfNotNull(
                        result.failed.takeIf { it.isNotEmpty() }?.let { "failed: ${it.joinToString(", ")}" },
                        result.missing.takeIf { it.isNotEmpty() }?.let { "no output: ${it.joinToString(", ")}" },
                    )
                    setStatus(parts.joinToString(". ") + ". Copied ${result.fileCount} file(s).$debuggableNote", error = true)
                }
            } finally {
                runLog.close()
            }
        }
    }

    fun buildAnyway(): Job? {
        debuggableWarning = null
        return build(debuggableConfirmed = true)
    }

    fun closeDebuggableWarning() {
        debuggableWarning = null
    }

    // ---------------------------------------------------------------- release notes

    /** Opens the notes for the last build: the saved ones if there are any (unless [fromGit]), else a git draft. */
    fun openReleaseNotes(fromGit: Boolean = false): Job? {
        val p = project ?: return null
        val codes = builtVersionCodes.takeIf { it.isNotEmpty() } ?: return null
        return runBusy("Drafting release notes...") {
            val saved = if (fromGit) null else savedReleaseNotes(p, codes, home)
            notesDraft = saved?.let { NotesDraft(it, "Saved release notes") } ?: draftReleaseNotes(p.root, codes.keys, history)
            setStatus("")
        }
    }

    fun saveReleaseNotes(text: String): Job? {
        val p = project ?: return null
        val codes = builtVersionCodes
        return runBusy("Saving release notes...") {
            val files = writeReleaseNotes(p, codes, text, home)
            files.forEach { (flavor, f) -> logLine("Release notes $flavor -> $f") }
            notesDraft = null
            setStatus("Release notes saved for ${files.size} flavor(s).")
        }
    }

    fun closeReleaseNotes() {
        notesDraft = null
    }

    private fun loadHistory(p: AndroidProject) {
        history = runCatching { readHistory(p.root, p.name, home) }.getOrDefault(emptyList())
    }

    fun shutdown() {
        cancel()
        savePrefs()
    }

    fun outputFolderToOpen(): File? = outputFolderToOpen(outputFolders)
}

// ---------------------------------------------------------------- desktop helpers

fun openWithDesktop(file: File) {
    runCatching { if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(file) }
}

fun browse(url: String) {
    runCatching { if (Desktop.isDesktopSupported()) Desktop.getDesktop().browse(URI(url)) }
}

/** A native-looking folder chooser: FileDialog on macOS, JFileChooser with the system look elsewhere. */
fun chooseFolder(owner: Frame?, title: String, start: String?): String? {
    if (isMac) {
        val old = System.getProperty("apple.awt.fileDialogForDirectories")
        System.setProperty("apple.awt.fileDialogForDirectories", "true")
        try {
            val d = FileDialog(owner, title, FileDialog.LOAD)
            start?.takeIf { File(it).isDirectory }?.let { d.directory = it }
            d.isVisible = true
            val dir = d.directory ?: return null
            val name = d.file ?: return null
            return File(dir, name).path
        } finally {
            if (old == null) System.clearProperty("apple.awt.fileDialogForDirectories")
            else System.setProperty("apple.awt.fileDialogForDirectories", old)
        }
    }
    runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) }
    val chooser = JFileChooser(start?.takeIf { File(it).isDirectory })
    chooser.dialogTitle = title
    chooser.fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
    return if (chooser.showOpenDialog(owner) == JFileChooser.APPROVE_OPTION) chooser.selectedFile.path else null
}

fun loadAppIcon(): ImageBitmap? = runCatching {
    val bytes = AppState::class.java.getResourceAsStream("/scoops/icon.png")!!.use { it.readBytes() }
    org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()
}.getOrNull()

fun main() = application {
    val scope = rememberCoroutineScope()
    val state = remember { AppState(scope) }
    val icon = remember { loadAppIcon()?.let { BitmapPainter(it) } }
    LaunchedEffect(Unit) { state.start() }
    Window(
        onCloseRequest = { state.shutdown(); exitApplication() },
        title = "Scoops ${ScoopsVersion.current}",
        icon = icon,
        state = rememberWindowState(size = DpSize(1150.dp, 800.dp)),
    ) {
        ScoopsTheme {
            App(state) { title, start -> chooseFolder(window, title, start) }
        }
    }
}

// ---------------------------------------------------------------- UI

private val ControlHeight = 40.dp
private val ControlShape = RoundedCornerShape(6.dp)

@Composable
fun PrimaryButton(text: String, enabled: Boolean = true, onClick: () -> Unit) =
    Button(onClick, Modifier.height(ControlHeight), enabled = enabled, shape = ControlShape,
        contentPadding = PaddingValues(horizontal = 16.dp)) { Text(text, maxLines = 1) }

@Composable
fun SecondaryButton(text: String, enabled: Boolean = true, trailingIcon: ImageVector? = null, onClick: () -> Unit) =
    OutlinedButton(onClick, Modifier.height(ControlHeight), enabled = enabled, shape = ControlShape,
        contentPadding = PaddingValues(start = 16.dp, end = if (trailingIcon != null) 8.dp else 16.dp)) {
        Text(text, maxLines = 1)
        trailingIcon?.let { Icon(it, contentDescription = null, Modifier.size(20.dp)) }
    }

@Composable
fun QuietButton(text: String, enabled: Boolean = true, onClick: () -> Unit) =
    TextButton(onClick, Modifier.height(ControlHeight), enabled = enabled, shape = ControlShape,
        border = ButtonDefaults.outlinedButtonBorder(enabled),
        contentPadding = PaddingValues(horizontal = 10.dp)) { Text(text, maxLines = 1) }

/** A 40dp text field with its label above the box. */
@Composable
fun CompactField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    enabled: Boolean = true,
    isError: Boolean = false,
    onEnter: (() -> Unit)? = null,
) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 4.dp))
        val interaction = remember { MutableInteractionSource() }
        val colors = OutlinedTextFieldDefaults.colors()
        val textStyle = MaterialTheme.typography.bodyMedium.copy(
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
        )
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = true,
            textStyle = textStyle,
            interactionSource = interaction,
            cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
            modifier = Modifier.fillMaxWidth().height(ControlHeight).let { m ->
                if (onEnter == null) m else m.onPreviewKeyEvent { e ->
                    if (e.type == KeyEventType.KeyDown && (e.key == Key.Enter || e.key == Key.NumPadEnter)) { onEnter(); true } else false
                }
            },
            decorationBox = { inner ->
                OutlinedTextFieldDefaults.DecorationBox(
                    value = value,
                    innerTextField = inner,
                    enabled = enabled,
                    singleLine = true,
                    visualTransformation = androidx.compose.ui.text.input.VisualTransformation.None,
                    interactionSource = interaction,
                    isError = isError,
                    placeholder = placeholder?.let { { Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
                    colors = colors,
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    container = {
                        OutlinedTextFieldDefaults.Container(
                            enabled = enabled, isError = isError, interactionSource = interaction,
                            colors = colors, shape = ControlShape,
                        )
                    },
                )
            },
        )
    }
}

@Composable
private fun Helper(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = color, modifier = Modifier.padding(top = 4.dp))
}

private fun markColor(mark: Mark, error: Color) = when (mark) {
    Mark.OK -> StatusColors.ok
    Mark.WARN -> StatusColors.warning
    Mark.ERROR -> error
}

private fun markIcon(mark: Mark): ImageVector = when (mark) {
    Mark.OK -> Icons.Default.Check
    Mark.WARN -> Icons.Default.Warning
    Mark.ERROR -> Icons.Default.Close
}

@Composable
fun App(state: AppState, pickFolder: FolderPicker) {
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize()) {
                state.update?.let { UpdateBar(state, it) }
                Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ProjectRow(state, pickFolder)
                    OutputRow(state, pickFolder)
                    if (state.project?.config?.keysDirProperty != null) KeysRow(state, pickFolder)
                    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        FlavorsCard(state, Modifier.weight(0.42f).fillMaxHeight())
                        Column(Modifier.weight(0.58f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            OptionsRow(state)
                            JdkRow(state)
                            ActionsRow(state)
                            StatusLine(state)
                            LogView(state, Modifier.fillMaxWidth().weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UpdateBar(state: AppState, info: UpdateInfo) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = 16.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Scoops ${info.latest} is available.", color = MaterialTheme.colorScheme.onSecondaryContainer,
            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        QuietButton("Download") { browse(info.downloadUrl) }
        QuietButton("Dismiss") { state.dismissUpdate() }
    }
}

@Composable
private fun ProjectRow(state: AppState, pickFolder: FolderPicker) {
    var recentOpen by remember { mutableStateOf(false) }
    var aboutOpen by remember { mutableStateOf(false) }
    val enabled = !state.busy
    Column {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CompactField(state.projectPath, { state.projectPath = it }, "Android project (press Enter to open)",
                Modifier.weight(1f), enabled = enabled, isError = state.projectError != null,
                onEnter = { state.openProject() })
            Box {
                SecondaryButton("Recent", enabled = enabled && state.recent.isNotEmpty(), Icons.Default.ArrowDropDown) { recentOpen = true }
                DropdownMenu(recentOpen, onDismissRequest = { recentOpen = false }) {
                    for (path in state.recent) {
                        DropdownMenuItem(text = { Text(path, style = MaterialTheme.typography.bodyMedium) },
                            onClick = { recentOpen = false; state.openProject(path) })
                    }
                }
            }
            SecondaryButton("Browse...", enabled = enabled) {
                pickFolder("Choose the Android project", state.projectPath.ifBlank { null })?.let { state.openProject(it) }
            }
            PrimaryButton("Refresh flavors", enabled = enabled && state.projectPath.isNotBlank()) { state.refreshFlavors() }
            QuietButton("About") { aboutOpen = true }
        }
        val error = MaterialTheme.colorScheme.error
        when {
            state.projectError != null -> Helper(state.projectError!!, error)
            state.project != null -> {
                val p = state.project!!
                Row {
                    Helper("Module ${p.modulePath}, build type ${p.config.buildType} · ")
                    val sdk = state.sdk
                    if (sdk != null) Helper("SDK ${sdk.dir}") else Helper(SDK_NOT_FOUND, error)
                    state.git?.state?.let { Helper(" · " + it.summary()) }
                }
                val gitWarnings = state.git?.warnings.orEmpty()
                if (gitWarnings.isNotEmpty()) Helper(gitWarnings.joinToString(" · ") { it.capitalizeMessage() }, StatusColors.warning)
            }
            else -> Helper("Open an Android project that has a scoops.properties file in its root.")
        }
    }
    if (aboutOpen) AboutDialog(state) { aboutOpen = false }
}

@Composable
private fun OutputRow(state: AppState, pickFolder: FolderPicker) {
    val enabled = !state.busy
    Column {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CompactField(state.outputDir, { state.outputDir = it }, "Output folder", Modifier.weight(1f),
                placeholder = state.outputPlaceholder, enabled = enabled)
            SecondaryButton("Browse...", enabled = enabled) {
                pickFolder("Choose the output folder", state.outputDir.ifBlank { state.project?.root?.path })?.let { state.outputDir = it }
            }
            QuietButton("Use default", enabled = enabled && state.outputDir.isNotEmpty()) { state.outputDir = "" }
        }
        Helper(state.outputHelp)
    }
}

@Composable
private fun KeysRow(state: AppState, pickFolder: FolderPicker) {
    val enabled = !state.busy
    val p = state.project ?: return
    val prop = p.config.keysDirProperty ?: return
    val elsewhere = state.keysFoundElsewhere
    Column {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CompactField(state.keysDir, { state.onKeysDirChange(it) }, "Release keys folder", Modifier.weight(1f),
                placeholder = elsewhere?.let { "${it.keysDir} (from ${it.source})" }, enabled = enabled,
                isError = state.keysError != null)
            SecondaryButton("Browse...", enabled = enabled) {
                pickFolder("Choose the release keys folder", state.keysDir.ifBlank { null })?.let { state.onKeysDirChange(it) }
            }
            QuietButton("Clear", enabled = enabled && state.keysDir.isNotEmpty()) { state.onKeysDirChange("") }
        }
        val k = state.keys
        val passed = "Passed to Gradle as -P$prop=<folder>."
        when {
            state.keysError != null -> Helper(state.keysError!!, MaterialTheme.colorScheme.error)
            k?.keysDir != null -> Helper("Using ${k.keysDir} from ${k.source}. $passed")
            else -> Helper("No release keys folder found, so the project's own keystores are used. $passed")
        }
    }
}

@Composable
private fun FlavorsCard(state: AppState, modifier: Modifier) {
    val enabled = !state.busy
    OutlinedCard(modifier, shape = ControlShape) {
        Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Flavors (${state.selected.size} of ${state.flavors.size} selected)",
                    style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                QuietButton("All", enabled = enabled) { state.selectAllVisible() }
                QuietButton("None", enabled = enabled) { state.selectNoneVisible() }
                QuietButton("Check keystores", enabled = enabled && state.flavors.isNotEmpty()) { state.checkKeystores() }
            }
            CompactField(state.filter, { state.filter = it }, "Filter flavors", Modifier.fillMaxWidth())
            val listState = rememberLazyListState()
            Box(Modifier.fillMaxWidth().weight(1f)) {
                LazyColumn(Modifier.fillMaxSize().padding(end = 10.dp), state = listState, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    items(state.visibleFlavors, key = { it }) { flavor -> FlavorRow(state, flavor, enabled) }
                }
                VerticalScrollbar(rememberScrollbarAdapter(listState), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
    }
}

@Composable
private fun FlavorRow(state: AppState, flavor: String, enabled: Boolean) {
    val selected = flavor in state.selected
    val status = state.flavorStatus[flavor]
    val error = MaterialTheme.colorScheme.error
    Column(
        Modifier.fillMaxWidth()
            .background(if (selected) StatusColors.selectedRow else Color.Transparent, ControlShape)
            .clickable(enabled = enabled) { state.toggle(flavor) }
            .padding(horizontal = 6.dp, vertical = 4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(selected, { state.toggle(flavor) }, enabled = enabled)
            Text(flavor, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 8.dp).weight(1f))
            status?.mark?.let {
                Icon(markIcon(it), contentDescription = it.name.lowercase(), Modifier.padding(end = 4.dp).size(18.dp), tint = markColor(it, error))
            }
        }
        status?.lines?.forEach { line ->
            Text(line.text, style = MaterialTheme.typography.bodySmall, color = markColor(line.kind, error),
                modifier = Modifier.padding(start = 32.dp))
        }
    }
}

@Composable
private fun OptionsRow(state: AppState) {
    val enabled = !state.busy
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        LabeledCheckbox("APK", state.apk, enabled) { state.apk = it }
        LabeledCheckbox("AAB (bundle)", state.aab, enabled) { state.aab = it }
        CompactField(state.workersText, { v -> state.workersText = v.filter(Char::isDigit).take(3) }, "Gradle workers",
            Modifier.width(150.dp), enabled = enabled, isError = state.workers == null)
    }
}

@Composable
private fun LabeledCheckbox(text: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.height(ControlHeight).clickable(enabled = enabled) { onChange(!checked) }.padding(end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked, onChange, enabled = enabled)
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 6.dp))
    }
}

@Composable
private fun JdkRow(state: AppState) {
    val enabled = !state.busy
    var detectedOpen by remember { mutableStateOf(false) }
    Column {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CompactField(state.javaHome, { state.onJavaHomeChange(it) }, "JDK for Gradle (leave empty to auto-detect)",
                Modifier.weight(1f), enabled = enabled, isError = state.jdkCheck?.problems?.isNotEmpty() == true)
            Box {
                SecondaryButton("Detected", enabled = enabled && state.detectedJdks.isNotEmpty(), Icons.Default.ArrowDropDown) { detectedOpen = true }
                DropdownMenu(detectedOpen, onDismissRequest = { detectedOpen = false }) {
                    for (jdk in state.detectedJdks) {
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text("${jdk.fullVersion} · ${jdk.label}", style = MaterialTheme.typography.bodyMedium)
                                    Text(jdk.home.path, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            },
                            onClick = { detectedOpen = false; state.onJavaHomeChange(jdk.home.path) },
                        )
                    }
                }
            }
            QuietButton("Use default", enabled = enabled && state.javaHome.isNotEmpty()) { state.onJavaHomeChange("") }
        }
        val c = state.jdkCheck
        if (c != null) {
            if (c.problems.isNotEmpty()) {
                Helper(c.problems.joinToString(" · ") { it.capitalizeMessage() }, MaterialTheme.colorScheme.error)
            } else if (c.jdk != null) {
                val asks = c.required?.let { " Project asks for $it (${c.requiredSource})." } ?: ""
                Helper("Using JDK ${c.jdk.fullVersion} (${c.jdk.label}).$asks")
            }
            c.notes.forEach { Helper(it.capitalizeMessage()) }
            c.warnings.forEach { Helper(it.capitalizeMessage(), StatusColors.warning) }
        }
    }
}

@Composable
private fun ActionsRow(state: AppState) {
    val enabled = !state.busy
    var historyOpen by remember { mutableStateOf(false) }
    // Two groups, at both ends; on a narrow window the second wraps below instead of squeezing.
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PrimaryButton("Build ${state.selected.size} flavor(s)", enabled = enabled && state.project != null) { state.build() }
            SecondaryButton("Check only", enabled = enabled && state.project != null) { state.check() }
            SecondaryButton("Cancel", enabled = state.busy) { state.cancel() }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuietButton("Release notes", enabled = enabled && state.builtVersionCodes.isNotEmpty()) { state.openReleaseNotes() }
            QuietButton("History", enabled = state.project != null) { historyOpen = true }
            QuietButton("Open output folder", enabled = state.outputFolders.isNotEmpty()) {
                state.outputFolderToOpen()?.let(::openWithDesktop)
            }
        }
    }
    if (historyOpen) HistoryDialog(state) { historyOpen = false }
    state.notesDraft?.let { ReleaseNotesDialog(state, it) }
    state.debuggableWarning?.let { DebuggableDialog(state, it) }
}

@Composable
private fun DebuggableDialog(state: AppState, setting: DebuggableSetting) {
    AlertDialog(
        onDismissRequest = { state.closeDebuggableWarning() },
        confirmButton = { PrimaryButton("Cancel") { state.closeDebuggableWarning() } },
        dismissButton = { SecondaryButton("Build anyway") { state.buildAnyway() } },
        title = { Text("Debuggable ${setting.buildType} build") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${setting.message()}. $DEBUGGABLE_HINT")
                Helper(setting.file.path)
            }
        },
    )
}

@Composable
private fun ReleaseNotesDialog(state: AppState, draft: NotesDraft) {
    var text by remember(draft) { mutableStateOf(draft.text) }
    val length = notesLength(text)
    val tooLong = length > PLAY_NOTES_LIMIT
    val error = MaterialTheme.colorScheme.error
    AlertDialog(
        onDismissRequest = { if (!state.busy) state.closeReleaseNotes() },
        confirmButton = { PrimaryButton("Save", enabled = !state.busy && text.isNotBlank()) { state.saveReleaseNotes(text) } },
        dismissButton = { QuietButton("Cancel", enabled = !state.busy) { state.closeReleaseNotes() } },
        title = { Text("Release notes") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) { Helper(draft.source + ". Edit before saving.") }
                    QuietButton("Draft from git", enabled = !state.busy) { state.openReleaseNotes(fromGit = true) }
                }
                OutlinedTextField(
                    text, { text = it }, Modifier.fillMaxWidth(), minLines = 8, maxLines = 12,
                    textStyle = MaterialTheme.typography.bodyMedium, isError = tooLong, shape = ControlShape,
                )
                Row {
                    if (tooLong) Helper("Google Play allows $PLAY_NOTES_LIMIT characters. Shorten the notes before uploading.", error)
                    Spacer(Modifier.weight(1f))
                    Helper("$length / $PLAY_NOTES_LIMIT", if (tooLong) error else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val targets = state.builtVersionCodes.entries.joinToString(", ") { (f, code) -> "$f ($code)" }
                Helper("Saved as ${state.notesPattern} for $targets.")
                if (state.project?.config?.fastlane == false) {
                    Helper("Using fastlane? Set fastlane=true in $CONFIG_FILE to save them in fastlane/metadata/android instead.")
                }
                if (state.builtWithoutCode.isNotEmpty()) {
                    Helper("No versionCode found for ${state.builtWithoutCode.joinToString(", ")}, so no notes are written for them.", StatusColors.warning)
                }
            }
        },
    )
}

/** Builds shown at first, and added by each "Show older". */
private const val HISTORY_PAGE = 20

@Composable
private fun HistoryDialog(state: AppState, onClose: () -> Unit) {
    var filter by remember { mutableStateOf("") }
    var limit by remember { mutableStateOf(HISTORY_PAGE) }
    val expanded = remember { mutableStateMapOf<String, Boolean>() }
    val builds = remember(state.history) { groupHistory(state.history) }
    val matching = remember(builds, filter) { filterHistory(builds, filter) }
    val shown = matching.take(limit)
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { QuietButton("Close", onClick = onClose) },
        title = { Text("Build history · ${state.project?.name ?: ""}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.history.isEmpty()) {
                    Text("Nothing built yet. Every flavor Scoops builds for this project is listed here.",
                        style = MaterialTheme.typography.bodyMedium)
                    return@Column
                }
                CompactField(filter, { filter = it }, "Filter by flavor, version, branch, commit or date", Modifier.fillMaxWidth())
                val listState = rememberLazyListState()
                Box(Modifier.fillMaxWidth().height(400.dp)) {
                    LazyColumn(Modifier.fillMaxSize().padding(end = 10.dp), state = listState, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        for (build in shown) {
                            if (build.entries.size == 1) {
                                item { Box(Modifier.padding(start = 18.dp)) { HistoryRow(build.entries.single()) } }
                                continue
                            }
                            // Expanded while filtering, so the matching flavors show; a click still collapses.
                            val open = expanded[build.key] ?: filter.isNotBlank()
                            item { HistoryBuildRow(build, open) { expanded[build.key] = !open } }
                            if (open) items(build.entries) { Box(Modifier.padding(start = 32.dp)) { HistoryRow(it, inBuild = true) } }
                        }
                        if (matching.size > shown.size) {
                            item { Box(Modifier.padding(start = 10.dp)) { QuietButton("Show older") { limit += HISTORY_PAGE } } }
                        }
                    }
                    VerticalScrollbar(rememberScrollbarAdapter(listState), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                }
                val count = if (filter.isBlank()) "Showing ${shown.size} of ${matching.size} builds"
                    else "${matching.size} of ${builds.size} builds match"
                Helper("$count. Stored in ${state.historyFolder.path}.")
            }
        },
    )
}

/** A build of several flavors: click to show or hide them. */
@Composable
private fun HistoryBuildRow(build: HistoryBuild, open: Boolean, onToggle: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (open) Icons.Default.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = if (open) "collapse" else "expand", Modifier.size(18.dp), tint = muted)
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${build.entries.size} flavors", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                build.version?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
            val details = listOfNotNull(
                build.builtAt?.format(HistoryEntry.SHOWN_TIME),
                build.gitCommit?.let { c -> listOfNotNull(build.gitBranch, c.take(7)).joinToString(" @ ") },
            )
            Text(details.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = muted)
            if (!open) {
                Text(build.entries.joinToString(", ") { it.flavor }, style = MaterialTheme.typography.bodySmall,
                    color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        // Only when one of the folders is still there: outputFolderToOpen would otherwise climb to a parent.
        val dir = remember(build) { if (build.outputDirs.any { it.isDirectory }) outputFolderToOpen(build.outputDirs) else null }
        if (dir != null) QuietButton("Open folder") { openWithDesktop(dir) }
        else Text("Folder gone", style = MaterialTheme.typography.bodySmall, color = muted, modifier = Modifier.padding(end = 10.dp))
    }
}

/** One flavor; inside a build ([inBuild]) without the time and commit the build row already shows. */
@Composable
private fun HistoryRow(entry: HistoryEntry, inBuild: Boolean = false) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(entry.flavor, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                entry.version?.label()?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
            val details = listOfNotNull(
                entry.builtAt?.format(HistoryEntry.SHOWN_TIME)?.takeUnless { inBuild },
                entry.gitCommit?.takeUnless { inBuild }?.let { c -> listOfNotNull(entry.gitBranch, c.take(7)).joinToString(" @ ") },
                "${entry.files.size} file(s)",
            )
            Text(details.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = muted)
        }
        val dir = entry.outputDir
        val exists = remember(dir) { dir?.isDirectory == true } // not a disk check on every redraw
        if (dir != null && exists) QuietButton("Open folder") { openWithDesktop(dir) }
        else Text("Folder gone", style = MaterialTheme.typography.bodySmall, color = muted, modifier = Modifier.padding(end = 10.dp))
    }
}

@Composable
private fun StatusLine(state: AppState) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (state.busy || state.checkingKeystores) {
            LinearProgressIndicator(
                Modifier.fillMaxWidth().height(4.dp),
                color = MaterialTheme.colorScheme.secondary,
                trackColor = MaterialTheme.colorScheme.secondaryContainer,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            val text = when {
                state.checkingKeystores && !state.busy && !state.statusError -> "Checking keystores..."
                else -> state.status
            }
            Text(text, style = MaterialTheme.typography.bodyMedium,
                color = if (state.statusError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f))
            val logFile = state.lastLogFile
            if (logFile != null && !state.busy) {
                QuietButton("Open log file") { openWithDesktop(logFile) }
            }
        }
    }
}

@Composable
private fun LogView(state: AppState, modifier: Modifier) {
    val listState = rememberLazyListState()
    LaunchedEffect(state.log.size) {
        if (state.log.isNotEmpty()) listState.scrollToItem(state.log.size - 1)
    }
    val style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant, ControlShape).padding(8.dp)) {
        SelectionContainer {
            LazyColumn(Modifier.fillMaxSize().padding(end = 10.dp), state = listState) {
                items(state.log) { line -> Text(line, style = style, softWrap = false) }
            }
        }
        VerticalScrollbar(rememberScrollbarAdapter(listState), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

@Composable
private fun AboutDialog(state: AppState, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { QuietButton("Close", onClick = onClose) },
        title = { Text("Scoops ${ScoopsVersion.current}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Builds many signed Android release flavors in one Gradle run.", style = MaterialTheme.typography.bodyMedium)
                Text("Free and open source under the MIT license.", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (WEBSITE_URL.isNotBlank()) QuietButton("Website") { browse(WEBSITE_URL) }
                    QuietButton("GitHub") { browse(GITHUB_URL) }
                    if (KOFI_NAME.isNotBlank()) QuietButton("Toss the raven a shiny") { browse("https://ko-fi.com/$KOFI_NAME") }
                }
                LabeledCheckbox("Check for updates automatically", state.checkForUpdates, true) { state.setUpdateChecks(it) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryButton("Check now") { scope.launch { state.checkUpdatesNow(quiet = false) } }
                    state.aboutCheckResult?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
                Text(NOT_SCOOP_NOTE, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
    )
}
