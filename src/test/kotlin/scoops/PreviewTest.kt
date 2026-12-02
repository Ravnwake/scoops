package scoops

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Renders the window headless to a PNG, to check the layout (screen capture is not available).
 * Skipped unless -Dscoops.preview.project=<android project> and -Dscoops.preview.out=<png> are set.
 */
class PreviewTest {
    @Test
    fun `render the app`() {
        val projectPath = System.getProperty("scoops.preview.project")?.takeIf { it.isNotBlank() } ?: return
        val out = System.getProperty("scoops.preview.out")?.takeIf { it.isNotBlank() } ?: return

        val oldHome = System.getProperty("user.home")
        val home = tempDir("preview-home")
        System.setProperty("user.home", home.path)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            runBlocking {
                // The test JVM runs on the JDK 17 toolchain: use it as JAVA_HOME so auto-detect finds a JDK.
                val env = System.getenv() + ("JAVA_HOME" to System.getProperty("java.home"))
                val state = AppState(scope, Settings(), home = home, env = env, http = { null })
                assertNotNull(state.openProject(projectPath)).join()
                state.keystoreJob?.join()
                assertTrue(state.flavors.isNotEmpty(), "scan failed: ${state.status}")
                state.selected.clear()
                state.selected.addAll(state.flavors.take(2))
                state.outputDir = "~/Releases/{project}/{date}"
                assertNotNull(state.check()).join()
                state.keystoreJob?.join()
                delay(300) // let the log flush

                val scene = ImageComposeScene(1150, 800, Density(1f)) {
                    ScoopsTheme { App(state) { _, _ -> null } }
                }
                try {
                    scene.render(0)
                    scene.render(500_000_000)
                    val image = scene.render(1_000_000_000)
                    val png = image.encodeToData(EncodedImageFormat.PNG)!!.bytes
                    File(out).apply { parentFile?.mkdirs() }.writeBytes(png)
                    println("Preview written to $out")
                } finally {
                    scene.close()
                }
            }
        } finally {
            scope.cancel()
            System.setProperty("user.home", oldHome)
        }
    }
}
