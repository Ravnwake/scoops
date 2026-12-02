package scoops

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GitTest {
    private val git = findTool("git", GIT_EXTRA_PATHS)

    private fun run(dir: File, vararg args: String) {
        val p = ProcessBuilder(listOf(git!!.path, "-C", dir.path) + args).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        check(p.waitFor() == 0) { "git ${args.joinToString(" ")}: $out" }
    }

    private fun repo(): File {
        val dir = tempDir("repo")
        run(dir, "init", "-q")
        run(dir, "config", "user.email", "test@example.com")
        run(dir, "config", "user.name", "Test")
        run(dir, "config", "commit.gpgsign", "false")
        File(dir, "README.md").writeText("x")
        run(dir, "add", ".")
        run(dir, "commit", "-q", "-m", "init")
        return dir
    }

    @Test
    fun `dirty repo with an ignored keystores file`() {
        if (git == null) return
        val dir = repo()
        File(dir, ".gitignore").writeText("$KEYSTORES_FILE\n")
        File(dir, KEYSTORES_FILE).writeText("a.password=x")
        File(dir, "dirty.txt").writeText("x")
        val r = gitState(dir, null, git)
        val s = assertNotNull(r.state)
        assertEquals(40, s.commit.length)
        assertEquals(2, s.dirtyFiles) // .gitignore + dirty.txt
        assertEquals(true, s.keystoresIgnored)
        assertTrue(r.warnings.any { it.startsWith("2 uncommitted change(s)") })
        assertTrue(r.warnings.none { KEYSTORES_FILE in it })
        assertTrue(s.summary().startsWith("git "))
    }

    @Test
    fun `not ignored and committed keystores file`() {
        if (git == null) return
        val dir = repo()
        File(dir, KEYSTORES_FILE).writeText("a.password=x")
        assertTrue(gitState(dir, null, git).warnings.any { "is not gitignored" in it })
        run(dir, "add", KEYSTORES_FILE)
        run(dir, "commit", "-q", "-m", "oops")
        val r = gitState(dir, null, git)
        assertTrue(r.state!!.keystoresTracked)
        assertTrue(r.warnings.any { "is committed to git. Remove it from the repo and rotate the passwords." in it })
    }

    @Test
    fun `keys folder copy is checked too`() {
        if (git == null) return
        val project = repo()
        File(project, ".gitignore").writeText("$KEYSTORES_FILE\n")
        run(project, "add", "."); run(project, "commit", "-q", "-m", "ignore")
        val keys = repo()
        File(keys, KEYSTORES_FILE).writeText("a.password=x")
        assertTrue(gitState(project, keys, git).warnings.any { it.startsWith("keys folder: ") })
    }

    @Test
    fun `not a repository`() {
        if (git == null) return
        val r = gitState(tempDir("plain"), null, git)
        assertNull(r.state)
        assertEquals("git checks skipped (not a git repository)", r.note)
        assertEquals("git checks skipped (git not found)", gitState(tempDir(), null, null).note)
    }
}
