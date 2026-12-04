---
id: output
title: Output, records and logs
sidebar_position: 6
---

# Output, build records and logs

## Which output folder

The first one that is set wins:

1. `--output` (CLI, this run only)
2. Your **Output folder** for this project (saved per person)
3. `outputDir` in `scoops.properties` (team default)
4. `build/queued-releases`

Relative paths resolve from the project root. `~`, `~/...` and `~\...` mean your home folder.

## Placeholders

| Placeholder | Example | |
|---|---|---|
| `{project}` | `ShopApp` | The project folder's name |
| `{date}` | `2026-03-04` | Build date |
| `{time}` | `143005` | Build time, HHmmss |
| `{buildType}` | `release` | |
| `{flavor}` | `brandUK` | |
| `{versionName}` | `2.3.1` | Filled in after the build |
| `{versionCode}` | `231` | Filled in after the build |

A `/<flavor>` subfolder is added unless the template contains `{flavor}`:

| Template | brandUK's files go to |
|---|---|
| `~/Releases/{project}/{date}` | `~/Releases/ShopApp/2026-03-04/brandUK` |
| `~/Releases/{flavor}-{versionName}` | `~/Releases/brandUK-2.3.1` |

The version comes from the APK's `output-metadata.json`, or from the merged `AndroidManifest.xml`
for AAB-only builds. If it is unknown, the placeholder becomes `unknown-version`. Characters Windows
does not allow in folder names become `_`.

## What gets copied

- Only flavors whose Gradle tasks all succeeded. **A failed flavor copies nothing**, so it never
  ships an old build.
- APKs: the files listed in `output-metadata.json` (so stale APKs with old names are left behind);
  without that file, every `.apk` in the folder.
- AAB: the newest `.aab` in the bundle folder.
- Existing files in the output folder are overwritten.

## Build record

Next to the files, `scoops-build-<flavor>.json`:

```json
{
  "scoopsVersion": "1.0.0",
  "project": "ShopApp",
  "flavor": "brandUK",
  "buildType": "release",
  "versionName": "2.3.1",
  "versionCode": "231",
  "gitCommit": "6ce4897...",
  "gitBranch": "main",
  "gitDirty": false,
  "builtAt": "2026-03-04T14:30:05+02:00",
  "files": [
    { "name": "app-brandUK-release.apk", "bytes": 12345678, "sha256": "..." }
  ]
}
```

## Build history

Every flavor Scoops builds also gets one line in `~/.scoops/history/<project>.jsonl`, kept apart
from the output folders so it survives when those are moved or deleted. Each line is the build
record above on one line, plus `outputDir` (where the files went), `projectDir` (the project
folder, so two projects with the same name stay apart) and `buildId` (the same for every flavor of
one build). Failed flavors are not recorded.

In the app, **History** (next to "Open output folder") lists the project's builds, newest first, one
row per build. Click a build of several flavors to show them; **Open folder** opens the folder
holding them. The filter matches flavor, version, branch, commit or date (`2026-12-04`, `09:12`);
every word must match, and builds open to show the matching flavors. The newest 20 builds show
first, **Show older** adds more. Lines without a `buildId`, from before it was added, count as one
build when they share the commit and were written within five minutes of each other.

On the command line, [`scoops --history`](cli.md) lists one line per flavor.

## Log files

Every scan and build writes its full output (passwords masked) to
`~/.scoops/logs/<project>-<yyyyMMdd-HHmmss>-<scan|build>.log`. The newest 50 are kept. The window
shows the last 5000 lines.

## Settings

Personal settings are in `~/.scoops/settings.properties`:

| OS | Path |
|---|---|
| Windows | `C:\Users\<you>\.scoops\settings.properties` |
| macOS | `/Users/<you>/.scoops/settings.properties` |

They hold recent projects and, per project, the selected flavors, APK/AAB, workers, output folder,
keys folder, JDK and the last flavor scan. **No passwords.** The app and the CLI share the file
and can run at the same time.
