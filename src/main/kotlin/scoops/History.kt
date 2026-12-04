package scoops

import java.io.File
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter

/** `~/.scoops/history`: one `<project>.jsonl` per project, one JSON line per flavor build. */
fun historyDir(home: File = userHome()): File = File(File(home, ".scoops"), "history")

fun historyFile(projectName: String, home: File = userHome()): File =
    File(historyDir(home), "${safeFolderPart(projectName)}.jsonl")

/**
 * Appends one line for a built flavor. Kept apart from the output folders, which move or get deleted.
 * [buildId] is shared by every flavor of one build, so the lines can be grouped again.
 */
fun appendHistory(record: BuildRecord, outputDir: File, projectDir: File, home: File = userHome(), buildId: String? = null) {
    val f = historyFile(record.project, home)
    f.parentFile.mkdirs()
    f.appendText(historyLineJson(record, outputDir, projectDir, buildId) + "\n", Charsets.UTF_8)
}

data class HistoryEntry(
    val flavor: String,
    val version: FlavorVersion?,
    val builtAt: OffsetDateTime?,
    val gitCommit: String?,
    val gitBranch: String?,
    val outputDir: File?,
    val files: List<String>,
    /** The line as stored, for `--history --json`. */
    val json: String,
    /** Shared by the flavors of one build; null in lines written before Scoops 1.1.0. */
    val buildId: String? = null,
) {
    /** `2026-12-04 09:12  brandUK  2.3.1 (231)  main@0123abc  C:\out\brandUK` */
    fun summary(): String = listOfNotNull(
        builtAt?.format(SHOWN_TIME) ?: "?",
        flavor,
        version?.label()?.takeIf { it.isNotEmpty() },
        gitCommit?.let { c -> listOfNotNull(gitBranch, c.take(7)).joinToString("@") },
        outputDir?.path,
    ).joinToString("  ")

    companion object {
        val SHOWN_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    }
}

/** Parses one history line, or null for a broken one. */
fun parseHistoryLine(line: String): HistoryEntry? {
    val flavor = jsonScalar(line, "flavor") ?: return null
    val name = jsonScalar(line, "versionName")
    val code = jsonScalar(line, "versionCode")
    return HistoryEntry(
        flavor = flavor,
        version = if (name == null && code == null) null else FlavorVersion(name, code),
        builtAt = jsonScalar(line, "builtAt")?.let { runCatching { OffsetDateTime.parse(it) }.getOrNull() },
        gitCommit = jsonScalar(line, "gitCommit"),
        gitBranch = jsonScalar(line, "gitBranch"),
        outputDir = jsonScalar(line, "outputDir")?.let(::File),
        files = jsonStrings(line, "name"),
        json = line,
        buildId = jsonScalar(line, "buildId"),
    )
}

/** Lines without a build id belong to the same build when they share the commit and are this close together. */
private const val OLD_LINES_GAP_SECONDS = 300L

/** The flavors of one build run, sorted by flavor. */
data class HistoryBuild(val entries: List<HistoryEntry>) {
    private val first get() = entries.first()
    val builtAt: OffsetDateTime? get() = entries.mapNotNull { it.builtAt }.maxOrNull()
    val gitCommit: String? get() = first.gitCommit
    val gitBranch: String? get() = first.gitBranch

    /** `2.3.1 (231)` when every flavor has it, else null. */
    val version: String? get() = entries.map { it.version?.label().orEmpty() }.distinct().singleOrNull()?.ifEmpty { null }

    /** The folder holding the flavors' output folders (see [outputFolderToOpen]). */
    val outputDirs: List<File> get() = entries.mapNotNull { it.outputDir }

    /** Identifies the build in the history window, for remembering which builds are expanded. */
    val key: String get() = first.buildId ?: first.json
}

/**
 * Groups [entries] (newest first, as [readHistory] returns them) into builds, newest first. Lines with a
 * `buildId` group by it; older lines group when they share the git commit and were copied within a few
 * minutes of each other, which is how one build's flavors were written.
 */
fun groupHistory(entries: List<HistoryEntry>): List<HistoryBuild> {
    val groups = mutableListOf<MutableList<HistoryEntry>>()
    for (e in entries) {
        val prev = groups.lastOrNull()?.last()
        val same = prev != null && when {
            e.buildId != null || prev.buildId != null -> e.buildId == prev.buildId
            else -> e.gitCommit == prev.gitCommit && e.builtAt != null && prev.builtAt != null &&
                kotlin.math.abs(java.time.Duration.between(e.builtAt, prev.builtAt).seconds) <= OLD_LINES_GAP_SECONDS &&
                groups.last().none { it.flavor == e.flavor } // a quick rebuild of one flavor is a new build
        }
        if (same) groups.last() += e else groups += mutableListOf(e)
    }
    return groups.map { g -> HistoryBuild(g.sortedBy { it.flavor.lowercase() }) }
}

/**
 * Whether [query] matches: every word must appear in the flavor, version name or code, branch, commit or
 * build time (`2026-12-04 09:12`), ignoring case.
 */
fun HistoryEntry.matches(query: String): Boolean {
    val words = query.trim().split(Regex("""\s+""")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return true
    val fields = listOfNotNull(flavor, version?.versionName, version?.versionCode, gitBranch, gitCommit, builtAt?.format(HistoryEntry.SHOWN_TIME))
    return words.all { w -> fields.any { it.contains(w, ignoreCase = true) } }
}

/** The builds with only their flavors that match [query]; builds with none left out. */
fun filterHistory(builds: List<HistoryBuild>, query: String): List<HistoryBuild> =
    if (query.isBlank()) builds
    else builds.mapNotNull { b -> b.entries.filter { it.matches(query) }.takeIf { it.isNotEmpty() }?.let(::HistoryBuild) }

/**
 * The builds of the project in [projectDir], newest first. Lines written by another project folder
 * with the same name are skipped; broken lines too.
 */
fun readHistory(projectDir: File, projectName: String, home: File = userHome()): List<HistoryEntry> {
    val f = historyFile(projectName, home)
    if (!f.isFile) return emptyList()
    val dir = projectDir.absolutePath
    return f.readLines(Charsets.UTF_8)
        .filter { it.isNotBlank() && (jsonScalar(it, "projectDir") ?: dir) == dir }
        .mapNotNull(::parseHistoryLine)
        .reversed()
}
