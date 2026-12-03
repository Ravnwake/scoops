---
id: intro
title: Introduction
sidebar_position: 1
slug: /
---

# Scoops

Scoops builds the selected **release flavors** of an Android app in **one Gradle run**, after
checking that every flavor can actually be signed. It is for apps with many product flavors (one
per country, brand or customer) where each flavor has its own keystore.

What it does, in order:

1. Checks the JDK, the Android SDK and the project's git state.
2. Reads the flavor list from the project itself (no typing flavor names).
3. Opens each selected flavor's keystore with its password and checks the alias, the key password
   and the certificate's expiry date, **before** you wait for a build.
4. Runs one Gradle command with `--continue`, so one broken flavor does not stop the others.
5. Copies the APK/AAB files of the flavors that succeeded to the output folder you chose, with a
   `scoops-build-<flavor>.json` record next to them.

Scoops comes as a desktop app (Windows and macOS) and a command-line tool. Both use the same engine
and the same saved settings.

## What Scoops does not do

- **It does not sign anything.** Your project's Gradle signing configs do the signing; Scoops only
  checks the inputs first. See [Keystores](project-setup/keystores.md).
- It does not read your `build.gradle`. The flavor aliases in `scoops.properties` and your Gradle
  signing configs must agree.
- It does not upload to Google Play or any store. Use it together with fastlane for that; see
  [Scoops and fastlane](fastlane.md).

Scoops is not related to Scoop, the Windows package manager.
