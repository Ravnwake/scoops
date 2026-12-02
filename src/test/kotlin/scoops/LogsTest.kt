package scoops

import java.io.File
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LogsTest {
    @Test
    fun `redactor masks passwords of four or more characters`() {
        val r = Redactor(listOf("hunter22", "abc", "hunter2"))
        assertEquals("pass=**** short=abc", r.redact("pass=hunter22 short=abc"))
        assertEquals("****", r.redact("hunter2"))
        assertEquals("nothing", Redactor.NONE.redact("nothing"))
    }

    @Test
    fun `log file is redacted`() {
        val dir = tempDir("logs")
        val log = RunLog.open("My App", "build", Redactor(listOf("s3cret")), LocalDateTime.of(2026, 1, 2, 3, 4, 5), dir)
        log.line("signing with s3cret")
        log.close()
        assertEquals("My App-20260102-030405-build.log", log.file.name)
        assertEquals("signing with ****", log.file.readText().trim())
    }

    @Test
    fun `only the newest 50 logs are kept`() {
        val dir = tempDir("logs")
        for (i in 1..60) File(dir, "p-$i-build.log").apply { writeText("x"); setLastModified(1_000_000L * i) }
        File(dir, "other.txt").writeText("keep")
        val log = RunLog.open("p", "scan", Redactor.NONE, dir = dir)
        log.close()
        val logs = dir.listFiles { f -> f.name.endsWith(".log") }!!
        assertEquals(50, logs.size)
        assertTrue(File(dir, "p-60-build.log").exists())
        assertFalse(File(dir, "p-11-build.log").exists())
        assertTrue(File(dir, "other.txt").exists())
    }
}
