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
}
