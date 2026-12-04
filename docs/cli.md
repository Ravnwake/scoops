---
id: cli
title: Command-line tool
sidebar_position: 7
---

# Command-line tool

```text
scoops [--project DIR] [--flavors a,b | --all] [--apk] [--aab] [--output DIR] [--keys DIR]
       [--java-home DIR] [--workers N] [--notes FILE] [--list] [--dry-run] [--json]
scoops --history [--project DIR] [--flavors a,b] [--json]
scoops --help | --version | --check-update
```

On Windows the command is `scoops.bat`; it behaves the same.

| Option | Meaning |
|---|---|
| `--project DIR` | The Android project. Default: the current folder. |
| `--flavors a,b` | Flavors to build. Unknown names are an error. |
| `--all` | Every flavor. |
| `--apk`, `--aab` | What to build. Neither means both. |
| `--output DIR` | Output folder for this run (not saved). |
| `--keys DIR` | Release keys folder for this run (not saved). |
| `--java-home DIR` | JDK for this run (not saved). |
| `--workers N` | Gradle `--max-workers`. Default 2. |
| `--notes FILE` | Release notes: after the build, write the file's text as each built flavor's `<versionCode>.txt` changelog, in `~/.scoops/releases/<project>/...` or, with `fastlane=true` in `scoops.properties`, in `fastlane/metadata/android/...`. A missing file is an error before anything runs; over 500 characters is a warning. See [Release notes](fastlane.md#release-notes). |
| `--list` | Print the flavors and exit. |
| `--dry-run` | Run every check and print the Gradle command, without building. |
| `--json` | Print the result as JSON on stdout, for scripts and fastlane. Everything else goes to stderr. With `--list`, a JSON array of flavors. Not with `--dry-run`. See [JSON output](#json-output). |
| `--history` | Print what Scoops built for the project, newest first, and exit. With `--flavors`, only those flavors. With `--json`, a JSON array of the stored [history](output.md#build-history) lines. |
| `--check-update` | Say whether a newer Scoops exists, and exit. The CLI never checks on its own. |
| `--version`, `--help` | |

Without `--flavors` or `--all`, in a terminal, Scoops shows a numbered list and accepts numbers,
names or `all`. Without a terminal (CI, pipes) that is an error.

After the checks pass (also with `--dry-run`), Scoops remembers the project and saves the selected
flavors, formats and workers, shared with the app. `--output`, `--keys` and `--java-home` are
one-off overrides and are not saved.

## Example

```text
$ scoops --flavors brandUK,brandZA --aab
JDK 17.0.12 (Android Studio) at /Applications/Android Studio.app/Contents/jbr/Contents/Home
SDK /Users/you/Library/Android/sdk (from local.properties)
git main @ 6ce4897
Reading flavors...
OK   brandUK alias=brand_uk keystore=uk.jks out=/path/build/queued-releases/brandUK
OK   brandZA alias=brand_za keystore=za.jks out=/path/build/queued-releases/brandZA
$ /path/gradlew :app:bundleBrandUKRelease :app:bundleBrandZARelease --continue --max-workers=2 --console=plain
...
Scoops: brandZA built (1/2 flavor(s) done)
...
Scoops: brandUK built (2/2 flavor(s) done)
Copied brandUK 2.3.1 (231) -> /path/build/queued-releases/brandUK
Copied brandZA 2.3.1 (231) -> /path/build/queued-releases/brandZA
Log: /Users/you/.scoops/logs/ShopApp-20260304-143005-build.log
```

While Gradle runs, a `Scoops:` line marks each flavor as it finishes or fails, with the count so far.
Gradle builds several flavors at once, so they can finish in any order.

## History

```text
$ scoops --history --flavors brandUK
2026-03-04 14:30  brandUK  2.3.1 (231)  main@6ce4897  /path/build/queued-releases/brandUK
2026-02-11 09:02  brandUK  2.3.0 (230)  main@1a2b3c4  /path/build/queued-releases/brandUK
```

`--history` only reads the history file: it runs no checks and no Gradle.

## JSON output

With `--json`, stdout holds only the result, printed once the build is over, so a script can read it
directly. The checks, the Gradle output and the `Log:` line go to stderr.

```json
{
  "scoopsVersion": "1.0.0",
  "project": "ShopApp",
  "buildType": "release",
  "ok": false,
  "gitCommit": "6ce4897...",
  "gitBranch": "main",
  "gitDirty": false,
  "log": "/Users/you/.scoops/logs/ShopApp-20260304-143005-build.log",
  "flavors": [
    {
      "flavor": "brandUK",
      "status": "built",
      "versionName": "2.3.1",
      "versionCode": "231",
      "debuggable": false,
      "outputDir": "/path/build/queued-releases/brandUK",
      "record": "/path/build/queued-releases/brandUK/scoops-build-brandUK.json",
      "releaseNotes": "/path/fastlane/metadata/android/brandUK/en-US/changelogs/231.txt",
      "files": [
        { "name": "app-brandUK-release.aab", "path": "/path/build/queued-releases/brandUK/app-brandUK-release.aab", "bytes": 12345678 }
      ]
    },
    { "flavor": "brandZA", "status": "failed", "signingMismatch": true, "jvmTargetMismatch": false }
  ]
}
```

- `status` is `built`, `failed` or `no-output`. Flavors are listed in the order they were selected.
- `signingMismatch` is `true` when Gradle failed with a signing error although the keystore check
  passed (see [Troubleshooting](troubleshooting.md)).
- `jvmTargetMismatch` is `true` when Gradle failed with "Inconsistent JVM-target compatibility" (see
  [Troubleshooting](troubleshooting.md#inconsistent-jvm-target-compatibility)).
- `releaseNotes` is the changelog file written by `--notes`, or `null`.
- `debuggable` is `true` when the flavor's merged manifest has `android:debuggable="true"`. Scoops
  also prints a `WARN` line before the build when the module's Gradle file makes the build type
  debuggable. Neither stops the build.
- Paths are absolute. The field names match the [build record](output.md); the file hashes are in the
  record (`record`).
- If Scoops stops before building (a failed check, an unknown flavor), stdout stays empty, stderr has
  `error: <message>` and the exit code is 1.

## Exit codes

| Code | Meaning |
|---|---|
| 0 | Everything was built and copied (or `--list`, `--dry-run`, `--help` ...). |
| 1 | An error (printed as `error: <message>`), a failed check (nothing built), or a flavor that failed or produced no output. |

## Using Scoops in CI

Write `keystores.properties` from secrets at runtime (never echo it), then run the CLI:

```yaml
- name: Release builds
  env:
    KEYSTORES_PROPERTIES: ${{ secrets.KEYSTORES_PROPERTIES }}
  run: |
    printf '%s' "$KEYSTORES_PROPERTIES" > keystores.properties
    curl -fsSLo scoops.zip https://github.com/Ravnwake/scoops/releases/download/v1.0.0/scoops-cli-1.0.0.zip
    unzip -q scoops.zip -d "$RUNNER_TEMP"
    "$RUNNER_TEMP/scoops/bin/scoops" --flavors brandUK,brandZA --aab --output build/release-out
```
