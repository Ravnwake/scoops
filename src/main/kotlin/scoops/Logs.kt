package scoops

import java.io.BufferedWriter
import java.io.Closeable
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

const val KEEP_LOG_FILES = 50
const val SCREEN_LOG_LINES = 5000

fun logsDir(home: File = userHome()): File = File(File(home, ".scoops"), "logs")

/** Replaces every password of 4+ characters with `****`. Gradle should never print one; this makes sure. */
class Redactor(secrets: Collection<String>) {
    private val secrets = secrets.filter { it.length >= 4 }.distinct().sortedByDescending { it.length }

    fun redact(line: String): String {
        var s = line
        for (secret in secrets) if (secret in s) s = s.replace(secret, "****")
        return s
    }

    companion object {
        val NONE = Redactor(emptyList())
    }
}

/** The full output of one scan or build, in `~/.scoops/logs/<project>-<yyyyMMdd-HHmmss>-<kind>.log`. */
class RunLog(val file: File, private val redactor: Redactor) : Closeable {
    private val out: BufferedWriter? = runCatching {
        file.parentFile.mkdirs()
        file.bufferedWriter(Charsets.UTF_8)
    }.getOrNull()

    @Synchronized
    fun line(text: String) {
        out?.apply { write(redactor.redact(text)); newLine() }
    }

    @Synchronized
    override fun close() {
        runCatching { out?.close() }
    }

    companion object {
        private val STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")

        fun open(
            project: String,
            kind: String,
            redactor: Redactor,
            now: LocalDateTime = LocalDateTime.now(),
            dir: File = logsDir(),
        ): RunLog {
            pruneLogs(dir, KEEP_LOG_FILES - 1)
            var f = File(dir, "${safeFolderPart(project)}-${now.format(STAMP)}-$kind.log")
            var n = 2
            while (f.exists()) f = File(dir, "${safeFolderPart(project)}-${now.format(STAMP)}-$kind-${n++}.log")
            return RunLog(f, redactor)
        }
    }
}

/** Keeps the newest [keep] log files in [dir] and deletes older ones. */
fun pruneLogs(dir: File, keep: Int = KEEP_LOG_FILES) {
    val logs = dir.listFiles { f -> f.isFile && f.name.endsWith(".log") } ?: return
    logs.sortedByDescending { it.lastModified() }.drop(keep.coerceAtLeast(0)).forEach { it.delete() }
}
