package scoops

import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter

data class FlavorVersion(val versionName: String?, val versionCode: String?) {
    /** `2.3.1 (231)` */
    fun label(): String = listOfNotNull(versionName, versionCode?.let { "($it)" }).joinToString(" ")
}

fun apkDir(project: AndroidProject, flavor: String): File =
    File(project.moduleDir, "build/outputs/apk/$flavor/${project.config.buildType}")

fun bundleDir(project: AndroidProject, flavor: String): File =
    File(project.moduleDir, "build/outputs/bundle/${variantName(flavor, project.config.buildType)}")

internal fun jsonUnescape(s: String): String {
    val sb = StringBuilder()
    var i = 0
    while (i < s.length) {
        val c = s[i]
        if (c == '\\' && i + 1 < s.length) {
            when (val n = s[i + 1]) {
                'n' -> sb.append('\n'); 't' -> sb.append('\t'); 'r' -> sb.append('\r')
                'b' -> sb.append('\b'); 'f' -> sb.append('\u000c')
                'u' -> if (i + 5 < s.length) {
                    sb.append(s.substring(i + 2, i + 6).toInt(16).toChar()); i += 4
                }
                else -> sb.append(n)
            }
            i += 2
        } else {
            sb.append(c); i++
        }
    }
    return sb.toString()
}

private val STRING_VALUE = """"((?:[^"\\]|\\.)*)""""

// Compiled once per key: reading the history looks up several keys on every line.
private val stringPatterns = ConcurrentHashMap<String, Regex>()
private val scalarPatterns = ConcurrentHashMap<String, Regex>()

internal fun jsonStrings(json: String, key: String): List<String> =
    stringPatterns.getOrPut(key) { Regex(""""${Regex.escape(key)}"\s*:\s*$STRING_VALUE""") }
        .findAll(json).map { jsonUnescape(it.groupValues[1]) }.toList()

internal fun jsonScalar(json: String, key: String): String? =
    scalarPatterns.getOrPut(key) { Regex(""""${Regex.escape(key)}"\s*:\s*(?:$STRING_VALUE|(-?\d+))""") }.find(json)?.let { m ->
        m.groupValues[1].takeIf { m.groups[1] != null }?.let(::jsonUnescape) ?: m.groupValues[2]
    }

/**
 * The flavor's version: from the APK `output-metadata.json`, else from the newest merged
 * `AndroidManifest.xml` (the exact folder differs between AGP versions), else null. The manifest
 * route also covers AAB-only builds.
 */
fun readVersion(project: AndroidProject, flavor: String): FlavorVersion? {
    val meta = File(apkDir(project, flavor), "output-metadata.json")
    if (meta.isFile) {
        val json = meta.readText()
        val name = jsonScalar(json, "versionName")
        val code = jsonScalar(json, "versionCode")
        if (name != null || code != null) return FlavorVersion(name, code)
    }
    val xml = mergedManifest(project, flavor)?.readText() ?: return null
    val name = Regex("""android:versionName\s*=\s*"([^"]*)"""").find(xml)?.groupValues?.get(1)
    val code = Regex("""android:versionCode\s*=\s*"([^"]*)"""").find(xml)?.groupValues?.get(1)
    return if (name == null && code == null) null else FlavorVersion(name, code)
}

/** The newest merged `AndroidManifest.xml` Gradle wrote for the flavor's variant (`build/intermediates/merged_manifest*`). */
fun mergedManifest(project: AndroidProject, flavor: String): File? {
    val variant = variantName(flavor, project.config.buildType)
    return File(project.moduleDir, "build/intermediates").listFiles()
        ?.filter { it.isDirectory && it.name.startsWith("merged_manifest") }
        ?.map { File(it, variant) }
        ?.filter { it.isDirectory }
        ?.flatMap { dir -> dir.walkTopDown().filter { it.isFile && it.name == "AndroidManifest.xml" }.toList() }
        ?.maxByOrNull { it.lastModified() }
}

/** A tiny JSON writer, enough for the build record. [pretty] false writes one line (for JSONL). */
class JsonWriter(private val pretty: Boolean = true) {
    private val sb = StringBuilder()
    private val first = ArrayDeque<Boolean>()
    private var indent = 0

    private fun newline() { if (pretty) { sb.append('\n'); repeat(indent) { sb.append("  ") } } }

    private fun beforeValue(key: String?) {
        if (first.isNotEmpty()) {
            if (!first.last()) sb.append(',')
            first[first.lastIndex] = false
            newline()
        }
        if (key != null) sb.append(quote(key)).append(if (pretty) ": " else ":")
    }

    fun obj(key: String? = null, body: JsonWriter.() -> Unit): JsonWriter = apply {
        beforeValue(key); sb.append('{'); first.addLast(true); indent++
        body(); indent--; val empty = first.removeLast(); if (!empty) newline(); sb.append('}')
    }

    fun arr(key: String? = null, body: JsonWriter.() -> Unit): JsonWriter = apply {
        beforeValue(key); sb.append('['); first.addLast(true); indent++
        body(); indent--; val empty = first.removeLast(); if (!empty) newline(); sb.append(']')
    }

    fun value(key: String?, v: Any?): JsonWriter = apply {
        beforeValue(key)
        sb.append(
            when (v) {
                null -> "null"
                is Boolean, is Int, is Long -> v.toString()
                else -> quote(v.toString())
            }
        )
    }

    override fun toString() = sb.toString()

    companion object {
        fun quote(s: String): String {
            val sb = StringBuilder("\"")
            for (c in s) when {
                c == '"' -> sb.append("\\\"")
                c == '\\' -> sb.append("\\\\")
                c == '\n' -> sb.append("\\n")
                c == '\r' -> sb.append("\\r")
                c == '\t' -> sb.append("\\t")
                c < ' ' || c == '\u2028' || c == '\u2029' -> sb.append("\\u%04x".format(c.code))
                else -> sb.append(c)
            }
            return sb.append('"').toString()
        }
    }
}

fun sha256(file: File): String {
    val md = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buf = ByteArray(1 shl 16)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            md.update(buf, 0, n)
        }
    }
    return md.digest().joinToString("") { "%02x".format(it) }
}

data class BuildRecord(
    val scoopsVersion: String,
    val project: String,
    val flavor: String,
    val buildType: String,
    val version: FlavorVersion?,
    val git: GitState?,
    val builtAt: OffsetDateTime,
    val files: List<File>,
) {
    /** SHA-256 of [files], computed once for the build record and the history line. */
    val hashes: List<String> by lazy { files.map(::sha256) }
}

fun buildRecordJson(r: BuildRecord): String = JsonWriter().obj { recordFields(r) }.toString() + "\n"

private fun JsonWriter.recordFields(r: BuildRecord) {
    value("scoopsVersion", r.scoopsVersion)
    value("project", r.project)
    value("flavor", r.flavor)
    value("buildType", r.buildType)
    value("versionName", r.version?.versionName)
    value("versionCode", r.version?.versionCode)
    value("gitCommit", r.git?.commit)
    value("gitBranch", r.git?.branch)
    value("gitDirty", r.git?.let { it.dirtyFiles > 0 })
    value("builtAt", r.builtAt.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))
    arr("files") {
        for ((f, hash) in r.files.zip(r.hashes)) obj {
            value("name", f.name)
            value("bytes", f.length())
            value("sha256", hash)
        }
    }
}

/**
 * One history line: the build record plus where the files went, which project folder built them and,
 * from Scoops 1.1.0, the id shared by the flavors of one build.
 */
fun historyLineJson(r: BuildRecord, outputDir: File, projectDir: File, buildId: String? = null): String =
    JsonWriter(pretty = false).obj {
        recordFields(r)
        value("outputDir", outputDir.absolutePath)
        value("projectDir", projectDir.absolutePath)
        buildId?.let { value("buildId", it) }
    }.toString()

/** `scoops-build-<flavor>.json` in [dir]. */
fun buildRecordFile(dir: File, flavor: String): File = File(dir, "scoops-build-${safeFolderPart(flavor)}.json")

/** Writes `scoops-build-<flavor>.json` into [dir]. */
fun writeBuildRecord(dir: File, record: BuildRecord): File {
    val f = buildRecordFile(dir, record.flavor)
    f.writeText(buildRecordJson(record))
    return f
}
