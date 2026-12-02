package scoops

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SdkTest {
    @Test
    fun `sdk dir from local properties`() {
        val root = tempDir()
        val sdk = tempDir("sdk")
        // Escaped the way Android Studio writes it (C\:\\Users\\...), using this machine's path.
        val escaped = sdk.path.replace("\\", "\\\\").replace(":", "\\:")
        File(root, "local.properties").writeText("sdk.dir=$escaped\n")
        assertEquals(SdkInfo(sdk, "local.properties"), androidSdkDir(root, emptyMap()))
    }

    @Test
    fun `windows style escaped path is unescaped`() {
        val root = tempDir()
        File(root, "local.properties").writeText("sdk.dir=C\\:\\\\Users\\\\me\\\\AppData\\\\Local\\\\Android\\\\Sdk\n")
        val props = java.util.Properties().apply { File(root, "local.properties").inputStream().use { load(it) } }
        assertEquals("C:\\Users\\me\\AppData\\Local\\Android\\Sdk", props.getProperty("sdk.dir"))
    }

    @Test
    fun `environment fallbacks`() {
        val root = tempDir()
        val a = tempDir("a")
        val b = tempDir("b")
        assertEquals(SdkInfo(a, "ANDROID_HOME"), androidSdkDir(root, mapOf("ANDROID_HOME" to a.path, "ANDROID_SDK_ROOT" to b.path)))
        assertEquals(SdkInfo(b, "ANDROID_SDK_ROOT"), androidSdkDir(root, mapOf("ANDROID_SDK_ROOT" to b.path)))
        // local.properties pointing nowhere falls through to the environment.
        File(root, "local.properties").writeText("sdk.dir=${File(a, "missing").path.replace("\\", "\\\\")}\n")
        assertEquals(SdkInfo(b, "ANDROID_SDK_ROOT"), androidSdkDir(root, mapOf("ANDROID_SDK_ROOT" to b.path)))
    }

    @Test
    fun `not found`() {
        assertNull(androidSdkDir(tempDir(), mapOf("ANDROID_HOME" to File(tempDir(), "nope").path)))
        assertEquals("Android SDK not found. Open the project once in Android Studio, or set ANDROID_HOME.", SDK_NOT_FOUND)
    }
}
