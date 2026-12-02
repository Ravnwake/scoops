package scoops

import java.io.File
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class OutputTest {
    private val now = LocalDateTime.of(2026, 3, 4, 5, 6, 7)
    private val home = File(tempDir(), "home")
    private val root = File(tempDir(), "Shop App")

    private fun f(vararg parts: String) = parts.drop(1).fold(File(parts[0])) { acc, p -> File(acc, p) }.toPath().normalize().toFile()

    @Test
    fun `placeholders`() {
        val dir = resolveOutputDir("~/R/{project}/{date}-{time}/{buildType}/{flavor}", root, "release", "brandUK", now, home)
        assertEquals(f(home.path, "R", "Shop App", "2026-03-04-050607", "release", "brandUK"), dir)
    }

    @Test
    fun `flavor subfolder is added unless the template has one`() {
        assertEquals(f(root.path, "out", "brandUK"), resolveOutputDir("out", root, "release", "brandUK", now, home))
        assertEquals(f(root.path, "brandUK-out"), resolveOutputDir("{flavor}-out", root, "release", "brandUK", now, home))
    }

    @Test
    fun `home and relative paths`() {
        assertEquals(home, resolveUserPath("~", root, home))
        assertEquals(f(home.path, "a", "b"), resolveUserPath("~/a/b", root, home))
        assertEquals(f(home.path, "a", "b"), resolveUserPath("~\\a" + File.separator + "b", root, home))
        assertEquals(f(root.path, "x"), resolveUserPath("./y/../x", root, home))
        val abs = File(tempDir(), "abs")
        assertEquals(abs, resolveUserPath(abs.path, root, home))
    }

    @Test
    fun `template order`() {
        assertEquals("cli", pickOutputTemplate("cli", "mine", "team"))
        assertEquals("mine", pickOutputTemplate(null, "mine", "team"))
        assertEquals("team", pickOutputTemplate("", "  ", "team"))
        assertEquals(DEFAULT_OUTPUT_DIR, pickOutputTemplate(null, "", null))
    }

    @Test
    fun `version placeholders`() {
        val t = "out/{flavor}/{versionName}-{versionCode}"
        assertEquals(f(root.path, "out", "uk", "2.3.1-231"),
            resolveOutputDir(t, root, "release", "uk", now, home, FlavorVersion("2.3.1", "231")))
        assertEquals(f(root.path, "out", "uk", "$UNKNOWN_VERSION-$UNKNOWN_VERSION"),
            resolveOutputDir(t, root, "release", "uk", now, home, null))
        assertEquals(File(File(File(root, "out"), "uk"), "{versionName}-{versionCode}"),
            resolveOutputDir(t, root, "release", "uk", now, home, keepVersionPlaceholders = true))
        // Characters Windows does not allow become _
        assertEquals(f(root.path, "out", "uk", "1_2-3"),
            resolveOutputDir(t, root, "release", "uk", now, home, FlavorVersion("1/2", "3")))
    }

    @Test
    fun `check dir stops before the first version placeholder`() {
        assertEquals(f(root.path, "out", "uk"), outputCheckDir("out/{flavor}/{versionName}", root, "release", "uk", now, home))
        assertEquals(f(root.path, "out"), outputCheckDir("out/v{versionName}", root, "release", "uk", now, home))
        assertEquals(f(root.path, "out", "uk"), outputCheckDir("out", root, "release", "uk", now, home))
    }

    @Test
    fun `output folder problem without creating anything`() {
        val base = tempDir()
        val target = File(base, "a/b/c")
        assertNull(outputDirProblem(target))
        assertEquals(false, File(base, "a").exists())
        val file = File(base, "file.txt").apply { writeText("x") }
        assertNotNull(outputDirProblem(File(file, "sub")))
    }

    @Test
    fun `output folder to open`() {
        val base = tempDir()
        val a = File(base, "rel/uk").apply { mkdirs() }
        val b = File(base, "rel/de").apply { mkdirs() }
        assertEquals(File(base, "rel"), outputFolderToOpen(listOf(a, b)))
        assertEquals(a, outputFolderToOpen(listOf(a)))
        val c = File(base, "x/one")
        val d = File(base, "y/two")
        assertEquals(base, outputFolderToOpen(listOf(c, d)))
        assertNull(outputFolderToOpen(emptyList()))
    }
}
