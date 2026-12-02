---
id: jdk-and-sdk
title: JDK and Android SDK
sidebar_position: 4
---

# JDK and Android SDK

## Choosing the JDK

The JDK Scoops picks starts Gradle (it becomes `JAVA_HOME` for the Gradle run).

**Your choice**, in this order:

1. The **JDK for Gradle** field (saved per project), or `--java-home` in the CLI for one run.
2. The global JDK setting (`javaHome` in the settings file).
3. Empty: auto-detect.

**Auto-detect** picks, in this order: a found JDK whose version equals the one the project needs;
else `JAVA_HOME`; else Android Studio's bundled JDK; else the newest JDK found. It looks in
Android Studio's `jbr` folder, `/Library/Java/JavaVirtualMachines` (macOS), the usual
`C:\Program Files\...` vendor folders (Windows), `~/.gradle/jdks`, `~/.sdkman/candidates/java`,
`~/.jdks` (IntelliJ) and `JAVA_HOME`. The **Detected** menu lists them all.

**What the project needs**, in this order:

1. `toolchainVersion` in `gradle/gradle-daemon-jvm.properties` (Gradle's daemon JVM criteria).
2. `jdkVersion` in `scoops.properties`.

If the selected JDK differs from `jdkVersion`, that is a problem: "JDK 21 selected but this project
needs 17 (scoops.properties)". With `gradle-daemon-jvm.properties`, Gradle picks the build JDK
itself, so a different JDK is fine and Scoops only adds a note.

If `org.gradle.java.home` is set in the project's or your user `gradle.properties`, Gradle uses
that for the build and Scoops notes it: "the JDK setting only starts the Gradle client".

Scoops warns (without blocking) when the JDK is newer than the project's Gradle wrapper can run on,
which shows up as "Unsupported class file major version". The newest JDK per Gradle version:

| Gradle | JDK |
|---|---|
| 7.3 | 17 |
| 7.6 | 19 |
| 8.3 | 20 |
| 8.5 | 21 |
| 8.8 | 22 |
| 8.10 | 23 |
| 8.14 | 24 |
| 9.1 | 25 |
| 9.4 | 26 |

Gradle 9 needs at least JDK 17 to run.

## Android SDK detection

Scoops finds the SDK from `sdk.dir` in the project's `local.properties`, else `ANDROID_HOME`, else
`ANDROID_SDK_ROOT`. It must be an existing folder; otherwise:

> Android SDK not found. Open the project once in Android Studio, or set ANDROID_HOME.

This catches the most common "works in the terminal, fails in the app" case: apps started from the
Start menu or Finder do not get your shell's environment, so `ANDROID_HOME` from `.zshrc` is not
visible to them. Opening the project once in Android Studio writes `local.properties`, which fixes
it for good.
