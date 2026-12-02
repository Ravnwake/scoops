package scoops

import java.io.File
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RecordTest {
    private fun project() = AndroidProject.open(fakeProject())

    @Test
    fun `version from output metadata`() {
        val p = project()
        File(apkDir(p, "brandUK"), "output-metadata.json").apply { parentFile.mkdirs() }
            .writeText("""{ "elements": [ { "versionCode": 231, "versionName": "2.3.1", "outputFile": "a.apk" } ] }""")
        assertEquals(FlavorVersion("2.3.1", "231"), readVersion(p, "brandUK"))
    }

    @Test
    fun `version from merged manifest`() {
        val p = project()
        val f = File(p.moduleDir, "build/intermediates/merged_manifests/brandUKRelease/processBrandUKReleaseManifest/AndroidManifest.xml")
        f.parentFile.mkdirs()
        f.writeText("""<manifest xmlns:android="http://schemas.android.com/apk/res/android" android:versionCode="42" android:versionName="1.4 beta" package="x"/>""")
        assertEquals(FlavorVersion("1.4 beta", "42"), readVersion(p, "brandUK"))
        assertNull(readVersion(p, "brandDE"))
    }

    @Test
    fun `json escaping`() {
        assertEquals("\"a\\\"b\\\\c\\nd\\u0001\"", JsonWriter.quote("a\"b\\c\nd\u0001"))
        assertEquals("a\"b\\c\nd", jsonUnescape("a\\\"b\\\\c\\nd"))
        val json = JsonWriter().obj { value("k", "C:\\path \"x\""); value("n", 3); value("z", null); arr("e") {} }.toString()
        assertEquals("{\n  \"k\": \"C:\\\\path \\\"x\\\"\",\n  \"n\": 3,\n  \"z\": null,\n  \"e\": []\n}", json)
        assertEquals("C:\\path \"x\"", jsonScalar(json, "k"))
    }

    @Test
    fun `build record with sha256`() {
        val dir = tempDir()
        val file = File(dir, "a.apk").apply { writeText("abc") }
        val record = BuildRecord(
            "1.0.0", "Shop \"App\"", "brandUK", "release", FlavorVersion("2.3.1", "231"),
            GitState("0123456789abcdef0123456789abcdef01234567", "main", 2, true, false),
            OffsetDateTime.of(2026, 1, 2, 3, 4, 5, 0, ZoneOffset.ofHours(2)), listOf(file),
        )
        val out = writeBuildRecord(dir, record)
        assertEquals("scoops-build-brandUK.json", out.name)
        val json = out.readText()
        assertTrue("\"sha256\": \"ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad\"" in json, json)
        assertTrue("\"project\": \"Shop \\\"App\\\"\"" in json)
        assertTrue("\"builtAt\": \"2026-01-02T03:04:05+02:00\"" in json)
        assertTrue("\"gitDirty\": true" in json)
        assertTrue("\"bytes\": 3" in json)
    }

    @Test
    fun `version name in an output template`() {
        val root = tempDir()
        val dir = resolveOutputDir("out/{versionName}", root, "release", "uk", LocalDateTime.now(), tempDir(), FlavorVersion("3.0", "300"))
        assertEquals(File(File(File(root, "out"), "3.0"), "uk"), dir)
    }
}
