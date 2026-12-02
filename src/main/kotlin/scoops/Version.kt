package scoops

import java.util.Properties

/** The public GitHub repository, `owner/name`. The only place the owner is written down. */
const val GITHUB_REPO = "Ravnwake/scoops"

/** The project website. Blank until it exists; the download link then points at the GitHub release. */
const val WEBSITE_URL = "https://scoops.ravnwake.dev"

/** Ko-fi page name. Blank hides the Ko-fi link. */
const val KOFI_NAME = "ravnwake"

const val GITHUB_URL = "https://github.com/$GITHUB_REPO"

const val NOT_SCOOP_NOTE = "Not related to Scoop, the Windows package manager."

object ScoopsVersion {
    /** The version written into `scoops/version.properties` by the build. */
    val current: String by lazy {
        val props = Properties()
        ScoopsVersion::class.java.getResourceAsStream("/scoops/version.properties")?.use { props.load(it) }
        props.getProperty("version")?.trim()?.takeIf { it.isNotEmpty() } ?: "0.0.0"
    }
}
