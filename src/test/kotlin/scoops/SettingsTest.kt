package scoops

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class SettingsTest {
    @Test
    fun `round trip`() {
        val file = File(tempDir(), ".scoops/settings.properties")
        val project = tempDir("proj")
        val s = Settings(file)
        s.javaHome = "/opt/jdk17"
        s.rememberProject(project.path)
        val prefs = ProjectPrefs(listOf("uk", "de"), apk = false, aab = true, workers = 4, outputDir = "~/R", keysDir = "/keys", javaHome = "/jdk", cachedFlavors = listOf("de", "fr", "uk"))
        s.setPrefs(project, prefs)
        s.save()

        val r = Settings(file)
        assertEquals("/opt/jdk17", r.javaHome)
        assertEquals(listOf(project.path), r.recentProjects)
        assertEquals(prefs, r.prefs(project))
        assertEquals("/jdk", r.javaHomeFor(project))
        assertEquals("/opt/jdk17", r.javaHomeFor(tempDir("other")))
        assertFalse(File(file.parentFile, "settings.properties.tmp").exists())
    }

    @Test
    fun `defaults for an unknown project`() {
        val s = Settings(File(tempDir(), "s.properties"))
        assertEquals(ProjectPrefs(), s.prefs(tempDir()))
        assertNull(s.javaHomeFor(tempDir()))
        assertEquals(true, s.checkForUpdates)
    }

    @Test
    fun `recent projects are capped and most recent first`() {
        val s = Settings(File(tempDir(), "s.properties"))
        for (i in 1..12) s.rememberProject("/p$i")
        s.rememberProject("/p5")
        assertEquals(10, s.recentProjects.size)
        assertEquals("/p5", s.recentProjects.first())
        assertEquals(listOf("/p5", "/p12", "/p11"), s.recentProjects.take(3))
    }

    @Test
    fun `two writers keep each other's changes`() {
        val file = File(tempDir(), "s.properties")
        val project = tempDir("proj")
        val a = Settings(file)
        val b = Settings(file)
        a.javaHome = "/a"
        b.setPrefs(project, ProjectPrefs(flavors = listOf("uk")))
        a.save()
        b.save()
        val r = Settings(file)
        assertEquals("/a", r.javaHome)
        assertEquals(listOf("uk"), r.prefs(project).flavors)
        assertFalse(File(file.parentFile, "s.properties.tmp").exists())
    }

    @Test
    fun `no-arg constructor resolves user home when called`() {
        val old = System.getProperty("user.home")
        val home = tempDir("home")
        try {
            System.setProperty("user.home", home.path)
            assertEquals(File(home, ".scoops/settings.properties"), Settings().file)
        } finally {
            System.setProperty("user.home", old)
        }
    }
}
