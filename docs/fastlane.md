---
id: fastlane
title: Scoops and fastlane
sidebar_position: 7.5
---

# Scoops and fastlane

[fastlane](https://fastlane.tools) and Scoops do different jobs. They are meant to be used together.

| | Scoops | fastlane |
|---|---|---|
| Job | Check and build many release flavors | Automate releases: upload, metadata, screenshots |
| Before building | Opens every keystore and checks the alias, password and expiry, plus the JDK and SDK | Nothing Android-specific |
| Building | One Gradle run for all selected flavors, copies only the flavors that succeeded | Runs the Gradle tasks you list |
| Store upload | No | Yes (`upload_to_play_store`, also called `supply`) |
| How you use it | Desktop app or CLI, settings remembered per project | A `Fastfile` in Ruby, mostly in CI |

In short: **Scoops gets you checked, signed files in a folder. fastlane takes them from there.**

## When to use which

- **Only Scoops:** you build releases on your own machine and upload them yourself.
- **Only fastlane:** your app has one or two flavors and your signing setup rarely changes.
- **Both:** many flavors, each with its own keystore, and you want uploads automated. Let Scoops build,
  then let fastlane upload.

## Calling Scoops from a lane

Install the Scoops CLI so `scoops` (or `scoops.bat` on Windows) is on the `PATH`. Then, in your `Fastfile`:

```ruby
lane :release do
  # flavor => package name on Google Play
  flavors = { "brandUK" => "com.shop.uk", "brandZA" => "com.shop.za" }

  # fastlane runs lanes from the fastlane/ folder, so use absolute paths.
  project = File.expand_path("..")
  out = File.join(project, "build", "release-out")

  sh("scoops", "--project", project, "--flavors", flavors.keys.join(","), "--aab", "--output", out)

  flavors.each do |flavor, package|
    upload_to_play_store(
      package_name: package,
      aab: Dir[File.join(out, flavor, "*.aab")].first,
      track: "internal"
    )
  end
end
```

If any flavor fails a check or the build, Scoops exits with code 1 and `sh` stops the lane, so **nothing is
uploaded**. Without a `{flavor}` placeholder in the output folder, Scoops puts each flavor's files in its
own `<output>/<flavor>` subfolder, which is what the `Dir[...]` line relies on. See
[Output, build records and logs](output.md).

For keystores in CI, see [Using Scoops in CI](cli.md#using-scoops-in-ci).

## Release notes

Scoops saves release notes per flavor, in fastlane's folder layout. Where depends on `fastlane` in
[`scoops.properties`](project-setup/scoops-properties.md):

| `fastlane` | Saved as |
|---|---|
| `false` (default) | `~/.scoops/releases/<project>/<flavor>/en-US/changelogs/<versionCode>.txt` |
| `true` | `fastlane/metadata/android/<flavor>/en-US/changelogs/<versionCode>.txt` in the Android project, where fastlane reads them |

Because it is in `scoops.properties`, the choice is committed with the project, so the whole team and
CI write the notes to the same place.

- **App:** after a build, **Release notes** opens a draft for the flavors that were built. Edit it and
  save; the same text is written for each of them. The draft lists the commits since the oldest
  earlier Scoops build of those flavors (from the [build history](output.md#build-history)), else
  since the latest git tag before the current commit, else up to the last 10 commits. Merge commits
  are left out. If notes were already saved for these versions, the dialog opens with those instead.
- **CLI:** `--notes FILE` writes the file's text for each built flavor (see [Command-line tool](cli.md)).
- Google Play allows 500 characters per language. Scoops warns when the notes are longer but still
  saves them, so shorten them before uploading.
- Only `en-US` for now. A flavor without a versionCode gets no notes file.

With `fastlane=true`, pass the flavor's metadata folder to `upload_to_play_store` in the lane and let it
upload the notes:

```ruby
upload_to_play_store(
  package_name: package,
  aab: Dir[File.join(out, flavor, "*.aab")].first,
  metadata_path: File.join(project, "fastlane", "metadata", "android", flavor),
  track: "internal"
)
```

`upload_to_play_store` uploads whatever else is in that folder too (listing text, images); see its
`skip_upload_*` options if you keep other metadata there.

## Planned

- A fastlane plugin, so a lane can call Scoops in one step and get the built file paths back.

Scoops will not upload to stores itself; that is fastlane's job.
