package scoops

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/**
 * Scoops has no auto-updater: it only says a newer version exists and links to the download.
 * One request to GitHub, no IDs, no analytics.
 */
data class UpdateInfo(val latest: String, val url: String) {
    /** The website's download page when the site exists, else the GitHub release. */
    val downloadUrl: String get() = WEBSITE_URL.takeIf { it.isNotBlank() }?.trimEnd('/')?.let { "$it/download" } ?: url
}

const val LATEST_RELEASE_API = "https://api.github.com/repos/$GITHUB_REPO/releases/latest"
const val UPDATE_INTERVAL_MS = 24L * 60 * 60 * 1000

/** True when [latest] is a higher version than [current], compared numerically (1.10.0 > 1.9.0). */
fun isNewerVersion(latest: String, current: String): Boolean =
    compareVersions(latest.removePrefix("v"), current.removePrefix("v")) > 0

/** `tag_name` (without a leading `v`) and `html_url` from GitHub's latest-release response. */
fun parseLatestRelease(json: String): Pair<String, String>? {
    val tag = jsonScalar(json, "tag_name")?.removePrefix("v")?.trim() ?: return null
    val url = jsonScalar(json, "html_url") ?: return null
    if (!tag.matches(Regex("""\d+(\.\d+)*"""))) return null
    return tag to url
}

fun githubGet(url: String, current: String = ScoopsVersion.current): String? {
    val client = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(5))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build()
    val request = HttpRequest.newBuilder(URI(url))
        .timeout(Duration.ofSeconds(5))
        .header("Accept", "application/vnd.github+json")
        .header("User-Agent", "scoops/$current")
        .GET().build()
    val response = client.send(request, HttpResponse.BodyHandlers.ofString())
    return if (response.statusCode() == 200) response.body() else null
}

/** The newer release, or null. Any failure (offline, timeout, rate limit, bad JSON) is null, quietly. */
fun checkForUpdate(
    current: String = ScoopsVersion.current,
    http: (String) -> String? = { githubGet(it, current) },
): UpdateInfo? = runCatching {
    val body = http(LATEST_RELEASE_API) ?: return null
    val (tag, url) = parseLatestRelease(body) ?: return null
    if (isNewerVersion(tag, current)) UpdateInfo(tag, url) else null
}.getOrNull()

/** At most once a day. */
fun updateCheckDue(lastCheck: Long, now: Long): Boolean = now - lastCheck >= UPDATE_INTERVAL_MS || now < lastCheck
