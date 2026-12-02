---
id: development
title: Development
sidebar_position: 11
---

# Development

See also [CONTRIBUTING.md](../CONTRIBUTING.md).

## Commands

| | Windows | macOS |
|---|---|---|
| Tests | `gradlew.bat test` | `./gradlew test` |
| Run the app | `gradlew.bat run` | `./gradlew run` |
| CLI | `gradlew.bat installCli` | `./gradlew installCli` |
| CLI zip | `gradlew.bat cliZip` | `./gradlew cliZip` |
| Installer | `gradlew.bat packageMsi` | `./gradlew packageDmg renameDmg` |
| Either OS | `packageDistributionForCurrentOS` | |

Each installer format can only be built on its own OS.

- MSI: `build\compose\binaries\main\msi\Scoops-<version>.msi`.
- DMG: `build/compose/binaries/main/dmg/Scoops-<version>-<arm64|x64>.dmg`. `renameDmg` adds the CPU.
- CLI: `build/install/scoops` and `build/distributions/scoops-cli-<version>.zip`. The CLI only needs
  the Kotlin standard library and the machine's Java, so one zip serves every OS.

The app bundles a Java 17 runtime (from the JDK 17 toolchain, downloaded automatically if needed).

## The Intel DMG

The DMG bundles a runtime for the CPU of the JDK that ran Gradle, so an Apple Silicon build only runs
on Apple Silicon. To build `x64`:

- on an Intel Mac or the Intel CI runner: `./gradlew packageDmg renameDmg`; or
- on Apple Silicon, under Rosetta with an x64 JDK (install Rosetta with
  `softwareupdate --install-rosetta` and an x64 JDK 17, for example the macOS x64 Temurin package):

  ```sh
  JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17-x64.jdk/Contents/Home \
    arch -x86_64 ./gradlew --no-daemon packageDmg renameDmg
  ```

  `compose.desktop.currentOs` and the toolchain then pick x64.

## Signing modes on macOS

Without `scoops.mac.signingIdentity`, the app is **ad-hoc signed** (`codesign --sign -`) before the DMG
is made: Apple Silicon refuses unsigned code. With the Gradle properties
`scoops.mac.signingIdentity`, `scoops.mac.notarization.appleId`, `.password` and `.teamId` set, the
build switches to Developer ID signing with the hardened-runtime entitlements in
`packaging/macos/`, and `notarizeDmg` notarizes. CI fills these from secrets; never put them in
build files.

## Icons

`icons/scoops.png` (1024×1024) is the source. To replace the placeholder, drop in a new PNG and run:

```sh
./gradlew generateIcons
```

It writes `scoops.ico` (16–256 px) and `scoops.icns` (`ic07`–`ic10`) in pure Java, so no Mac tool is
needed. Commit all three. `drawPlaceholderIcon` redraws the placeholder.

## CI

`.github/workflows/build.yml` runs on pushes, pull requests and `v*` tags, on Windows, macOS Apple
Silicon (`macos-latest`) and macOS Intel (`macos-15-intel`): tests, `installCli`, the CLI smoke test
(`ci/cli-smoke.sh`), then `packageMsi` or `packageDmg renameDmg` and a `codesign --verify` of the app
inside each DMG. The MSI, both DMGs and the CLI zip are uploaded as workflow artifacts. Tags also
create a draft release: see [Releasing](releasing.md).
