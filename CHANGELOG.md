# Changelog

All notable changes to Scoops are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and versions follow MAJOR.MINOR.BUILD.

## [Unreleased]

## [1.1.0] - 2026-12-04

### Added

- Build history: every built flavor gets a line in `~/.scoops/history/<project>.jsonl` (the build
  record plus the output folder). The app shows it under **History**, one row per build with its
  flavors inside, a filter by flavor, version, branch, commit or date, and the newest 20 builds
  first. The command-line tool has `--history` (with `--flavors` and `--json`).
- Release notes, saved per flavor as `<flavor>/en-US/changelogs/<versionCode>.txt` in
  `~/.scoops/releases/<project>`, or with `fastlane=true` in `scoops.properties` in the project's
  `fastlane/metadata/android`, where fastlane `supply` reads them. After a build, the app
  drafts them from git (since the last build of those flavors, else the latest tag, else up to the
  last 10 commits) for editing, with a warning past Google Play's 500 characters. The command-line
  tool takes `--notes FILE`, and `--json` reports each flavor's `releaseNotes` file.
- Build progress: while Gradle runs, the app's status shows how many flavors are done ("3/8
  flavor(s) done, 1 failed"), and the app log and the command-line tool print a `Scoops:` line as
  each flavor finishes or fails.
- Debuggable release warning: when the module's `build.gradle` / `build.gradle.kts` turns
  `debuggable` on for the build type, the app asks before building (**Build anyway** or
  **Cancel**) and the command-line tool prints a `WARN` line. After the build, flavors whose merged
  manifest has `android:debuggable="true"` are marked, and `--json` has a `debuggable` field.
- A hint when Gradle fails with "Inconsistent JVM-target compatibility": Kotlin followed the JDK that
  runs Gradle. It names the JDK used and the fixes (`jdkVersion`, a matching JDK, or
  `kotlin { jvmToolchain(17) }`); `--json` has `jvmTargetMismatch`.

### Changed

- The app uses Material icons for the flavor status marks and the **Recent** / **Detected** menus.

### Fixed

- **Check keystores** now answers in the status line ("Checked 8 keystore(s): all OK."), counting
  every flavor, selected or not. Before, a click gave no sign it had run.
- Edits to `scoops.properties` apply on the next **Check only**, **Build** or **Refresh flavors**.
  Before, the app kept the settings from when the project was opened until it was opened again.
- A malformed `.properties` file, usually a hand-written Windows path such as `sdk.dir=C:\users\...`
  (read as a broken `\u` escape), now shows which file could not be read instead of closing the app.

## [1.0.0] - 2026-12-03

### Added

- Desktop app (Windows and macOS) and command-line tool sharing one engine and one settings file.
- Reads the release flavors from the Android project and builds the selected ones in one Gradle run
  with `--continue`.
- Checks the JDK, the Android SDK, git state and every flavor's keystore (password, alias, key
  password, certificate expiry) before Gradle runs.
- Separate release keys folder support (`keysDirProperty`), passed to Gradle with `-P`.
- Output folders with placeholders, including `{versionName}` and `{versionCode}`, and a
  `scoops-build-<flavor>.json` build record next to the files.
- Log file for every scan and build, with passwords masked.
- A hint when Gradle fails to sign a flavor whose keystore check passed: the Gradle signing config
  probably reads a different file, alias or password.
- `--json` for the command-line tool: the result (each flavor's status, version and absolute file
  paths) as JSON on stdout, with everything else on stderr. Also works with `--list`.
- Optional daily update check.
