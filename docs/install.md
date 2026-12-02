---
id: install
title: Install
sidebar_position: 2
---

# Install

Download the latest release from GitHub Releases (later: the website's download page).

| File | For |
|---|---|
| `Scoops-<version>.msi` | Windows |
| `Scoops-<version>-arm64.dmg` | macOS on Apple Silicon (M1 or newer) |
| `Scoops-<version>-x64.dmg` | macOS on Intel |
| `scoops-cli-<version>.zip` | The command-line tool, any OS with Java 17+ |
| `SHA256SUMS.txt` | Checksums of all of the above |

## Windows

Run the MSI. It installs Scoops with a Start menu entry, and newer MSIs upgrade older installs.

The MSI is signed through the SignPath Foundation (once approved). A new release can still show a
SmartScreen warning until it has built up reputation: click **More info**, then **Run anyway**.

## macOS

**Which DMG?** Apple menu > About This Mac. "Chip: Apple M…" means **arm64**; "Processor: Intel"
means **x64**. Each DMG only runs on its own chip.

Until Scoops is notarized by Apple, its builds are ad-hoc signed and macOS blocks the first start:

1. Open the DMG and drag **Scoops** to **Applications**.
2. Open Scoops once. macOS says it cannot be opened. Click **Done**.
3. Open **System Settings > Privacy & Security**, scroll down and click **Open Anyway** next to the
   message about Scoops. Confirm with your password.

Since macOS 15, the old right-click > Open shortcut no longer works for this. Once releases are
notarized, none of these steps is needed.

If macOS says Scoops "is damaged and can't be opened", run this in Terminal and try again:

```sh
xattr -cr /Applications/Scoops.app
```

## Command-line tool

Unzip `scoops-cli-<version>.zip` anywhere and add its `scoops/bin` folder to your `PATH`. It runs on
the Java found through `JAVA_HOME` or the `PATH`, version 17 or newer.

```sh
scoops --version
```

On Windows use `scoops.bat` (or just `scoops` from a Command Prompt or PowerShell with the folder on
the `PATH`).

## Verify a download

Compare the file's SHA-256 with the line in `SHA256SUMS.txt`:

```powershell
Get-FileHash .\Scoops-1.0.0.msi -Algorithm SHA256   # Windows PowerShell
```

```sh
shasum -a 256 Scoops-1.0.0-arm64.dmg                 # macOS
```
