# Security policy

Scoops handles release keystores and their passwords, so security reports are very welcome.

## Reporting a vulnerability

Please report vulnerabilities **privately** through GitHub's private vulnerability reporting:
go to the repository's **Security** tab and choose **Report a vulnerability**.
Do not open a public issue, and do not include real keystores or passwords in the report.

You will get an answer within a week. Once a fix is released, the advisory is published with credit
to you, unless you prefer otherwise.

## Supported versions

Only the latest release gets security fixes.

## What Scoops does with secrets

- It reads `keystores.properties` to check each keystore before the build. Passwords are kept in
  memory only for that run.
- It never writes passwords to its settings, logs or build records, and masks any password that
  appears in Gradle's output.
- The only network request it makes is the optional daily update check to GitHub's API.
