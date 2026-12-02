package scoops

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JdkTest {
    private fun fakeJdk(dir: File, version: String, exe: String = "java"): File {
        File(dir, "bin").mkdirs()
        File(dir, "bin/$exe").writeText("")
        File(dir, "release").writeText("IMPLEMENTOR=\"Test\"\nJAVA_VERSION=\"$version\"\n")
        return dir
    }

    @Test
    fun `reads fake JDK folders`() {
        val base = tempDir()
        assertEquals(17, readJdk(fakeJdk(File(base, "a"), "17.0.12"))!!.feature)
        assertEquals("17.0.12", readJdk(File(base, "a"))!!.fullVersion)
        assertEquals(21, readJdk(fakeJdk(File(base, "b"), "21", "java.exe"))!!.feature)
        assertEquals(8, readJdk(fakeJdk(File(base, "c"), "1.8.0_412"))!!.feature)
        assertNull(readJdk(File(base, "missing")))
        File(base, "nojava").mkdirs(); File(base, "nojava/release").writeText("JAVA_VERSION=\"17\"")
        assertNull(readJdk(File(base, "nojava")))
        // macOS .jdk bundle
        val bundle = File(base, "temurin-17.jdk")
        fakeJdk(File(bundle, "Contents/Home"), "17.0.9")
        assertEquals(File(bundle, "Contents/Home"), readJdk(bundle)!!.home)
    }

    @Test
    fun `finds JDKs newest first`() {
        val home = tempDir("home")
        val gradleJdks = File(home, ".gradle/jdks")
        fakeJdk(File(gradleJdks, "jdk-17"), "17.0.1")
        fakeJdk(File(gradleJdks, "jdk-21"), "21.0.2")
        File(gradleJdks, "junk").mkdirs()
        val found = findJdks(jdkLocations(home, emptyMap()).filter { it.path.path.startsWith(home.path) })
        assertEquals(listOf(21, 17), found.map { it.feature })
        assertTrue(found.all { it.label == "Gradle" })
    }

    private fun project(extra: String = ""): File = fakeProject(scoopsProperties = "brandUK.alias=a\n$extra")

    @Test
    fun `required JDK order`() {
        val root = project("jdkVersion=17\n")
        assertEquals(RequiredJdk(17, CONFIG_FILE), requiredJdk(root, loadProjectConfig(root)))
        File(root, "gradle").mkdirs()
        File(root, DAEMON_JVM_FILE).writeText("toolchainVersion=21\n")
        assertEquals(RequiredJdk(21, DAEMON_JVM_FILE), requiredJdk(root, loadProjectConfig(root)))
        assertNull(requiredJdk(project(), ProjectConfig()))
    }

    private val home = tempDir("home")

    @Test
    fun `mismatch is a problem`() {
        val root = project("jdkVersion=17\n")
        val jdk21 = fakeJdk(File(tempDir(), "jdk21"), "21.0.1")
        val check = checkJdk(root, loadProjectConfig(root), jdk21.path, emptyMap(), home) { emptyList() }
        assertEquals(listOf("JDK 21 selected but this project needs 17 (scoops.properties)"), check.problems)
    }

    @Test
    fun `daemon JVM file makes it a note`() {
        val root = project()
        File(root, "gradle").mkdirs()
        File(root, DAEMON_JVM_FILE).writeText("toolchainVersion=17\n")
        val jdk21 = fakeJdk(File(tempDir(), "jdk21"), "21.0.1")
        val check = checkJdk(root, loadProjectConfig(root), jdk21.path, emptyMap(), home) { emptyList() }
        assertTrue(check.problems.isEmpty(), check.problems.toString())
        assertTrue(check.notes.any { "Gradle picks JDK 17" in it })
    }

    @Test
    fun `not a JDK`() {
        val root = project()
        val dir = tempDir()
        val check = checkJdk(root, loadProjectConfig(root), dir.path, emptyMap(), home) { emptyList() }
        assertEquals(listOf("not a JDK: $dir"), check.problems)
    }

    @Test
    fun `auto-detect prefers the required version`() {
        val root = project("jdkVersion=17\n")
        val a = readJdk(fakeJdk(File(tempDir(), "a"), "21.0.1"), "X")!!
        val b = readJdk(fakeJdk(File(tempDir(), "b"), "17.0.1"), "Y")!!
        val check = checkJdk(root, loadProjectConfig(root), null, emptyMap(), home) { listOf(a, b) }
        assertEquals(b, check.jdk)
        assertTrue(check.ok)
        val none = checkJdk(root, loadProjectConfig(root), "", emptyMap(), home) { emptyList() }
        assertNull(none.jdk)
        assertTrue(none.problems.isNotEmpty())
    }

    @Test
    fun `org gradle java home note`() {
        val root = project()
        val jdk = fakeJdk(File(tempDir(), "jdk"), "17.0.1")
        File(root, "gradle.properties").writeText("org.gradle.java.home=${jdk.path.replace("\\", "\\\\")}\n")
        val check = checkJdk(root, loadProjectConfig(root), jdk.path, emptyMap(), home) { emptyList() }
        assertTrue(check.notes.any { it.startsWith("Gradle uses org.gradle.java.home=") }, check.notes.toString())
        assertTrue(check.problems.isEmpty())
    }

    @Test
    fun `wrapper version warning`() {
        val root = project()
        File(root, "gradle/wrapper").mkdirs()
        File(root, "gradle/wrapper/gradle-wrapper.properties")
            .writeText("distributionUrl=https\\://services.gradle.org/distributions/gradle-8.5-bin.zip\n")
        assertEquals("8.5", wrapperGradleVersion(root))
        val jdk = fakeJdk(File(tempDir(), "jdk"), "24.0.1")
        val check = checkJdk(root, loadProjectConfig(root), jdk.path, emptyMap(), home) { emptyList() }
        assertTrue(check.warnings.any { "newer than Gradle 8.5" in it }, check.warnings.toString())
        assertTrue(check.problems.isEmpty())
        assertEquals(21, maxJdkForGradle("8.7"))
        assertEquals(26, maxJdkForGradle("9.9.1"))
        assertNotNull(maxJdkForGradle("7.3"))
    }

    @Test
    fun `gradle 9 needs JDK 17`() {
        val root = project()
        File(root, "gradle/wrapper").mkdirs()
        File(root, "gradle/wrapper/gradle-wrapper.properties")
            .writeText("distributionUrl=https\\://services.gradle.org/distributions/gradle-9.1.0-all.zip\n")
        val jdk = fakeJdk(File(tempDir(), "jdk"), "11.0.2")
        val check = checkJdk(root, loadProjectConfig(root), jdk.path, emptyMap(), home) { emptyList() }
        assertTrue(check.warnings.any { "needs JDK 17" in it })
    }

    @Test
    fun `gradle environment sets JAVA_HOME`() {
        val jdk = readJdk(fakeJdk(File(tempDir(), "jdk"), "17.0.1"))!!
        val env = gradleEnvironment(jdk, mapOf("PATH" to "x"))
        assertEquals(jdk.home.absolutePath, env["JAVA_HOME"])
        assertEquals("x", env["PATH"])
    }
}
