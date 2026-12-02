#!/usr/bin/env bash
# Smoke test of the installed CLI (build/install/scoops): --version, --help, and --list / --dry-run
# against a fake project. Run after `gradlew installCli`.
set -euo pipefail

root="$(cd "$(dirname "$0")/.." && pwd)"
if [[ "${OS:-}" == "Windows_NT" ]]; then
  scoops="$root/build/install/scoops/bin/scoops.bat"
else
  scoops="$root/build/install/scoops/bin/scoops"
fi
work="$(mktemp -d)"
project="$work/smoke-project"
export HOME="$work/home" USERPROFILE="$work/home"
mkdir -p "$HOME"

"$root/ci/fake-android-project.sh" "$project"
if command -v cygpath >/dev/null 2>&1; then project="$(cygpath -w "$project")"; fi

fail() { echo "SMOKE TEST FAILED: $*" >&2; exit 1; }

out="$("$scoops" --version)"; echo "$out"
[[ "$out" == scoops\ * ]] || fail "--version printed: $out"

"$scoops" --help | head -1 | grep -q "Usage: scoops" || fail "--help"

out="$("$scoops" --project "$project" --list 2>&1)"; echo "$out"
grep -qx "brandUK" <<<"${out//$'\r'/}" || fail "--list did not show brandUK"
grep -qx "brandZA" <<<"${out//$'\r'/}" || fail "--list did not show brandZA"

out="$("$scoops" --project "$project" --flavors brandUK,brandZA --dry-run 2>&1)"; echo "$out"
grep -q "assembleBrandZARelease" <<<"$out" || fail "--dry-run did not print the Gradle command"
grep -q "smoke-uk-pass" <<<"$out" && fail "a password was printed"

echo "CLI smoke test passed."
