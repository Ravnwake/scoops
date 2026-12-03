package scoops

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KeysTest {
    private val optIn = "brandUK.alias=a\nkeysDirProperty=releaseKeysDir\nkeysDirEnv=RELEASE_KEYS_DIR\n"

    private fun project(props: String): AndroidProject = AndroidProject.open(fakeProject(scoopsProperties = props))

    private val noEnv = emptyMap<String, String>()
    private fun emptyGradleHome() = tempDir("gradle-home")

    @Test
    fun `no opt-in uses the project and refuses a folder`() {
        val p = project("brandUK.alias=a\n")
        val k = keysSetup(p, null, noEnv, emptyGradleHome())
        assertNull(k.keysDir)
        assertEquals(File(p.root, KEYSTORES_FILE), k.keystoresFile)
        assertEquals(p.moduleDir, k.storeBase)
        val e = assertFailsWith<ScoopsException> { keysSetup(p, tempDir().path, noEnv, emptyGradleHome()) }
        assertTrue("cannot be used" in e.message!!)
    }

    @Test
    fun `optional with nothing found uses the default`() {
        val p = project(optIn)
        val k = keysSetup(p, "", noEnv, emptyGradleHome())
        assertNull(k.keysDir)
        assertEquals(p.moduleDir, k.storeBase)
    }

    @Test
    fun `required with nothing found throws`() {
        val p = project(optIn + "keysDirRequired=true\n")
        val e = assertFailsWith<ScoopsException> { keysSetup(p, null, noEnv, emptyGradleHome()) }
        assertTrue("needs a release keys folder" in e.message!!)
    }

    @Test
    fun `on Windows a keys folder with cmd characters is refused`() {
        val p = project(optIn)
        val dir = File(tempDir(), "R&D 100%").apply { mkdirs() }
        val e = assertFailsWith<ScoopsException> { keysSetup(p, dir.path, noEnv, emptyGradleHome(), windows = true) }
        assertTrue("contains & %" in e.message!!, e.message)
        assertTrue("Scoops setting" in e.message!!, e.message)
        // macOS and Linux run gradlew directly, without a shell: the same folder is fine there.
        assertEquals(dir, keysSetup(p, dir.path, noEnv, emptyGradleHome(), windows = false).keysDir)
    }

    @Test
    fun `missing folder throws with its source`() {
        val p = project(optIn)
        val missing = File(tempDir(), "nope")
        val e = assertFailsWith<ScoopsException> { keysSetup(p, missing.path, noEnv, emptyGradleHome()) }
        assertEquals("release keys folder not found: $missing (from Scoops setting)", e.message)
    }

    @Test
    fun `lookup order and sources`() {
        val p = project(optIn)
        val fromSetting = tempDir("k1")
        val fromUser = tempDir("k2")
        val fromProject = tempDir("k3")
        val fromEnv = tempDir("k4")
        val gradleHome = emptyGradleHome()
        val env = mapOf("RELEASE_KEYS_DIR" to fromEnv.path)

        assertEquals(fromEnv, keysSetup(p, null, env, gradleHome).keysDir)
        assertEquals("RELEASE_KEYS_DIR", keysSetup(p, null, env, gradleHome).source)

        File(p.root, "gradle.properties").writeText("releaseKeysDir=${fromProject.path.replace("\\", "\\\\")}\n")
        keysSetup(p, null, env, gradleHome).let {
            assertEquals(fromProject, it.keysDir); assertEquals("gradle.properties", it.source)
        }

        val userProps = File(gradleHome, "gradle.properties")
        userProps.writeText("releaseKeysDir=${fromUser.path.replace("\\", "\\\\")}\n")
        keysSetup(p, null, env, gradleHome).let {
            assertEquals(fromUser, it.keysDir); assertEquals(userProps.path, it.source)
        }

        keysSetup(p, fromSetting.path, env, gradleHome).let {
            assertEquals(fromSetting, it.keysDir); assertEquals("Scoops setting", it.source)
            assertEquals(fromSetting, it.storeBase)
        }
    }

    @Test
    fun `tilde is expanded`() {
        val p = project(optIn)
        val home = tempDir("home")
        val keys = File(home, "release-keys").apply { mkdirs() }
        assertEquals(keys, keysSetup(p, "~/release-keys", noEnv, emptyGradleHome(), home).keysDir)
    }

    @Test
    fun `keystores in keys dir with and without the file`() {
        val p = project(optIn + "keystoresInKeysDir=true\n")
        val dir = tempDir("keys")
        assertEquals(File(p.root, KEYSTORES_FILE), keysSetup(p, dir.path, noEnv, emptyGradleHome()).keystoresFile)
        File(dir, KEYSTORES_FILE).writeText("")
        assertEquals(File(dir, KEYSTORES_FILE), keysSetup(p, dir.path, noEnv, emptyGradleHome()).keystoresFile)
    }

    @Test
    fun `gradle command passes the keys folder and continue`() {
        val p = project(optIn)
        val dir = File(tempDir(), "keys with space").apply { mkdirs() }
        val k = keysSetup(p, dir.path, noEnv, emptyGradleHome())
        val tasks = gradleTasks(p, listOf("brandUK", "brandDE"), apk = true, aab = true)
        assertEquals(
            listOf(":app:assembleBrandUKRelease", ":app:bundleBrandUKRelease", ":app:assembleBrandDERelease", ":app:bundleBrandDERelease"),
            tasks,
        )
        val cmd = gradleCommand(p, tasks, 3, k, windows = false)
        assertTrue("-PreleaseKeysDir=${dir.absolutePath}" in cmd)
        assertTrue("--continue" in cmd)
        assertTrue("--max-workers=3" in cmd)
        assertTrue("--console=plain" in cmd)
        assertTrue("-q" !in cmd)
        assertEquals(listOf("cmd.exe", "/d", "/c", ".\\gradlew.bat"), gradleCommand(p, tasks, 1, k, windows = true).take(4))
    }
}
