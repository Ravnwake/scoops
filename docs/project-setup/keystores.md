---
id: keystores
title: Keystores (Setup A)
sidebar_position: 2
---

# Keystores

## `keystores.properties`

A local file, **never committed**, with two lines per flavor:

```properties
brandUK.storeFile=../keys/uk.jks
brandUK.password=<password>
```

- `storeFile`: the keystore (JKS or PKCS12). Relative paths resolve from the module folder (`app/`),
  like Gradle's `file()`. Absolute paths work too.
- `password`: used for **both** the store and the key. If your key has a different password, Scoops
  reports "the key password differs from the store password".

Add it to `.gitignore`:

```gitignore
keystores.properties
```

Scoops warns when it is not gitignored, and warns more strongly when it is committed ("Remove it
from the repo and rotate the passwords.").

## Setup A: keys in the project

This is the default when `scoops.properties` has no `keysDirProperty`. Scoops reads
`<project>/keystores.properties` and resolves `storeFile` from `app/`.

A matching `app/build.gradle.kts`:

```kotlin
import java.util.Properties

val keys = Properties().apply {
    val f = rootProject.file("keystores.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun passwordFor(flavor: String): String = keys.getProperty("$flavor.password", "")

android {
    signingConfigs {
        create("brandUK") {
            storeFile = file(keys.getProperty("brandUK.storeFile", "../keys/missing.jks"))
            storePassword = passwordFor("brandUK")
            keyAlias = "brand_uk" // must match brandUK.alias in scoops.properties
            keyPassword = passwordFor("brandUK")
        }
    }
    productFlavors {
        create("brandUK") { signingConfig = signingConfigs.getByName("brandUK") }
    }
}
```

## The keystore check

Scoops opens each keystore with its password before Gradle runs and checks:

| Message | Meaning |
|---|---|
| keystore could not be opened: wrong password or damaged file | The password in `keystores.properties` is wrong, or the file is not a keystore. |
| alias brand_uk not found. Aliases in this keystore: a, b | `<flavor>.alias` does not match. The real aliases are listed. |
| the key password differs from the store password | Scoops and the Gradle snippet use one password for both. |
| the entry brand_uk is not a private key | The alias points at a certificate only. |
| certificate expires on 2026-12-28 (warning) | Expires within 90 days. Android still installs apps signed with it, so this never blocks. |
| certificate expired on ... (warning) | Same, already expired. |

**When it runs**: when a project opens (in the background, for every flavor), on **Check only** and
**Build**, and when you click **Check keystores**. The CLI checks the selected flavors on every run.

**The cache cannot go stale.** Results are kept in memory only, keyed by the keystore's path, size
and modified time, the `keystores.properties` file and its modified time, and the alias. Any change
to any of these opens the keystore again. **Check keystores** clears the cache and checks every
flavor from scratch. Nothing about keys is ever written to disk.
