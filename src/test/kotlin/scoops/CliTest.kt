package scoops

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CliTest {
    private class Run(val code: Int, val out: String, val err: String)

    private val home = tempDir("home")
    private val sdk = tempDir("sdk")

    private fun project(): File {
        val root = fakeProject(File(tempDir(), "Cli Project"))
        File(root, "local.properties").writeText("sdk.dir=${sdk.path.replace("\\", "\\\\").replace(":", "\\:")}\n")
        createKeystore(File(root, "keys/uk.p12"), "brand_uk", "pass-uk-123")
        createKeystore(File(root, "keys/de.p12"), "brand_de", "pass-de-123")
        File(root, KEYSTORES_FILE).writeText(
            "brandUK.storeFile=../keys/uk.p12\nbrandUK.password=pass-uk-123\n" +
                "brandDE.storeFile=../keys/de.p12\nbrandDE.password=pass-de-123\n"
        )
        return root
    }

    private fun run(vararg args: String, root: File? = null): Run {
        val out = ByteArrayOutputStream()
        val err = ByteArrayOutputStream()
        val io = CliIo(
            out = PrintStream(out, true), err = PrintStream(err, true), readLine = { null }, interactive = false,
            env = System.getenv(), home = home, settingsFile = File(home, ".scoops/settings.properties"),
            logDir = File(home, ".scoops/logs"), http = { null },
        )
        val all = (if (root != null) listOf("--project", root.path, "--java-home", System.getProperty("java.home")) else emptyList()) + args
        val code = runCli(all, io)
        return Run(code, out.toString(), err.toString())
    }

    @Test
    fun `help and version`() {
        assertTrue(run("--help").out.startsWith("Usage: scoops"))
        assertEquals("scoops ${ScoopsVersion.current}", run("--version").out.trim())
        assertEquals("Scoops is up to date (${ScoopsVersion.current})", run("--check-update").out.trim())
    }

    @Test
    fun `list prints flavors`() {
        val r = run("--list", root = project())
        assertEquals(0, r.code, r.err)
        // lines(), not "\n": println writes \r\n on Windows.
        assertEquals(listOf("brandDE", "brandUK"), r.out.trim().lines().takeLast(2), r.out)
    }

    @Test
    fun `unknown flavor error text`() {
        val r = run("--flavors", "brandUK,nope,zz", root = project())
        assertEquals(1, r.code)
        assertEquals("error: unknown flavor(s): nope, zz. Run scoops --list to see them.", r.err.trim())
    }

    @Test
    fun `no terminal and no flavors is an error`() {
        val r = run(root = project())
        assertEquals(1, r.code)
        assertTrue(r.err.startsWith("error: choose flavors"))
    }

    @Test
    fun `dry run prints the command and saves flavors but not output`() {
        val root = project()
        val r = run("--flavors", "brandUK", "--apk", "--workers", "3", "--output", "~/Custom/{flavor}", "--dry-run", root = root)
        assertEquals(0, r.code, r.err + r.out)
        assertTrue(r.out.lines().any { it.startsWith("OK   brandUK alias=brand_uk keystore=uk.p12") }, r.out)
        val cmdLine = r.out.lines().first { it.startsWith("$ ") }
        assertTrue(":app:assembleBrandUKRelease" in cmdLine && "--continue" in cmdLine && "--max-workers=3" in cmdLine, cmdLine)
        assertTrue(":app:bundleBrandUKRelease" !in cmdLine)
        assertTrue("pass-uk-123" !in r.out)

        val s = Settings(File(home, ".scoops/settings.properties"))
        val prefs = s.prefs(root)
        assertEquals(listOf("brandUK"), prefs.flavors)
        assertEquals(true, prefs.apk)
        assertEquals(false, prefs.aab)
        assertEquals(3, prefs.workers)
        assertEquals("", prefs.outputDir)
        assertEquals("", prefs.javaHome)
        assertEquals(listOf("brandDE", "brandUK"), prefs.cachedFlavors)
        assertEquals(listOf(root.canonicalPath), s.recentProjects)
    }

    @Test
    fun `preflight failure builds nothing`() {
        val root = project()
        File(root, KEYSTORES_FILE).writeText("brandUK.storeFile=../keys/uk.p12\nbrandUK.password=wrong-one\n")
        val r = run("--all", root = root)
        assertEquals(1, r.code)
        assertTrue(r.out.lines().any { it.startsWith("FAIL brandUK keystore could not be opened") }, r.out)
        assertTrue(r.out.lines().none { it.startsWith("$ ") })
        assertEquals("error: preflight failed, nothing was built", r.err.trim())
    }

    @Test
    fun `build copies succeeded flavors and reports failed ones`() {
        val root = project()
        writeBuildingGradlew(root)
        val r = run("--all", "--apk", "--output", "out", root = root)
        assertEquals(1, r.code, r.err + r.out)
        val dest = File(root, "out/brandUK")
        assertTrue(File(dest, "app-brandUK-release.apk").isFile, r.out)
        assertTrue(File(dest, "scoops-build-brandUK.json").isFile)
        assertTrue(!File(root, "out/brandDE").exists())
        assertTrue(r.out.lines().any { it == "brandDE: failed" }, r.out)
        assertEquals(
            listOf("Scoops: brandUK built (1/2 flavor(s) done)", "Scoops: brandDE failed (1/2 flavor(s) done, 1 failed)"),
            r.out.lines().filter { it.startsWith("Scoops: ") }, r.out,
        )
        assertTrue("signing used ****" in r.out)
        assertTrue("pass-de-123" !in r.out)
        val logLine = r.out.lines().first { it.startsWith("Log: ") }
        val log = File(logLine.removePrefix("Log: "))
        assertTrue(log.isFile)
        assertTrue("pass-de-123" !in log.readText())
        // --output is a one-off override: not saved.
        assertEquals("", Settings(File(home, ".scoops/settings.properties")).prefs(root).outputDir)
    }

    @Test
    fun `list with json prints only a JSON array`() {
        val r = run("--list", "--json", root = project())
        assertEquals(0, r.code, r.err)
        assertEquals("""[
  "brandDE",
  "brandUK"
]""", r.out.trim().replace("\r\n", "\n"))
        assertTrue("Reading flavors..." in r.err)
    }

    @Test
    fun `build with json prints the result on stdout and progress on stderr`() {
        val root = project()
        writeBuildingGradlew(root)
        val r = run("--all", "--apk", "--output", "out", "--json", root = root)
        assertEquals(1, r.code, r.err + r.out)
        val json = r.out.trim()
        assertTrue(json.startsWith("{") && json.endsWith("}"), r.out)
        assertTrue("> Task" !in r.out && "signing used" !in r.out, r.out)
        assertTrue("signing used ****" in r.err && "pass-de-123" !in r.err)

        assertTrue(""""ok": false""" in json, json)
        assertEquals(listOf("brandDE", "brandUK"), jsonStrings(json, "flavor"))
        assertEquals(listOf("failed", "built"), jsonStrings(json, "status"))
        val apk = File(root, "out/brandUK/app-brandUK-release.apk")
        assertEquals(listOf(apk.absolutePath), jsonStrings(json, "path"))
        assertEquals(listOf(File(root, "out/brandUK/scoops-build-brandUK.json").absolutePath), jsonStrings(json, "record"))
        assertTrue(""""signingMismatch": false""" in json, json)
        assertTrue(""""debuggable": false""" in json, json)
        assertTrue(""""jvmTargetMismatch": false""" in json, json)
        assertTrue(File(jsonStrings(json, "log").single()).isFile)
    }

    @Test
    fun `a debuggable release is a warning before and after the build`() {
        val root = project()
        writeBuildingGradlew(root)
        File(root, "app/build.gradle").writeText("android {\n  buildTypes {\n    release {\n      debuggable true\n    }\n  }\n}\n")
        File(root, "app/build/intermediates/merged_manifests/brandUKRelease/AndroidManifest.xml").apply { parentFile.mkdirs() }
            .writeText("""<manifest><application android:debuggable="true"/></manifest>""")
        val r = run("--all", "--apk", "--output", "out", "--json", root = root)
        assertEquals(1, r.code, r.err + r.out) // brandDE fails in the fake Gradle; the warning does not stop the build
        assertTrue("WARN build.gradle line 4 makes the release build debuggable. $DEBUGGABLE_HINT" in r.err, r.err)
        assertTrue("brandUK: warning: debuggable build." in r.err, r.err)
        assertTrue(""""debuggable": true""" in r.out, r.out)
    }

    @Test
    fun `history lists builds newest first`() {
        val root = project()
        assertEquals("No builds recorded for Cli Project yet.", run("--history", root = root).out.trim())
        writeBuildingGradlew(root)
        run("--all", "--apk", "--output", "out", root = root)

        val r = run("--history", root = root)
        assertEquals(0, r.code, r.err)
        val line = r.out.trim().lines().single()
        assertTrue("  brandUK  " in line && File(root, "out/brandUK").absolutePath in line, line)
        assertEquals("No builds recorded for Cli Project yet.", run("--history", "--flavors", "brandDE", root = root).out.trim())

        val json = run("--history", "--json", root = root).out.trim()
        assertTrue(json.startsWith("[") && json.endsWith("]"), json)
        assertEquals(listOf("brandUK"), jsonStrings(json, "flavor"))
        assertEquals(1, run("--history", "--all", root = root).code)
    }

    @Test
    fun `notes are written for built flavors with a versionCode`() {
        val root = project()
        writeBuildingGradlew(root)
        File(root, "app/build/intermediates/merged_manifests/brandUKRelease/AndroidManifest.xml").apply { parentFile.mkdirs() }
            .writeText("""<manifest xmlns:android="http://schemas.android.com/apk/res/android" android:versionCode="231" android:versionName="2.3.1"/>""")
        val notes = File(tempDir(), "notes.txt").apply { writeText("Faster checkout.\n") }

        val missing = run("--all", "--apk", "--notes", File(notes.parentFile, "nope.txt").path, root = root)
        assertEquals(1, missing.code)
        assertTrue(missing.err.startsWith("error: release notes file not found"), missing.err)

        val r = run("--all", "--apk", "--output", "out", "--notes", notes.path, "--json", root = root)
        val changelog = File(home, ".scoops/releases/Cli Project/brandUK/en-US/changelogs/231.txt")
        assertEquals("Faster checkout.", changelog.readText())
        assertEquals(listOf(changelog.absolutePath), jsonStrings(r.out, "releaseNotes"))
        assertTrue("Release notes brandUK -> " in r.err, r.err)
        assertEquals(1, run("--list", "--notes", notes.path, root = root).code)
    }

    @Test
    fun `json and dry run do not mix`() {
        val r = run("--all", "--json", "--dry-run", root = project())
        assertEquals(1, r.code)
        assertEquals("", r.out)
        assertEquals("error: --json works with a build or --list, not with --dry-run", r.err.trim())
    }

    @Test
    fun `interactive answers`() {
        val flavors = listOf("a", "b", "c")
        assertEquals(listOf("a", "c"), parseFlavorAnswer("1, 3", flavors))
        assertEquals(listOf("b"), parseFlavorAnswer("b", flavors))
        assertEquals(flavors, parseFlavorAnswer("all", flavors))
    }
}
