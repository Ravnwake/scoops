package scoops

import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties

/** Personal per-project choices. Never holds passwords. */
data class ProjectPrefs(
    val flavors: List<String> = emptyList(),
    val apk: Boolean = true,
    val aab: Boolean = true,
    val workers: Int = 2,
    val outputDir: String = "",
    val keysDir: String = "",
    val javaHome: String = "",
    val cachedFlavors: List<String> = emptyList(),
)

fun defaultSettingsFile(home: File = userHome()): File = File(File(home, ".scoops"), "settings.properties")

/**
 * Personal settings in `~/.scoops/settings.properties`.
 *
 * The app and the CLI can run at the same time, so [save] reloads the file, applies only the keys this
 * object changed, writes a temp file next to it and moves it over the old one. A half-written file
 * never replaces a good one, and one process does not undo the other's changes.
 */
class Settings(val file: File) {
    /** Resolves the default file when called, not in a static initialiser (tests change `user.home`). */
    constructor() : this(defaultSettingsFile())

    private var props = load()
    private val changes = linkedMapOf<String, String?>()

    private fun load(): Properties = Properties().also { p ->
        if (file.isFile) file.inputStream().use { p.load(it) }
    }

    private fun get(key: String): String? = props.getProperty(key)

    private fun set(key: String, value: String?) {
        if (value == null) props.remove(key) else props.setProperty(key, value)
        changes[key] = value
    }

    // ---------------------------------------------------------------- global

    val recentProjects: List<String>
        get() = (0 until MAX_RECENT).mapNotNull { get("recent.$it")?.takeIf(String::isNotBlank) }.distinct()

    fun rememberProject(path: String) {
        val list = (listOf(path) + recentProjects.filter { it != path }).take(MAX_RECENT)
        for (i in 0 until MAX_RECENT) set("recent.$i", list.getOrNull(i))
    }

    /** Global JDK for Gradle. Blank means auto-detect. */
    var javaHome: String
        get() = get("javaHome") ?: ""
        set(value) = set("javaHome", value.trim().ifEmpty { null })

    var checkForUpdates: Boolean
        get() = get("checkForUpdates")?.toBooleanStrictOrNull() ?: true
        set(value) = set("checkForUpdates", value.toString())

    var lastUpdateCheck: Long
        get() = get("lastUpdateCheck")?.toLongOrNull() ?: 0L
        set(value) = set("lastUpdateCheck", value.toString())

    /** The newest release the last check found, as `<version> <url>`, so the notice survives restarts. */
    var knownUpdate: UpdateInfo?
        get() = get("knownUpdate")?.split(' ', limit = 2)?.takeIf { it.size == 2 }?.let { UpdateInfo(it[0], it[1]) }
        set(value) = set("knownUpdate", value?.let { "${it.latest} ${it.url}" })

    /** The update the user dismissed; the notice comes back for the next version. */
    var dismissedUpdate: String
        get() = get("dismissedUpdate") ?: ""
        set(value) = set("dismissedUpdate", value.ifEmpty { null })

    // ---------------------------------------------------------------- per project

    private fun key(project: File, field: String) = "${canonical(project)}#$field"

    fun prefs(project: File): ProjectPrefs {
        fun s(field: String) = get(key(project, field))
        fun list(field: String) = s(field)?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()
        val d = ProjectPrefs()
        return ProjectPrefs(
            flavors = list("flavors"),
            apk = s("apk")?.toBooleanStrictOrNull() ?: d.apk,
            aab = s("aab")?.toBooleanStrictOrNull() ?: d.aab,
            workers = s("workers")?.toIntOrNull()?.takeIf { it > 0 } ?: d.workers,
            outputDir = s("outputDir") ?: "",
            keysDir = s("keysDir") ?: "",
            javaHome = s("javaHome") ?: "",
            cachedFlavors = list("cachedFlavors"),
        )
    }

    fun setPrefs(project: File, prefs: ProjectPrefs) {
        fun put(field: String, value: String) {
            val k = key(project, field)
            if (get(k) != value.ifEmpty { null }) set(k, value.ifEmpty { null })
        }
        put("flavors", prefs.flavors.joinToString(","))
        put("apk", prefs.apk.toString())
        put("aab", prefs.aab.toString())
        put("workers", prefs.workers.toString())
        put("outputDir", prefs.outputDir.trim())
        put("keysDir", prefs.keysDir.trim())
        put("javaHome", prefs.javaHome.trim())
        put("cachedFlavors", prefs.cachedFlavors.joinToString(","))
    }

    /** JDK for one project: its own setting, else the global one, else null (auto-detect). */
    fun javaHomeFor(project: File): String? =
        prefs(project).javaHome.ifBlank { javaHome }.ifBlank { null }

    // ---------------------------------------------------------------- saving

    fun save() {
        if (changes.isEmpty()) return
        val dir = file.absoluteFile.parentFile
        dir.mkdirs()
        val merged = load()
        for ((k, v) in changes) if (v == null) merged.remove(k) else merged.setProperty(k, v)
        val tmp = File(dir, file.name + ".tmp")
        tmp.outputStream().use { merged.store(it, "Scoops settings. No passwords are stored here.") }
        try {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        props = merged
        changes.clear()
    }

    companion object {
        const val MAX_RECENT = 10
        fun canonical(f: File): String = runCatching { f.canonicalPath }.getOrDefault(f.absolutePath)
    }
}
