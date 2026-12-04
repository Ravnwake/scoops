package scoops

import java.io.File
import java.time.OffsetDateTime
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReleaseNotesTest {
    private val git = findTool("git", GIT_EXTRA_PATHS)

    private fun run(dir: File, vararg args: String): String {
        val p = ProcessBuilder(listOf(git!!.path, "-C", dir.path) + args).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        check(p.waitFor() == 0) { "git ${args.joinToString(" ")}: $out" }
        return out.trim()
    }

    /** A repo with commits `c1`..`c[n]`; returns their hashes, oldest first. */
    private fun repo(n: Int): Pair<File, List<String>> {
        val dir = tempDir("notes-repo")
        run(dir, "init", "-q")
        run(dir, "config", "user.email", "test@example.com")
        run(dir, "config", "user.name", "Test")
        run(dir, "config", "commit.gpgsign", "false")
        run(dir, "config", "tag.gpgsign", "false")
        val hashes = (1..n).map { i ->
            File(dir, "f.txt").writeText("$i")
            run(dir, "add", ".")
            run(dir, "commit", "-q", "-m", "c$i")
            run(dir, "rev-parse", "HEAD")
        }
        return dir to hashes
    }

    private fun entry(flavor: String, commit: String, day: Int) = HistoryEntry(
        flavor, FlavorVersion("1.$day", "$day"), OffsetDateTime.of(2026, 12, day, 9, 0, 0, 0, ZoneOffset.UTC),
        commit, "main", null, emptyList(), "{}",
    )

    @Test
    fun `no build and no tag gives the last ten commits`() {
        if (git == null) return
        val (dir, _) = repo(12)
        val d = draftReleaseNotes(dir, listOf("brandUK"), emptyList(), git)
        assertEquals((12 downTo 3).map { "• c$it" }, d.text.lines())
        assertTrue("last 10 commits" in d.source, d.source)
    }

    @Test
    fun `since the latest tag before HEAD`() {
        if (git == null) return
        val (dir, _) = repo(5)
        run(dir, "tag", "v1", "HEAD~2")
        run(dir, "tag", "v2", "HEAD") // tagged for this release: still since v1
        val d = draftReleaseNotes(dir, listOf("brandUK"), emptyList(), git)
        assertEquals(listOf("• c5", "• c4"), d.text.lines())
        assertEquals("Commits since tag v1", d.source)
    }

    @Test
    fun `since the oldest earlier build of the flavors`() {
        if (git == null) return
        val (dir, c) = repo(5)
        val history = listOf(
            entry("brandUK", c[4], 5), // this build (HEAD): skipped
            entry("brandZA", c[2], 4),
            entry("brandUK", c[1], 3),
            entry("brandUK", c[0], 1),
        )
        val d = draftReleaseNotes(dir, listOf("brandUK", "brandZA"), history, git)
        assertEquals(listOf("• c5", "• c4", "• c3"), d.text.lines())
        assertEquals("Commits since the build of brandUK 1.3 (3) (${c[1].take(7)})", d.source)
    }

    @Test
    fun `a flavor without an earlier build falls back to the tag`() {
        if (git == null) return
        val (dir, c) = repo(4)
        run(dir, "tag", "v1", "HEAD~1")
        val d = draftReleaseNotes(dir, listOf("brandUK", "brandNL"), listOf(entry("brandUK", c[0], 1)), git)
        assertEquals(listOf("• c4"), d.text.lines())
        assertEquals("Commits since tag v1", d.source)
    }

    @Test
    fun `not a git repository gives an empty draft`() {
        if (git == null) return
        val d = draftReleaseNotes(tempDir(), listOf("brandUK"), emptyList(), git)
        assertEquals("", d.text)
        assertTrue("not a git repository" in d.source)
    }

    @Test
    fun `without fastlane the notes go to the scoops folder`() {
        val home = tempDir("home")
        val p = AndroidProject.open(fakeProject(File(tempDir(), "Shop")))
        assertNull(savedReleaseNotes(p, mapOf("brandUK" to "231"), home))
        val files = writeReleaseNotes(p, mapOf("brandUK" to "231", "brandZA" to "232"), "  Fixes\n", home)
        assertEquals(File(home, ".scoops/releases/Shop/brandUK/en-US/changelogs/231.txt"), files["brandUK"])
        assertEquals("Fixes", files.getValue("brandZA").readText())
        assertEquals("Fixes", savedReleaseNotes(p, mapOf("brandUK" to "231"), home))
        assertFalse(File(p.root, "fastlane").exists())
        assertEquals(listOf("~", ".scoops", "releases", "Shop", "<flavor>", "en-US", "changelogs", "<versionCode>.txt").joinToString(File.separator),
            changelogPattern(p, home))
    }

    @Test
    fun `with fastlane=true the notes go to fastlane's metadata folder`() {
        val home = tempDir("home")
        val p = AndroidProject.open(fakeProject(scoopsProperties = "module=app\nfastlane=true\n"))
        val files = writeReleaseNotes(p, mapOf("brandUK" to "231"), "Fixes", home)
        assertEquals(File(p.root, "fastlane/metadata/android/brandUK/en-US/changelogs/231.txt"), files["brandUK"])
        assertFalse(File(home, ".scoops/releases").exists())
        assertEquals(listOf("fastlane", "metadata", "android", "<flavor>", "en-US", "changelogs", "<versionCode>.txt").joinToString(File.separator),
            changelogPattern(p, home))
    }

    @Test
    fun `counting characters`() {
        assertEquals(1, notesLength(" 🚀 "))
        assertTrue(notesTooLong("x".repeat(501)) && !notesTooLong("x".repeat(500)))
    }
}
