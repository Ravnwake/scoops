---
id: using-the-app
title: Using the app
sidebar_position: 5
---

# Using the app

![Scoops window](img/screenshot.png)

## Project row

Type or paste the project folder and press **Enter**, pick one from **Recent ▾**, or use
**Browse...**. Below it: the module and build type, the SDK folder, and the git branch, commit and
number of uncommitted changes. Git warnings (uncommitted changes, `keystores.properties` not
ignored or committed) show in amber and never block a build.

**Refresh flavors** runs the Gradle scan again. Use it after adding or renaming flavors. Scoops
otherwise shows the flavors from the last scan, so projects open instantly.

## Output folder

Leave it empty to use the team default (`outputDir` in `scoops.properties`, shown as "(team
default)") or the built-in `build/queued-releases` ("(default)"). The text below shows where the
first selected flavor's files will go. See [Output](output.md) for placeholders.

## Release keys folder

Only shown when the project uses [Setup B](project-setup/keys-folder.md). The placeholder shows a
folder Scoops found elsewhere, for example `~/release-keys (from ~/.gradle/gradle.properties)`.
The text below says which folder is used and that it is passed to Gradle with `-P`.

## Flavors

Tick flavors, or use **All** / **None** (they act on the filtered list). **Filter flavors** narrows
the list. Each row ends with its keystore mark:

- ✓ green: the keystore opens and the alias and key are fine
- ⚠ amber: a warning, such as a certificate that expires soon
- ✗ red: a problem that blocks the build, explained under the row

**Check keystores** forgets the cached results and checks every flavor's keystore again, selected or
not, and the status line sums it up: "Checked 8 keystore(s): all OK." or "7 OK, 1 with a
warning". Scoops also checks them by itself when a project opens and before every build, and
re-opens a keystore when it or `keystores.properties` changes.

## Options and JDK

**APK** and **AAB (bundle)** choose what to build. **Gradle workers** sets `--max-workers`.

**JDK for Gradle** is saved per project; leave it empty to auto-detect. **Detected ▾** lists every
JDK Scoops found. See [JDK and SDK](project-setup/jdk-and-sdk.md).

## Check only, Build and Cancel

**Check only** runs every check, shows each flavor's result under its row and prints the Gradle
command in the log, without building. **Build** does the same checks and, if all pass, runs Gradle,
then copies the outputs. Nothing is built when any check fails. **Cancel** stops Gradle and its
child processes. While Gradle runs, the status shows how many flavors are done.

If the module's `build.gradle` (or `build.gradle.kts`) turns `debuggable` on for the build type, for
example `debuggable true` in `release { }`, **Build** first asks: **Cancel** or **Build anyway**.
**Check only** shows it as a warning. Scoops reads the file as text, so a value set through a variable
or a plugin is missed. After the build, Scoops also checks each flavor's merged manifest for
`android:debuggable="true"`, which catches every way of turning it on, and marks those flavors ⚠.

After a build, **Open output folder** opens the output folder (their shared parent if there are
several). **Open log file** opens the full log of the last scan or build.

## Updates and About

When a newer Scoops exists, a bar at the top says so, with **Download** and **Dismiss** (hidden until
the next version). **About** shows the version, links, and the "Check for updates automatically"
setting with a **Check now** button.
