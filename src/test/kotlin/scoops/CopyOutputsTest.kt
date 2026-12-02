package scoops

import java.io.File
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CopyOutputsTest {
    private val now = LocalDateTime.of(2026, 1, 2, 3, 4, 5)
    private val home = tempDir("home")

    private fun project() = AndroidProject.open(fakeProject())

    private fun apk(p: AndroidProject, flavor: String, name: String, content: String = name) =
        File(apkDir(p, flavor), name).apply { parentFile.mkdirs(); writeText(content) }

    private fun metadata(p: AndroidProject, flavor: String, vararg files: String) {
        val elements = files.joinToString(",") { """{"type":"SINGLE","outputFile":"$it","versionCode":231,"versionName":"2.3.1"}""" }
        File(apkDir(p, flavor), "output-metadata.json").writeText("""{"version":3,"elements":[$elements]}""")
    }

    @Test
    fun `copies the files in output metadata, not a stale apk`() {
        val p = project()
        apk(p, "brandUK", "app-brandUK-release-2.3.1.apk")
        apk(p, "brandUK", "app-brandUK-release-2.3.0.apk") // stale, from an older build
        metadata(p, "brandUK", "app-brandUK-release-2.3.1.apk")
        val logs = mutableListOf<String>()
        val r = copyOutputs(p, listOf("brandUK"), apk = true, aab = false, setOf("brandUK"), "out/{flavor}", now, null, home) { logs += it }
        val dest = File(p.root, "out/brandUK")
        assertEquals(listOf(File(dest, "app-brandUK-release-2.3.1.apk")), r.copied["brandUK"])
        assertFalse(File(dest, "app-brandUK-release-2.3.0.apk").exists())
        assertTrue(File(dest, "scoops-build-brandUK.json").isFile)
        assertEquals(FlavorVersion("2.3.1", "231"), r.versions["brandUK"])
        assertTrue(logs.any { it == "Copied brandUK 2.3.1 (231) -> $dest" }, logs.toString())
    }

    @Test
    fun `without metadata all apks are copied`() {
        val p = project()
        apk(p, "brandUK", "a.apk"); apk(p, "brandUK", "b.apk")
        File(apkDir(p, "brandUK"), "notes.txt").writeText("x")
        val r = copyOutputs(p, listOf("brandUK"), true, false, setOf("brandUK"), "out", now, null, home)
        assertEquals(listOf("a.apk", "b.apk"), r.copied["brandUK"]!!.map { it.name })
    }

    @Test
    fun `newest aab only`() {
        val p = project()
        val dir = bundleDir(p, "brandUK").apply { mkdirs() }
        File(dir, "old.aab").apply { writeText("old"); setLastModified(1_000_000) }
        File(dir, "new.aab").apply { writeText("new"); setLastModified(2_000_000) }
        val logs = mutableListOf<String>()
        val r = copyOutputs(p, listOf("brandUK"), false, true, setOf("brandUK"), "out", now, null, home) { logs += it }
        assertEquals(listOf("new.aab"), r.copied["brandUK"]!!.map { it.name })
        assertTrue(logs.any { "several .aab files, copied the newest (new.aab)" in it })
    }

    @Test
    fun `failed flavor copies nothing even if old files exist`() {
        val p = project()
        apk(p, "brandDE", "old.apk")
        val r = copyOutputs(p, listOf("brandDE"), true, true, emptySet(), "out", now, null, home)
        assertEquals(listOf("brandDE"), r.failed)
        assertTrue(r.copied.isEmpty())
        assertFalse(File(p.root, "out").exists())
    }

    @Test
    fun `succeeded flavor without files is missing`() {
        val p = project()
        val r = copyOutputs(p, listOf("brandUK"), true, true, setOf("brandUK"), "out", now, null, home)
        assertEquals(listOf("brandUK"), r.missing)
    }

    @Test
    fun `existing files are overwritten`() {
        val p = project()
        apk(p, "brandUK", "a.apk", "new")
        val dest = File(p.root, "out/brandUK").apply { mkdirs() }
        File(dest, "a.apk").writeText("old")
        copyOutputs(p, listOf("brandUK"), true, false, setOf("brandUK"), "out", now, null, home)
        assertEquals("new", File(dest, "a.apk").readText())
    }
}
