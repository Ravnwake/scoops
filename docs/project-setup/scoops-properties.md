---
id: scoops-properties
title: scoops.properties
sidebar_position: 1
---

# `scoops.properties` reference

`scoops.properties` lives in the Android project root and is **committed**: it holds no secrets.
If it is missing, Scoops stops with "Missing `<path>`. Add it to the project root."

The app reads it again on every **Check only**, **Build** and **Refresh flavors**, so an edit applies
straight away, without reopening the project; the log says "scoops.properties changed, reloaded." The
command-line tool reads it on every run.

```properties
module=app
buildType=release
brandUK.alias=brand_uk
brandZA.alias=brand_za
# optional
outputDir=~/Releases/{project}/{date}
jdkVersion=17
keysDirProperty=releaseKeysDir
keysDirEnv=RELEASE_KEYS_DIR
keysDirRequired=true
keystoresInKeysDir=true
fastlane=true
```

| Key | Default | Example | What it does |
|---|---|---|---|
| `module` | `app` | `app` | The Gradle module that has the flavors. |
| `buildType` | `release` | `release` | The build type to build for every flavor. |
| `<flavor>.alias` | none | `brandUK.alias=brand_uk` | The key alias in that flavor's keystore. One line per flavor. |
| `outputDir` | none | `~/Releases/{project}/{date}` | Team default output folder. Each person can override it. See [Output](../output.md). |
| `jdkVersion` | none | `17` | The JDK feature version this project builds with. Must be a whole number. See [JDK and SDK](jdk-and-sdk.md). |
| `keysDirProperty` | none | `releaseKeysDir` | Gradle property name for a separate release keys folder. Turns on [Setup B](keys-folder.md). |
| `keysDirEnv` | none | `RELEASE_KEYS_DIR` | Environment variable your Gradle script also reads for the keys folder. |
| `keysDirRequired` | `false` | `true` | Refuse to build without a keys folder. |
| `keystoresInKeysDir` | `false` | `true` | Read `keystores.properties` from the keys folder when it has one. |
| `fastlane` | `false` | `true` | Save release notes in `fastlane/metadata/android` in the project, where fastlane reads them, instead of `~/.scoops/releases`. See [Release notes](../fastlane.md#release-notes). |

Booleans are `true` or `false`; anything other than `true` counts as `false`.

Scoops cannot read your Gradle script, so `scoops.properties` and your signing configs must agree:
the same aliases, and for Setup B the same property name, environment variable and
`keystoresInKeysDir` choice.
