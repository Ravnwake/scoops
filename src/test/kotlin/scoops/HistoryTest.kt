package scoops

import java.io.File
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HistoryTest {
    private val home = tempDir("home")

    private fun record(flavor: String, code: String, file: File) = BuildRecord(
        "1.1.0", "Shop", flavor, "release", FlavorVersion("2.3.$code", code),
        GitState("0123456789abcdef0123456789abcdef01234567", "main", 0, true, false),
        OffsetDateTime.of(2026, 12, 4, 9, 12, 0, 0, ZoneOffset.ofHours(2)), listOf(file),
    )

    @Test
    fun `lines are appended and read back newest first`() {
        val project = tempDir("Shop")
        val out = tempDir("out")
        val apk = File(out, "a.apk").apply { writeText("abc") }
        appendHistory(record("brandUK", "1", apk), out, project, home)
        appendHistory(record("brandZA", "2", apk), out, project, home)

        val file = historyFile("Shop", home)
        assertEquals(File(home, ".scoops/history/Shop.jsonl"), file)
        val lines = file.readLines()
        assertEquals(2, lines.size)
        assertTrue(lines.all { it.startsWith("{") && it.endsWith("}") }, lines.toString())
        assertTrue("\"sha256\":\"ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad\"" in lines[0], lines[0])

        val entries = readHistory(project, "Shop", home)
        assertEquals(listOf("brandZA", "brandUK"), entries.map { it.flavor })
        val uk = entries[1]
        assertEquals(FlavorVersion("2.3.1", "1"), uk.version)
        assertEquals("0123456789abcdef0123456789abcdef01234567", uk.gitCommit)
        assertEquals(out.absoluteFile, uk.outputDir)
        assertEquals(listOf("a.apk"), uk.files)
        assertEquals("2026-12-04 09:12  brandUK  2.3.1 (1)  main@0123456  ${out.absolutePath}", uk.summary())
    }

    @Test
    fun `another project with the same name and broken lines are skipped`() {
        val project = tempDir("Shop")
        val other = tempDir("Shop")
        val out = tempDir("out")
        val apk = File(out, "a.apk").apply { writeText("abc") }
        appendHistory(record("brandUK", "1", apk), out, project, home)
        appendHistory(record("brandDE", "1", apk), out, other, home)
        historyFile("Shop", home).appendText("not json\n\n")
        assertEquals(listOf("brandUK"), readHistory(project, "Shop", home).map { it.flavor })
        assertNull(parseHistoryLine("{\"versionName\":\"1\"}"))
    }

    @Test
    fun `no history file means no entries`() {
        assertEquals(emptyList(), readHistory(tempDir(), "Nope", home))
    }

    @Test
    fun `copying outputs adds a history line`() {
        val p = AndroidProject.open(fakeProject())
        File(apkDir(p, "brandUK"), "a.apk").apply { parentFile.mkdirs(); writeText("x") }
        copyOutputs(p, listOf("brandUK"), true, false, setOf("brandUK"), "out/{flavor}", LocalDateTime.now(), null, home)
        val entry = readHistory(p.root, p.name, home).single()
        assertEquals("brandUK", entry.flavor)
        assertEquals(File(p.root, "out/brandUK").absoluteFile, entry.outputDir)
    }

    @Test
    fun `one build's flavors share a build id`() {
        val p = AndroidProject.open(fakeProject())
        for (f in listOf("brandUK", "brandZA")) File(apkDir(p, f), "a.apk").apply { parentFile.mkdirs(); writeText(f) }
        val both = listOf("brandUK", "brandZA")
        copyOutputs(p, both, true, false, both.toSet(), "out/{flavor}", LocalDateTime.now(), null, home)
        copyOutputs(p, listOf("brandUK"), true, false, setOf("brandUK"), "out/{flavor}", LocalDateTime.now(), null, home)
        val entries = readHistory(p.root, p.name, home)
        assertEquals(3, entries.size)
        assertEquals(entries[1].buildId, entries[2].buildId)
        assertTrue(entries[0].buildId != null && entries[0].buildId != entries[1].buildId)
        assertEquals(listOf(listOf("brandUK"), listOf("brandUK", "brandZA")), groupHistory(entries).map { b -> b.entries.map { it.flavor } })
    }

    private fun entry(flavor: String, minute: Int, commit: String = "abc", buildId: String? = null, code: String = "7", branch: String = "main") =
        HistoryEntry(
            flavor, FlavorVersion("2.3.$code", code), OffsetDateTime.of(2026, 12, 4, 9, minute, 0, 0, ZoneOffset.UTC),
            commit, branch, null, emptyList(), "{\"flavor\":\"$flavor\",\"m\":$minute}", buildId,
        )

    private fun flavors(builds: List<HistoryBuild>) = builds.map { b -> b.entries.joinToString(",") { it.flavor } }

    @Test
    fun `lines group by build id`() {
        // Newest first, as readHistory returns them.
        val builds = groupHistory(listOf(entry("brandZA", 40, buildId = "b2"), entry("brandUK", 40, buildId = "b2"), entry("brandUK", 39, buildId = "b1")))
        assertEquals(listOf("brandUK,brandZA", "brandUK"), flavors(builds))
        assertEquals("2.3.7 (7)", builds[0].version)
        assertEquals("b2", builds[0].key)
    }

    @Test
    fun `older lines group by commit when written within five minutes`() {
        val builds = groupHistory(listOf(
            entry("brandDE", 30), entry("brandZA", 27), entry("brandUK", 25), // one build
            entry("brandUK", 24),                                            // the same flavor again: a new build
            entry("brandZA", 10),                                            // too far apart
            entry("brandUK", 9, commit = "def"),                             // another commit
            entry("brandDE", 9, buildId = "new"),                            // a line with a build id never joins old ones
        ))
        assertEquals(listOf("brandDE,brandUK,brandZA", "brandUK", "brandZA", "brandUK", "brandDE"), flavors(builds))
    }

    @Test
    fun `a build only shows a version every flavor shares`() {
        val build = groupHistory(listOf(entry("brandZA", 1, code = "8"), entry("brandUK", 1))).single()
        assertNull(build.version)
    }

    @Test
    fun `filtering matches every word against flavor, version, branch, commit and date`() {
        val builds = groupHistory(listOf(
            entry("brandZA", 40, buildId = "b2", code = "8", branch = "release/2.3"), entry("brandUK", 40, buildId = "b2", code = "8", branch = "release/2.3"),
            entry("brandUK", 30, buildId = "b1", commit = "f00d"),
        ))
        assertEquals(builds, filterHistory(builds, "  "))
        assertEquals(listOf("brandUK", "brandUK"), flavors(filterHistory(builds, "uk")))
        assertEquals(listOf("brandZA"), flavors(filterHistory(builds, "za 2.3.8")))
        assertEquals(listOf("brandUK"), flavors(filterHistory(builds, "F00D")))
        assertEquals(listOf("brandUK,brandZA"), flavors(filterHistory(builds, "release/")))
        assertEquals(listOf("brandUK"), flavors(filterHistory(builds, "2026-12-04 09:30")))
        assertEquals(emptyList(), filterHistory(builds, "uk de"))
    }
}
