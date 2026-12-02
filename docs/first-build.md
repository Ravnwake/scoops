---
id: first-build
title: Your first build
sidebar_position: 3
---

# Your first build

This walks through building two flavors, `brandUK` and `brandZA`, of a project whose release
keystores sit next to the project.

## 1. Add `scoops.properties` (committed)

In the Android project root:

```properties
module=app
buildType=release
brandUK.alias=brand_uk
brandZA.alias=brand_za
```

One `<flavor>.alias` line per flavor: the key alias inside that flavor's keystore. All keys are in
the [scoops.properties reference](project-setup/scoops-properties.md).

## 2. Add `keystores.properties` (gitignored, on your machine only)

```properties
brandUK.storeFile=../keys/uk.jks
brandUK.password=<the brandUK password>
brandZA.storeFile=../keys/za.jks
brandZA.password=<the brandZA password>
```

Relative `storeFile` paths resolve from the module folder (`app/`), exactly like Gradle's `file()`.
Add `keystores.properties` to `.gitignore`. Your `app/build.gradle` reads the same file for its
signing configs: see [Keystores](project-setup/keystores.md).

## 3. Open the project

Start Scoops, paste the project folder into **Android project** and press Enter (or use
**Browse...**). Scoops checks the JDK, the SDK and git, then reads the flavor list from Gradle. The
first scan can take a minute. Scoops remembers the list, so the next time the project opens at once.

## 4. Pick flavors and check

Tick `brandUK` and `brandZA` and click **Check only**. Each row shows the result:

- ✓ "OK, alias brand_uk, keystore uk.jks"
- ⚠ a warning that does not block the build, such as "certificate expires on 2026-12-28"
- ✗ a problem to fix first, such as "keystore could not be opened: wrong password or damaged file"

## 5. Build

Click **Build 2 flavor(s)**. The log shows Gradle's output as it runs. When it is done:

```text
Copied brandUK 2.3.1 (231) -> /path/to/project/build/queued-releases/brandUK
Copied brandZA 2.3.1 (231) -> /path/to/project/build/queued-releases/brandZA
```

Click **Open output folder** to see the files and the `scoops-build-<flavor>.json` records.

The same build from the command line:

```sh
scoops --flavors brandUK,brandZA
```
