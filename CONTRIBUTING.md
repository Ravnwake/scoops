# Contributing to Scoops

Thanks for helping! Scoops is a small Kotlin project: one engine, a Compose Desktop app and a CLI.

## Ground rules

- **Never** put real keystores, passwords, aliases or signing details in issues, pull requests, logs,
  screenshots or test fixtures. Tests create throwaway keystores with `keytool` in temp folders.
- Work in small steps, each with tests. Engine changes (`Config`, `Engine`, `Signing`, `Output`, ...)
  need a test in `src/test/kotlin/scoops/`.
- Windows and macOS are both first-class. Use `File`/`Path` APIs, never hard-coded `/` separators.
- If behaviour changes, update the docs (`docs/`, later `website/docs/`) and `CHANGELOG.md` in the
  same pull request.

## Build and test

You need a JDK 17 or newer to start Gradle. The build downloads JDK 17 for itself if the machine has
none (foojay toolchain resolver).

| Task | Windows | macOS / Linux |
|---|---|---|
| Run the tests | `gradlew.bat test` | `./gradlew test` |
| Run the app | `gradlew.bat run` | `./gradlew run` |
| Install the CLI | `gradlew.bat installCli` | `./gradlew installCli` |
| Try the CLI | `build\install\scoops\bin\scoops.bat --help` | `build/install/scoops/bin/scoops --help` |
| Package | `gradlew.bat packageMsi` | `./gradlew packageDmg renameDmg` |

Don't run `clean` before `test` out of habit: Gradle's up-to-date checks are reliable and it keeps
the loop fast.

### Layout preview

The app can render itself headless to a PNG, which is handy for checking layout changes:

```sh
./gradlew test --tests scoops.PreviewTest \
  -Dscoops.preview.project=/path/to/an/android/project \
  -Dscoops.preview.out=build/preview.png
```

### CLI smoke test

`ci/cli-smoke.sh` (bash, also in Git Bash on Windows) runs the installed CLI against a fake project,
as CI does.

## Code style

Kotlin official style, 4-space indents, no wildcard imports in new code. Keep user-facing messages
short and plain, and keep their wording in sync with the docs.

## Pull requests

Fill in the checklist in the template, and say which OS you tested on. CI builds and tests on
Windows, macOS Apple Silicon and macOS Intel.
