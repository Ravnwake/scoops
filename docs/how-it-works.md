---
id: how-it-works
title: How it works
sidebar_position: 8
---

# How a build works

```mermaid
flowchart LR
  A[JDK, SDK, git checks] --> B[Flavor scan]
  B --> C[Preflight: keystores, aliases, output folders]
  C -->|all OK| D[One Gradle run with --continue]
  C -->|any problem| X[Stop: nothing is built]
  D --> E[Read task results]
  E --> F[Copy outputs of succeeded flavors + build record]
```

1. **Checks.** The JDK (see [JDK and SDK](project-setup/jdk-and-sdk.md)), the Android SDK, and git
   (commit, branch, uncommitted changes, whether `keystores.properties` is ignored). Git findings are
   warnings only.
2. **Scan.** `gradlew :app:tasks --all --console=plain -q`; every `assemble<Flavor>Release` or
   `bundle<Flavor>Release` task is a flavor. The list is cached per project.
3. **Preflight**, for each selected flavor: an alias in `scoops.properties`, an entry in
   `keystores.properties` with a `storeFile` that exists and a password, the keystore check (see
   [Keystores](project-setup/keystores.md)), and an output folder that can be created (checked without
   creating anything). Any problem stops everything: nothing is built.
4. **One Gradle run**, built as an argument list (never one string):

   ```text
   gradlew :app:assembleBrandUKRelease :app:bundleBrandUKRelease ... \
     [-PreleaseKeysDir=<folder>] --continue --max-workers=2 --console=plain
   ```

   `--continue` lets the other flavors build when one fails. Output streams to the window, the
   console and the log file, with passwords masked.
5. **Task results.** Scoops reads the `> Task :app:... [UP-TO-DATE|FROM-CACHE|NO-SOURCE|SKIPPED|FAILED]`
   lines. If Gradle exits with 0, every flavor succeeded. Otherwise a flavor succeeded only if each of
   its requested tasks ran and none failed.
6. **Copy.** See [Output](output.md): only succeeded flavors, files from `output-metadata.json`, the
   newest AAB, then the build record.
