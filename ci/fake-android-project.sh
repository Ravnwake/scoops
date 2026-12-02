#!/usr/bin/env bash
# Creates a fake Android project for the CLI smoke test, like the one ProcessTest uses:
# gradlew (sh) and gradlew.bat print assemble<Flavor>Release task lines, plus scoops.properties,
# keystores made with keytool, keystores.properties and local.properties pointing at an empty SDK folder.
# Usage: ci/fake-android-project.sh <dir>
set -euo pipefail

dir="$1"
mkdir -p "$dir/app" "$dir/keys" "$dir/sdk"
cd "$dir"

cat > scoops.properties <<'EOF'
module=app
brandUK.alias=brand_uk
brandZA.alias=brand_za
EOF

cat > gradlew <<'EOF'
#!/bin/sh
echo "assembleBrandUKRelease - Assembles main output for brandUKRelease."
echo "assembleBrandZARelease - Assembles main output for brandZARelease."
EOF
chmod +x gradlew
printf '@echo off\r\necho assembleBrandUKRelease - Assembles main output for brandUKRelease.\r\necho assembleBrandZARelease - Assembles main output for brandZARelease.\r\n' > gradlew.bat

keytool="${JAVA_HOME:+$JAVA_HOME/bin/}keytool"
for f in uk za; do
  "$keytool" -genkeypair -keystore "keys/$f.p12" -storetype PKCS12 -alias "brand_$f" -keyalg RSA \
    -keysize 2048 -validity 3650 -storepass "smoke-$f-pass" -keypass "smoke-$f-pass" -dname "CN=Smoke $f" >/dev/null 2>&1
done
cat > keystores.properties <<'EOF'
brandUK.storeFile=../keys/uk.p12
brandUK.password=smoke-uk-pass
brandZA.storeFile=../keys/za.p12
brandZA.password=smoke-za-pass
EOF

sdk="$PWD/sdk"
if command -v cygpath >/dev/null 2>&1; then sdk="$(cygpath -m "$sdk")"; fi
echo "sdk.dir=$sdk" > local.properties
echo "Fake project at $PWD"
