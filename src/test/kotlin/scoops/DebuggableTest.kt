package scoops

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DebuggableTest {
    private fun project(gradleFile: String, text: String, buildType: String? = null): AndroidProject {
        val root = fakeProject(scoopsProperties = "module=app\n" + (buildType?.let { "buildType=$it\n" } ?: ""))
        File(root, "app/$gradleFile").writeText(text)
        return AndroidProject.open(root)
    }

    private val groovy = """
        android {
            signingConfigs {
                release { storeFile file("x") }
            }
            buildTypes {
                debug {
                    debuggable true
                }
                release {
                    minifyEnabled true
                    // debuggable true
                    /* debuggable true
                       still a comment */
                    signingConfig signingConfigs.release
                    DEBUGGABLE
                }
            }
        }
    """.trimIndent()

    @Test
    fun `finds debuggable true in the release block of build gradle`() {
        val p = project("build.gradle", groovy.replace("DEBUGGABLE", "debuggable true"))
        val found = debuggableInGradle(p)!!
        assertEquals(15, found.line)
        assertEquals("build.gradle line 15 makes the release build debuggable", found.message())
    }

    @Test
    fun `comments, debuggable false and the debug block do not count`() {
        assertNull(debuggableInGradle(project("build.gradle", groovy.replace("DEBUGGABLE", "debuggable false"))))
        assertNull(debuggableInGradle(project("build.gradle", groovy.replace("DEBUGGABLE", ""))))
    }

    @Test
    fun `kotlin dsl and the configured build type`() {
        val kts = """
            android {
                buildTypes {
                    getByName("release") { isMinifyEnabled = true }
                    create("staging") {
                        isDebuggable = true
                    }
                }
            }
        """.trimIndent()
        assertNull(debuggableInGradle(project("build.gradle.kts", kts)))
        assertEquals(5, debuggableInGradle(project("build.gradle.kts", kts, buildType = "staging"))?.line)
    }

    @Test
    fun `no gradle file is no warning`() {
        assertNull(debuggableInGradle(AndroidProject.open(fakeProject())))
    }

    @Test
    fun `a built flavor is debuggable when its merged manifest says so`() {
        val p = AndroidProject.open(fakeProject())
        assertFalse(builtDebuggable(p, "brandUK"))
        File(p.moduleDir, "build/intermediates/merged_manifest/brandUKRelease/processBrandUKReleaseMainManifest/AndroidManifest.xml")
            .apply { parentFile.mkdirs() }
            .writeText("""<manifest><application android:debuggable="true" android:label="Shop"/></manifest>""")
        assertTrue(builtDebuggable(p, "brandUK"))
        assertFalse(builtDebuggable(p, "brandDE"))
    }

    @Test
    fun `strings keep their slashes`() {
        assertEquals("url \"http://x\" \n", stripGradleComments("url \"http://x\" // note\n"))
    }
}
