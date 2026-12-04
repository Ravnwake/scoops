# Changelog

All notable changes to Scoops are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and versions follow MAJOR.MINOR.BUILD.

## [Unreleased]

### Added

- Build history: every built flavor gets a line in `~/.scoops/history/<project>.jsonl` (the build
  record plus the output folder). The app shows it under **History**; the command-line tool has
  `--history` (with `--flavors` and `--json`).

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
