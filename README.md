<p align="center"><img src="icons/scoops.png" width="96" alt="Scoops icon"></p>

# Scoops

**Build every Android flavor in one go.** Pick the release flavors, Scoops checks every keystore
first, then builds them all in a single Gradle run and copies the APK/AAB files to the folder you
choose.

For Android apps with many product flavors (for example one per country), each signed with its own
keystore. Free and open source (MIT), for Windows and macOS (Apple Silicon and Intel), as a desktop
app and a command-line tool that share the same settings.

![Scoops window](docs/img/screenshot.png)

## Download

Get the latest MSI (Windows), DMG (macOS, arm64 or x64) or CLI zip from
[GitHub Releases](https://github.com/Ravnwake/scoops/releases/latest).
Install notes: [docs/install.md](docs/install.md).

## Quick start

1. Add `scoops.properties` to your Android project root with `<flavor>.alias=<key alias>` lines.
2. Add a gitignored `keystores.properties` with `<flavor>.storeFile` and `<flavor>.password`.
3. Open the project in Scoops (or run `scoops` in it).
4. Pick flavors, click **Check only**, then **Build**.
5. Find the files in `build/queued-releases/<flavor>` (or your own output folder).

Full guide: [Your first build](docs/first-build.md).

## Docs

- [Install](docs/install.md) · [Your first build](docs/first-build.md)
- Project setup: [scoops.properties](docs/project-setup/scoops-properties.md) ·
  [Keystores](docs/project-setup/keystores.md) · [Separate keys folder](docs/project-setup/keys-folder.md) ·
  [JDK and SDK](docs/project-setup/jdk-and-sdk.md)
- [Using the app](docs/using-the-app.md) · [Output and logs](docs/output.md) · [CLI](docs/cli.md)
- [How it works](docs/how-it-works.md) · [Troubleshooting](docs/troubleshooting.md) ·
  [Updates and privacy](docs/updates-and-privacy.md)
- Maintainers: [Development](docs/development.md) · [Releasing](docs/releasing.md)

## Build from source

```sh
./gradlew test installCli   # macOS / Linux
gradlew.bat test installCli # Windows
./gradlew run               # start the app
```

See [CONTRIBUTING.md](CONTRIBUTING.md).

## License and support

MIT, see [LICENSE](LICENSE). If Scoops saves you time, you can
[toss the raven a shiny on Ko-fi](https://ko-fi.com/ravnwake).

Free code signing provided by [SignPath.io](https://about.signpath.io/), certificate by
[SignPath Foundation](https://signpath.org/).

Scoops is not related to Scoop, the Windows package manager.
