package scoops

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UpdatesTest {
    private val sample = """
        {
          "url": "https://api.github.com/repos/o/scoops/releases/1",
          "html_url": "https://github.com/o/scoops/releases/tag/v1.10.0",
          "tag_name": "v1.10.0",
          "name": "Scoops 1.10.0",
          "assets": [ { "browser_download_url": "https://x/Scoops-1.10.0.msi" } ]
        }
    """.trimIndent()

    @Test
    fun `version comparison is numeric`() {
        assertTrue(isNewerVersion("1.10.0", "1.9.0"))
        assertTrue(isNewerVersion("v1.0.1", "1.0.0"))
        assertFalse(isNewerVersion("1.0.0", "1.0.0"))
        assertFalse(isNewerVersion("0.9", "1.0.0"))
        assertTrue(isNewerVersion("2", "1.9.9"))
    }

    @Test
    fun `parses the github response`() {
        assertEquals("1.10.0" to "https://github.com/o/scoops/releases/tag/v1.10.0", parseLatestRelease(sample))
        assertNull(parseLatestRelease("{}"))
        assertNull(parseLatestRelease("""{"tag_name":"nightly","html_url":"x"}"""))
    }

    @Test
    fun `newer release is reported`() {
        var asked: String? = null
        val info = checkForUpdate("1.9.0") { asked = it; sample }
        assertEquals(UpdateInfo("1.10.0", "https://github.com/o/scoops/releases/tag/v1.10.0"), info)
        assertEquals(LATEST_RELEASE_API, asked)
        assertNull(checkForUpdate("1.10.0") { sample })
    }

    @Test
    fun `any failure is null`() {
        assertNull(checkForUpdate("1.0.0") { throw java.io.IOException("offline") })
        assertNull(checkForUpdate("1.0.0") { null })
        assertNull(checkForUpdate("1.0.0") { "not json" })
        assertNull(checkForUpdate("1.0.0") { throw RuntimeException("rate limited") })
    }

    @Test
    fun `once a day`() {
        val day = UPDATE_INTERVAL_MS
        assertTrue(updateCheckDue(0, 10 * day))
        assertFalse(updateCheckDue(10 * day, 10 * day + day - 1))
        assertTrue(updateCheckDue(10 * day, 11 * day))
        assertTrue(updateCheckDue(20 * day, 10 * day)) // clock went backwards
    }
}
