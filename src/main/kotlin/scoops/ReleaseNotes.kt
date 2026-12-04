package scoops

import java.io.File

/** Google Play's limit for the "What's new" text, per language. */
const val PLAY_NOTES_LIMIT = 500

/** Commits in a draft when there is no earlier build and no tag. */
const val NOTES_FALLBACK_COMMITS = 10

/** Never list more commits than this, whatever the range. */
private const val NOTES_MAX_COMMITS = 50

/** Where fastlane `supply` looks: `fastlane/metadata/android/<flavor>/en-US/changelogs/<versionCode>.txt`. */
fun changelogFile(projectRoot: File, flavor: String, versionCode: String): File =
    File(projectRoot, "fastlane/metadata/android/${safeFolderPart(flavor)}/en-US/changelogs/${safeFolderPart(versionCode)}.txt")

/** Characters as Google Play counts them (code points, so an emoji counts once). */
fun notesLength(text: String): Int = text.trim().let { it.codePointCount(0, it.length) }

fun notesTooLong(text: String): Boolean = notesLength(text) > PLAY_NOTES_LIMIT

data class NotesDraft(val text: String, val source: String)

/**
 * A draft from git for [flavors]: the commits since the oldest earlier build of those flavors made from
 * another commit (from the build [history]), else since the latest tag before HEAD, else the last
 * [NOTES_FALLBACK_COMMITS] commits. Merge commits are left out.
 */
fun draftReleaseNotes(
    projectRoot: File,
    flavors: Collection<String>,
    history: List<HistoryEntry>,
    gitExe: File? = findTool("git", GIT_EXTRA_PATHS),
): NotesDraft {
    if (gitExe == null) return NotesDraft("", "git not found, so there is no draft")
    return try {
        val head = git(gitExe, projectRoot, "rev-parse", "HEAD").takeIf { it.exit == 0 }?.out?.trim()
            ?: return NotesDraft("", "not a git repository, so there is no draft")
        fun exists(commit: String) = git(gitExe, projectRoot, "cat-file", "-e", "$commit^{commit}").exit == 0

        // newest first, so firstOrNull is each flavor's latest build from another commit
        val earlier = flavors.map { f -> history.firstOrNull { it.flavor == f && it.gitCommit != null && it.gitCommit != head } }
        val (base, source) = if (earlier.all { it != null && exists(it.gitCommit!!) }) {
            val oldest = earlier.filterNotNull().minBy { it.builtAt?.toInstant()?.toEpochMilli() ?: Long.MIN_VALUE }
            val what = listOfNotNull(oldest.flavor, oldest.version?.label()?.takeIf { it.isNotEmpty() }).joinToString(" ")
            oldest.gitCommit to "Commits since the build of $what (${oldest.gitCommit!!.take(7)})"
        } else {
            val tag = git(gitExe, projectRoot, "describe", "--tags", "--abbrev=0", "HEAD~1").takeIf { it.exit == 0 }?.out?.trim()
            if (tag != null) tag to "Commits since tag $tag" else null to "Up to the last $NOTES_FALLBACK_COMMITS commits (no earlier build or tag found)"
        }
        val args = listOf("log", "--no-merges", "--format=%s", "-n", "${if (base == null) NOTES_FALLBACK_COMMITS else NOTES_MAX_COMMITS}") +
            listOfNotNull(base?.let { "$it..HEAD" })
        val log = git(gitExe, projectRoot, *args.toTypedArray())
        if (log.exit != 0) return NotesDraft("", "git log failed, so there is no draft")
        val lines = log.out.lines().map { it.trim() }.filter { it.isNotEmpty() }
        NotesDraft(lines.joinToString("\n") { "• $it" }, if (lines.isEmpty()) "$source: none" else source)
    } catch (e: Exception) {
        NotesDraft("", "git failed (${e.javaClass.simpleName}), so there is no draft")
    }
}

/** Saved notes to start from: the first [versionCodes] flavor whose changelog file exists. */
fun savedReleaseNotes(projectRoot: File, versionCodes: Map<String, String>): String? =
    versionCodes.firstNotNullOfOrNull { (flavor, code) -> changelogFile(projectRoot, flavor, code).takeIf { it.isFile }?.readText() }

/** Writes [text] (trimmed) as each flavor's changelog. Returns the files, by flavor. */
fun writeReleaseNotes(projectRoot: File, versionCodes: Map<String, String>, text: String): Map<String, File> =
    versionCodes.mapValues { (flavor, code) ->
        changelogFile(projectRoot, flavor, code).apply {
            parentFile.mkdirs()
            writeText(text.trim(), Charsets.UTF_8) // no trailing newline: Play would count it
        }
    }
