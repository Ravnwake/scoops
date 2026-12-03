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

## Planned

- A fastlane plugin, so a lane can call Scoops in one step and get the built file paths back.
- Release notes written where fastlane looks for them, one folder per flavor:
  `fastlane/metadata/android/<flavor>/en-US/changelogs/<versionCode>.txt`. A lane then passes
  `metadata_path: "fastlane/metadata/android/#{flavor}"` to `upload_to_play_store`.

Scoops will not upload to stores itself; that is fastlane's job.
