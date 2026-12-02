---
id: cli
title: Command-line tool
sidebar_position: 7
---

# Command-line tool

```text
scoops [--project DIR] [--flavors a,b | --all] [--apk] [--aab] [--output DIR] [--keys DIR]
       [--java-home DIR] [--workers N] [--list] [--dry-run]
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
| `--list` | Print the flavors and exit. |
| `--dry-run` | Run every check and print the Gradle command, without building. |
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
Copied brandUK 2.3.1 (231) -> /path/build/queued-releases/brandUK
Copied brandZA 2.3.1 (231) -> /path/build/queued-releases/brandZA
Log: /Users/you/.scoops/logs/ShopApp-20260304-143005-build.log
```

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
