package scoops

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Runs the fake gradlew (sh, or gradlew.bat through cmd.exe on Windows) from a path with a space. */
class ProcessTest {
    @Test
    fun `discovers flavors on this OS from a path with a space`() {
        val root = fakeProject(File(tempDir("with space"), "My Project"))
        assertTrue(' ' in root.path)
        val project = AndroidProject.open(root)
        val lines = mutableListOf<String>()
        val flavors = discoverFlavors(project, System.getenv(), Cancellation(), { lines += it })
        assertEquals(listOf("brandDE", "brandUK"), flavors)
        assertTrue(lines.any { it.startsWith("assembleBrandUKRelease") })
    }

    @Test
    fun `an argument with a space reaches the script unchanged`() {
        val root = fakeProject(File(tempDir(), "Proj Dir"))
        val project = AndroidProject.open(root)
        val lines = mutableListOf<String>()
        val code = runProcess(root, gradlewCommand(project.root) + listOf("-PkeysDir=C:/My Keys/release", "plain"), System.getenv(), null) { lines += it }
        assertEquals(0, code)
        assertTrue("ARG[-PkeysDir=C:/My Keys/release]" in lines, lines.toString())
        assertTrue("ARG[plain]" in lines)
    }

    @Test
    fun `a failing scan reports its output`() {
        val root = fakeProject(taskLines = listOf("nothing useful"))
        val project = AndroidProject.open(root)
        val e = assertFailsWith<ScoopsException> { discoverFlavors(project, System.getenv(), null, {}) }
        assertEquals("no release flavors found in :app", e.message)
    }

    @Test
    fun `cancelled before start`() {
        val root = fakeProject()
        val c = Cancellation().apply { cancel() }
        assertFailsWith<ScoopsException> { runProcess(root, gradlewCommand(root), System.getenv(), c) {} }
    }

    @Test
    fun `gradlew must be executable on unix`() {
        if (isWindows) return
        val root = fakeProject()
        File(root, "gradlew").setExecutable(false)
        val e = assertFailsWith<ScoopsException> { AndroidProject.open(root) }
        assertEquals("gradlew is not executable. Run: chmod +x gradlew", e.message)
    }
}
