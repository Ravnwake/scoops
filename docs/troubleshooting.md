---
id: troubleshooting
title: Troubleshooting
sidebar_position: 9
---

# Troubleshooting

## Android SDK not found

"Android SDK not found. Open the project once in Android Studio, or set ANDROID_HOME." Usually shows
in the app while the terminal works: desktop apps do not get your shell's environment. Open the
project once in Android Studio (it writes `sdk.dir` to `local.properties`).

## gradlew is not executable

"gradlew is not executable. Run: chmod +x gradlew". The file lost its executable bit, often after a
checkout on Windows. Run `chmod +x gradlew`, and commit it with
`git update-index --chmod=+x gradlew` so it stays fixed for everyone.

## Unsupported class file major version

The JDK is newer than the project's Gradle version can run on. Pick an older JDK in **JDK for
Gradle** (or `--java-home`), set `jdkVersion` in `scoops.properties`, or upgrade the Gradle wrapper.
Scoops warns about this before the build.

## Inconsistent JVM-target compatibility

Gradle stops with "Inconsistent JVM-target compatibility detected for tasks
'compileBrandUKReleaseJavaWithJavac' (17) and 'compileBrandUKReleaseKotlin' (24)". Java compiles for
the version in `compileOptions`, but when the module sets no Kotlin `jvmTarget` or toolchain, Kotlin
compiles for the JDK that runs Gradle. So it works in Android Studio (whose Gradle JDK matches) and fails
when Scoops starts Gradle with a newer JDK, for example JDK 25, which Kotlin turns into target 24.
Scoops shows a hint under the failed flavors (and `jvmTargetMismatch` in `--json`).

Fix it either way:

- **In Scoops, no Gradle change:** set `jdkVersion=17` (Java's number) in
  [`scoops.properties`](project-setup/scoops-properties.md) so auto-detect picks a JDK 17 for everyone
  (the next Check only or Build picks it up), or choose a JDK 17 in **JDK for Gradle** (`--java-home`)
  on your machine. See [JDK and Android SDK](project-setup/jdk-and-sdk.md).
- **In the project, as Kotlin suggests:** give Kotlin and Java the same toolchain in the module's
  `build.gradle`, so the build no longer depends on which JDK starts Gradle:

  ```groovy
  kotlin {
      jvmToolchain(17)
  }
  ```

  (`kotlin { jvmToolchain(17) }` in `build.gradle.kts` too.) Gradle then compiles with a JDK 17,
  downloading one if a toolchain resolver is set up.

## Keystore could not be opened: wrong password or damaged file

The `<flavor>.password` in `keystores.properties` does not open the keystore, or `storeFile` points
at something that is not a keystore.

## Alias not found

"alias brand_uk not found. Aliases in this keystore: ...". Fix `<flavor>.alias` in
`scoops.properties` (and the `keyAlias` in your signing config) to one of the listed aliases.

## The key password differs from the store password

Scoops and the Gradle snippets use one password for both. Change the key password to the store
password with `keytool -keypasswd`, or adapt your Gradle script and expect this check to fail.

## Gradle could not sign it, but Scoops' keystore check passed

Scoops opened the keystore with the alias and password from `scoops.properties` and
`keystores.properties`, but Gradle failed to sign the flavor ("Keystore was tampered with", "Failed to
read key", "No key with alias" and similar). Gradle's signing config reads something else. Common
causes: it reads a different or renamed properties file, uses another `keyAlias`, or points
`storeFile` at another keystore. Make the signing config read the same file and values; see
[Keystores](project-setup/keystores.md).

## Windows: the release keys folder path contains & or %

On Windows Gradle starts through `cmd.exe`, which treats `& | < > ^ %` specially, so a keys folder
path with one of them (for example `C:\R&D\keys`) cannot be passed to Gradle safely. Scoops stops
before running anything. Rename or move the folder. macOS is not affected.

## 401 from a private Maven feed

A 401 or 403 in the log while Gradle downloads dependencies is a **Gradle credentials** issue, not
Scoops. Check the feed credentials in `~/.gradle/gradle.properties` or the environment variables
your build reads. Remember that apps started from the Start menu or Finder do not see variables set
in your shell profile.

## macOS: "Scoops is damaged and can't be opened"

Run `xattr -cr /Applications/Scoops.app` in Terminal, then open it again (and use **Open Anyway** in
Privacy & Security, see [Install](install.md)).

## macOS: which DMG?

`arm64` is for Apple Silicon (M1 and newer), `x64` for Intel. About This Mac shows the chip. The
wrong one does not start.

## Windows: SmartScreen warning

New releases can show "Windows protected your PC" until they build up reputation. Click **More
info**, then **Run anyway**.

## Building the MSI: WiX

`gradlew.bat packageMsi` downloads WiX itself. If that fails (for example behind a proxy), install
WiX Toolset 3.14 and try again.
