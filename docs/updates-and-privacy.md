---
id: updates-and-privacy
title: Updates and privacy
sidebar_position: 10
---

# Updates and privacy

Scoops has no auto-updater. At most once a day, in the background after it starts, the app sends
**one request** to GitHub:

```text
GET https://api.github.com/repos/Ravnwake/scoops/releases/latest
User-Agent: scoops/<version>
```

No identifiers, no analytics, nothing about your projects. If a newer version exists, a bar at the
top of the window says so and links to the download. If the request fails (offline, rate limit), it
stays silent.

**Turn it off** in About > "Check for updates automatically". **Check now** in About checks on
demand. The CLI never checks on its own; `scoops --check-update` checks once.

Nothing else leaves your machine. Keystore passwords are never stored in settings, logs or build
records, and any password that shows up in Gradle's output is masked as `****`.
