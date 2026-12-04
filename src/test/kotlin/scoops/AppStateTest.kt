package scoops

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The app's actions without a window: open, check, build, keystore marks. */
class AppStateTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val home = tempDir("app-home")
    private val env = System.getenv() + ("JAVA_HOME" to System.getProperty("java.home"))

    @AfterTest
    fun stop() = scope.cancel()

    private fun state() = AppState(scope, Settings(File(home, ".scoops/settings.properties")), home, env, { null }, File(home, "logs"))

    @Test
    fun `open, check and build`() = runBlocking {
        val root = buildableProject()
        val s = state()
        assertNotNull(s.openProject(root.path)).join()
        assertNull(s.projectError)
        assertEquals(listOf("brandDE", "brandUK"), s.flavors.toList())
        s.keystoreJob?.join()
        assertEquals(Mark.OK, s.flavorStatus["brandUK"]?.mark)

        s.selected.addAll(listOf("brandUK", "brandDE"))
        s.aab = false
        s.outputDir = "out"
        assertNotNull(s.check()).join()
        assertTrue(!s.statusError, s.status)
        assertEquals("OK, alias brand_uk, keystore uk.p12", s.flavorStatus["brandUK"]!!.lines.single().text)

        assertNotNull(s.build()).join()
        assertTrue(s.statusError)
        assertTrue(s.status.startsWith("Failed: brandDE"), s.status)
        assertTrue(File(root, "out/brandUK/app-brandUK-release.apk").isFile)
        assertEquals("Build failed. See the log.", s.flavorStatus["brandDE"]!!.lines.single().text)
        assertEquals(File(root, "out/brandUK"), s.outputFolderToOpen())
        assertTrue(s.lastLogFile!!.isFile)
        assertTrue(s.log.any { it.startsWith("Copied brandUK -> ") }, s.log.toString())
        assertTrue(s.log.none { "pass-de-123" in it })
        assertEquals(listOf("brandUK"), s.history.map { it.flavor })
        assertTrue(s.builtVersionCodes.isEmpty()) // the fake build has no versionCode
        assertEquals(listOf("brandUK"), s.builtWithoutCode)

        // Saved per project, and restored on the next open.
        val prefs = Settings(File(home, ".scoops/settings.properties")).prefs(root)
        assertEquals(listOf("brandUK", "brandDE"), prefs.flavors)
        assertEquals("out", prefs.outputDir)
        val again = state()
        assertNotNull(again.openProject(root.path)).join()
        assertTrue(again.status.startsWith("2 flavors from the last scan"), again.status)
        assertEquals(setOf("brandUK", "brandDE"), again.selected.toSet())
        assertEquals("out", again.outputDir)
    }

    @Test
    fun `check keystores re-checks after a keystore changes`() = runBlocking {
        val root = buildableProject()
        val s = state()
        assertNotNull(s.openProject(root.path)).join()
        s.keystoreJob?.join()
        assertEquals(Mark.OK, s.flavorStatus["brandDE"]?.mark)
        assertNotNull(s.checkKeystores()).join()
        assertEquals("Checked 2 keystore(s): all OK.", s.status)
        File(root, KEYSTORES_FILE).writeText(
            File(root, KEYSTORES_FILE).readText().replace("pass-de-123", "changed-pass")
        )
        File(root, KEYSTORES_FILE).setLastModified(System.currentTimeMillis() + 5_000)
        assertNotNull(s.checkKeystores()).join()
        assertEquals(Mark.ERROR, s.flavorStatus["brandDE"]?.mark)
        // Nothing is selected: all flavors are counted. OK rows keep just their mark.
        assertTrue(s.selected.isEmpty())
        assertEquals(FlavorStatus(Mark.OK, emptyList()), s.flavorStatus["brandUK"])
        assertEquals("Checked 2 keystore(s): 1 OK, 1 with a problem.", s.status)
        assertTrue(s.statusError)
    }

    @Test
    fun `release notes after a build`() = runBlocking {
        val root = buildableProject()
        File(root, "app/build/intermediates/merged_manifests/brandUKRelease/AndroidManifest.xml").apply { parentFile.mkdirs() }
            .writeText("""<manifest xmlns:android="http://schemas.android.com/apk/res/android" android:versionCode="231"/>""")
        val s = state()
        assertNotNull(s.openProject(root.path)).join()
        assertNull(s.openReleaseNotes()) // nothing built yet
        s.selected.add("brandUK")
        s.aab = false
        assertNotNull(s.build()).join()
        assertEquals(mapOf("brandUK" to "231"), s.builtVersionCodes)

        assertNotNull(s.openReleaseNotes()).join()
        assertNotNull(s.notesDraft) // not a git repo here, so the draft is empty
        assertNotNull(s.saveReleaseNotes("Faster checkout.")).join()
        assertNull(s.notesDraft)
        assertEquals("Faster checkout.", File(home, ".scoops/releases/Build Project/brandUK/en-US/changelogs/231.txt").readText())
        assertNotNull(s.openReleaseNotes()).join()
        assertEquals("Saved release notes", s.notesDraft?.source)
        assertEquals("Faster checkout.", s.notesDraft?.text)
    }

    @Test
    fun `a debuggable release asks before building and warns after`() = runBlocking {
        val root = buildableProject()
        File(root, "app/build.gradle").writeText("android { buildTypes { release { debuggable true } } }\n")
        File(root, "app/build/intermediates/merged_manifests/brandUKRelease/AndroidManifest.xml").apply { parentFile.mkdirs() }
            .writeText("""<manifest><application android:debuggable="true"/></manifest>""")
        val s = state()
        assertNotNull(s.openProject(root.path)).join()
        s.selected.add("brandUK")
        s.aab = false
        assertNull(s.build())
        assertEquals(1, s.debuggableWarning?.line)
        s.closeDebuggableWarning()
        assertNull(s.debuggableWarning)

        assertNull(s.build())
        assertNotNull(s.buildAnyway()).join()
        assertNull(s.debuggableWarning)
        assertTrue("Debuggable: brandUK." in s.status, s.status)
        assertEquals(Mark.WARN, s.flavorStatus["brandUK"]?.mark)
    }

    @Test
    fun `scoops properties edits apply on the next check without reopening`() = runBlocking {
        val root = buildableProject()
        val s = state()
        assertNotNull(s.openProject(root.path)).join()
        s.keystoreJob?.join()
        s.selected.add("brandUK")
        assertEquals(false, s.project?.config?.fastlane)
        File(root, CONFIG_FILE).appendText("\nfastlane=true\njdkVersion=${Runtime.version().feature()}\n")
        assertNotNull(s.check()).join()
        assertEquals(true, s.project?.config?.fastlane)
        assertEquals(Runtime.version().feature(), s.jdkCheck?.required)
        assertTrue(s.log.any { "$CONFIG_FILE changed, reloaded." in it }, s.log.joinToString("\n"))

        File(root, CONFIG_FILE).appendText("module=nope\n")
        assertNull(s.check())
        assertTrue(s.statusError && s.status.startsWith("Module folder not found"), s.status)
    }

    @Test
    fun `a malformed properties file shows an error instead of closing the app`() = runBlocking {
        val root = buildableProject()
        File(root, "local.properties").writeText("sdk.dir=C:\\users\\me\n")
        val s = state()
        assertNotNull(s.openProject(root.path)).join()
        assertTrue(s.statusError && s.status.startsWith("Could not read ") && "local.properties" in s.status, s.status)
        assertTrue(!s.busy)
    }

    @Test
    fun `a second check keystores click wins over the first`() = runBlocking {
        val root = buildableProject()
        val s = state()
        assertNotNull(s.openProject(root.path)).join()
        s.keystoreJob?.join()
        val first = assertNotNull(s.checkKeystores())
        val second = assertNotNull(s.checkKeystores())
        second.join()
        first.join()
        assertEquals("Checked 2 keystore(s): all OK.", s.status)
        assertTrue(!s.statusError && !s.checkingKeystores)
    }

    @Test
    fun `validation messages`() = runBlocking {
        val s = state()
        assertNull(s.check())
        assertEquals("Open an Android project first.", s.status)
        assertNotNull(s.openProject(buildableProject().path)).join()
        assertNull(s.build())
        assertEquals("Select at least one flavor.", s.status)
    }

    @Test
    fun `a missing project shows its error`() = runBlocking {
        val s = state()
        assertNotNull(s.openProject(File(tempDir(), "nope").path)).join()
        assertTrue(s.projectError!!.startsWith("Project folder not found"), s.projectError)
        assertTrue(s.statusError)
    }
}
