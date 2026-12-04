package scoops

import java.io.File
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter

/** `~/.scoops/history`: one `<project>.jsonl` per project, one JSON line per flavor build. */
fun historyDir(home: File = userHome()): File = File(File(home, ".scoops"), "history")

fun historyFile(projectName: String, home: File = userHome()): File =
    File(historyDir(home), "${safeFolderPart(projectName)}.jsonl")

/** Appends one line for a built flavor. Kept apart from the output folders, which move or get deleted. */
fun appendHistory(record: BuildRecord, outputDir: File, projectDir: File, home: File = userHome()) {
    val f = historyFile(record.project, home)
    f.parentFile.mkdirs()
    f.appendText(historyLineJson(record, outputDir, projectDir) + "\n", Charsets.UTF_8)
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
    )
}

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
