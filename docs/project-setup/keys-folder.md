---
id: keys-folder
title: Separate keys folder (Setup B)
sidebar_position: 3
---

# Setup B: a separate release keys folder

Many teams keep release keystores out of the app repo, for example in a private "keys" repo that
only release managers clone. Setup B lets Scoops and Gradle find that folder the same way.

## 1. Opt in, in `scoops.properties`

```properties
keysDirProperty=releaseKeysDir
keysDirEnv=RELEASE_KEYS_DIR
# optional
keysDirRequired=true
keystoresInKeysDir=true
```

## 2. The Gradle snippet

> **Must match `scoops.properties`.** The property name (`releaseKeysDir`), the environment variable
> (`RELEASE_KEYS_DIR`) and `keystoresInKeysDir` in the snippet must be the same as in
> `scoops.properties`. Scoops cannot read the Gradle script to check this.

Groovy (`app/build.gradle`):

```groovy
// Must match scoops.properties: keysDirProperty, keysDirEnv and keystoresInKeysDir.
def keysDirValue = providers.gradleProperty("releaseKeysDir")
        .orElse(providers.environmentVariable("RELEASE_KEYS_DIR")).getOrNull()
def keysDir = keysDirValue ? rootProject.file(keysDirValue) : null
def keystoresInKeysDir = true

def keystoresFile = rootProject.file("keystores.properties")
if (keysDir && keystoresInKeysDir && new File(keysDir, "keystores.properties").exists()) {
    keystoresFile = new File(keysDir, "keystores.properties")
}
def keys = new Properties()
if (keystoresFile.exists()) {
    keystoresFile.withInputStream { keys.load(it) }
}

def storeFileFor = { String flavor, String fallback ->
    def path = keys.getProperty("${flavor}.storeFile", fallback)
    keysDir ? keysDir.toPath().resolve(path).normalize().toFile() : file(path)
}
def passwordFor = { String flavor -> keys.getProperty("${flavor}.password", "") }

// in each signing config:
// brandUK {
//     storeFile storeFileFor("brandUK", "../keys/UK/missing.jks")
//     storePassword passwordFor("brandUK")
//     keyAlias "brand_uk"
//     keyPassword passwordFor("brandUK")
// }
```

Kotlin DSL (`app/build.gradle.kts`):

```kotlin
import java.util.Properties

// Must match scoops.properties: keysDirProperty, keysDirEnv and keystoresInKeysDir.
val keysDirValue = providers.gradleProperty("releaseKeysDir")
    .orElse(providers.environmentVariable("RELEASE_KEYS_DIR")).orNull
val keysDir: File? = keysDirValue?.takeIf { it.isNotBlank() }?.let { rootProject.file(it) }
val keystoresInKeysDir = true

val keystoresFile: File = keysDir?.resolve("keystores.properties")
    ?.takeIf { keystoresInKeysDir && it.exists() }
    ?: rootProject.file("keystores.properties")
val keys = Properties().apply {
    if (keystoresFile.exists()) keystoresFile.inputStream().use { load(it) }
}

fun storeFileFor(flavor: String, fallback: String): File {
    val path = keys.getProperty("$flavor.storeFile", fallback)
    return keysDir?.toPath()?.resolve(path)?.normalize()?.toFile() ?: file(path)
}
fun passwordFor(flavor: String): String = keys.getProperty("$flavor.password", "")

android {
    signingConfigs {
        create("brandUK") {
            storeFile = storeFileFor("brandUK", "../keys/UK/missing.jks")
            storePassword = passwordFor("brandUK")
            keyAlias = "brand_uk"
            keyPassword = passwordFor("brandUK")
        }
    }
}
```

With a keys folder, relative `storeFile` paths resolve from the **keys folder**.

## 3. Each developer, once

1. Clone the keys repo, for example to `~/release-keys`.
2. Put `keystores.properties` either in the project root, or (with `keystoresInKeysDir=true`) in the
   keys folder.
3. Tell Gradle and Scoops where the folder is, **once**, in `~/.gradle/gradle.properties`
   (`C:\Users\<you>\.gradle\gradle.properties` on Windows):

   ```properties
   releaseKeysDir=/Users/you/release-keys
   ```

   Android Studio builds use it too, and Scoops picks it up, so you set it in one place.

## Where Scoops looks (same order as Gradle)

1. The **Release keys folder** field in the app (or `--keys` in the CLI): source "Scoops setting".
2. `releaseKeysDir` in `~/.gradle/gradle.properties` (or `$GRADLE_USER_HOME/gradle.properties`).
3. `releaseKeysDir` in the project's `gradle.properties`.
4. The `RELEASE_KEYS_DIR` environment variable.

`~` is expanded by Scoops (Gradle itself would not expand it). Whatever the source, Scoops **always
passes the folder to Gradle** as `-PreleaseKeysDir=<absolute folder>`, so Gradle cannot pick a
different one.

## `keystoresInKeysDir`

With `keystoresInKeysDir=true`, Scoops reads `<keys folder>/keystores.properties` if it exists and
falls back to the project root's file otherwise, exactly like the snippet. If the keys folder is a
git repo, Scoops also warns when that copy of `keystores.properties` is not gitignored or committed.

## Situations and results

| Situation | Result |
|---|---|
| No `keysDirProperty` and no folder set | Setup A: project keystores. |
| No `keysDirProperty` but a folder is set | Error: "this project keeps its keys in the project ... cannot be used". |
| `keysDirProperty` set, folder found | That folder is used and passed with `-P`. |
| `keysDirProperty` set, nothing found, not required | Project keystores are used. |
| `keysDirRequired=true`, nothing found | Error: "this project needs a release keys folder. Clone the keys repo and set its folder." |
| Folder set but missing | Error: "release keys folder not found: `<path>` (from `<source>`)". |
