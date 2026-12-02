---
id: releasing
title: Releasing
sidebar_position: 12
---

# Releasing (maintainers)

1. Set `version = "X.Y.Z"` in `build.gradle.kts` (numbers only: MSI accepts nothing else).
2. Move the "Unreleased" notes in `CHANGELOG.md` to a `## [X.Y.Z]` section.
3. Commit, then tag and push: `git tag vX.Y.Z && git push origin vX.Y.Z`.
4. The workflow checks that the tag matches the version, builds and signs, writes `SHA256SUMS.txt`
   and creates a **draft** release with the MSI, both DMGs, the CLI zip, the checksums and the
   CHANGELOG section as notes.
5. Check the draft and publish it. Publishing triggers `website-deploy.yml`, which calls the
   `WEBSITE_DEPLOY_HOOK` so the download page shows the new version (skipped if the secret is
   missing).

Each job summary says which signing mode was used.

## Windows signing: SignPath Foundation

Free for open-source projects. Requirements: an OSI license (MIT), a public repository, release
builds made only by this workflow, a code signing policy page on the website, and the credit line
"Free code signing provided by SignPath.io, certificate by SignPath Foundation" on the website and in
the README. The certificate names "SignPath Foundation" as the publisher.

1. Apply at [signpath.org](https://signpath.org/).
2. In SignPath, create the project with the GitHub connector and the artifact configuration from
   `packaging/signpath/artifact-configuration.xml`. It signs `Scoops.exe` inside the MSI, then the
   MSI. Check the path of `Scoops.exe` with "Upload an artifact sample" the first time.
3. In the GitHub repository settings add:
   - secret `SIGNPATH_API_TOKEN`
   - variables `SIGNPATH_ORGANIZATION_ID`, `SIGNPATH_PROJECT_SLUG`, `SIGNPATH_POLICY_SLUG` and
     optionally `SIGNPATH_ARTIFACT_CONFIGURATION_SLUG`.

**Without these**, the release gets an unsigned MSI and the job summary shows a warning.

## macOS signing and notarization

Needs an Apple Developer Program membership. Add these secrets:

| Secret | Value |
|---|---|
| `MACOS_CERTIFICATE` | The Developer ID Application certificate as a base64 `.p12` |
| `MACOS_CERTIFICATE_PASSWORD` | The `.p12` password |
| `MACOS_SIGNING_IDENTITY` | e.g. `Developer ID Application: Your Name (TEAMID)` |
| `MACOS_NOTARIZATION_APPLE_ID` | Apple ID email |
| `MACOS_NOTARIZATION_PASSWORD` | An app-specific password |
| `MACOS_NOTARIZATION_TEAM_ID` | Team ID |

With all six present, tag builds import the certificate into a temporary keychain, sign with the
hardened runtime, notarize, staple, and delete the keychain, on both the arm64 and the Intel runner.
**Without them**, the DMGs are ad-hoc signed and users follow the "Open Anyway" steps in
[Install](install.md). No code changes are needed to switch.

## Website deploy hook

In Vercel: Project > Settings > Git > Deploy Hooks, create a hook for `main`, and store its URL as the
`WEBSITE_DEPLOY_HOOK` secret.
