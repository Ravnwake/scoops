package scoops

import java.io.File
import java.util.concurrent.TimeUnit

data class GitState(
    val commit: String,
    val branch: String,
    val dirtyFiles: Int,
    val keystoresIgnored: Boolean?,
    val keystoresTracked: Boolean,
) {
    val shortCommit get() = commit.take(7)

    /** `git main @ abc1234, 3 uncommitted` */
    fun summary(): String = "git $branch @ $shortCommit" + if (dirtyFiles > 0) ", $dirtyFiles uncommitted" else ""
}

data class GitCheck(val state: GitState?, val note: String?, val warnings: List<String>)

internal data class GitResult(val exit: Int, val out: String)

internal fun git(gitExe: File, dir: File, vararg args: String): GitResult {
    val p = ProcessBuilder(listOf(gitExe.path, "-C", dir.path) + args)
        .redirectErrorStream(true).start()
    p.outputStream.close()
    val out = p.inputStream.bufferedReader().readText()
    if (!p.waitFor(30, TimeUnit.SECONDS)) {
        p.destroyForcibly()
        return GitResult(-1, out)
    }
    return GitResult(p.exitValue(), out)
}

private fun keystoresStatus(gitExe: File, dir: File): Pair<Boolean?, Boolean> {
    val ignored = when (git(gitExe, dir, "check-ignore", "-q", KEYSTORES_FILE).exit) {
        0 -> true
        1 -> false
        else -> null
    }
    val tracked = git(gitExe, dir, "ls-files", "--error-unmatch", KEYSTORES_FILE).exit == 0
    return ignored to tracked
}

private fun keystoresWarnings(dir: File, ignored: Boolean?, tracked: Boolean, where: String): List<String> = when {
    tracked -> listOf("$where$KEYSTORES_FILE is committed to git. Remove it from the repo and rotate the passwords.")
    ignored == false && File(dir, KEYSTORES_FILE).isFile -> listOf("$where$KEYSTORES_FILE is not gitignored. Add it to .gitignore.")
    else -> emptyList()
}

/**
 * The project's git state and its warnings. None of them block a build. When [keysDir] holds its own
 * keystores.properties (keystoresInKeysDir) and is a git repo, that copy is checked too.
 */
fun gitState(root: File, keysDir: File? = null, gitExe: File? = findTool("git", GIT_EXTRA_PATHS)): GitCheck {
    if (gitExe == null) return GitCheck(null, "git checks skipped (git not found)", emptyList())
    return try {
        val head = git(gitExe, root, "rev-parse", "HEAD")
        if (head.exit != 0) return GitCheck(null, "git checks skipped (not a git repository)", emptyList())
        val branch = git(gitExe, root, "rev-parse", "--abbrev-ref", "HEAD").out.trim()
        val dirty = git(gitExe, root, "status", "--porcelain").out.lines().count { it.isNotBlank() }
        val (ignored, tracked) = keystoresStatus(gitExe, root)
        val state = GitState(head.out.trim(), branch, dirty, ignored, tracked)

        val warnings = mutableListOf<String>()
        if (dirty > 0) warnings += "$dirty uncommitted change(s): this build may not match any commit"
        warnings += keystoresWarnings(root, ignored, tracked, "")
        if (keysDir != null && File(keysDir, KEYSTORES_FILE).isFile &&
            git(gitExe, keysDir, "rev-parse", "HEAD").exit == 0
        ) {
            val (kIgnored, kTracked) = keystoresStatus(gitExe, keysDir)
            warnings += keystoresWarnings(keysDir, kIgnored, kTracked, "keys folder: ")
        }
        GitCheck(state, null, warnings)
    } catch (e: Exception) {
        GitCheck(null, "git checks skipped (${e.javaClass.simpleName})", emptyList())
    }
}
