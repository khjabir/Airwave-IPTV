#!/usr/bin/env bash
# Builds the release APK, signs it, checks it and puts it in the project folder as AirwaveIPTV-<version>.apk.
#   scripts/release.sh
#
# Up to version 1.9 the app was signed with a key that had been published by mistake. Since 2.0 it has a
# new one, and carries a note signed by the old key saying "this one takes over" (the lineage). Android 9
# and later read that note: they install 2.0.1 over 1.9 as an ordinary update, and from then on refuse
# anything signed with the old key alone. Android 7 and 8 do not know such notes and go on looking at
# the old key, which is why it still signs for them.
set -euo pipefail
cd "$(dirname "$0")/.."
props=signing/signing.properties
[ -f "$props" ] || { echo "No $props: see docs/signing.properties.example"; exit 1; }
get() { grep "^$1=" "$props" | cut -d= -f2-; }
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$(grep -s '^sdk.dir=' local.properties | cut -d= -f2 || true)}}"
[ -d "$sdk/build-tools" ] || { echo "Android SDK not found: set ANDROID_HOME"; exit 1; }
tools="$sdk/build-tools/$(ls "$sdk/build-tools" | sort -V | tail -1)"
version=$(sed -n 's/.*versionName = "\(.*\)".*/\1/p' app/build.gradle.kts)

./gradlew ${GRADLE_FLAGS:-} -q :app:assembleRelease
out="AirwaveIPTV-$version.apk"
cp app/build/outputs/apk/release/app-release.apk "$out"

if [ -n "$(get lineage)" ]; then
  # The note also lists what the old key may still be trusted with. Android refuses an update unless that
  # includes "installed data" and "permission": every app declares a permission of its own through AndroidX,
  # and without the second one Android will not let the new key take it over
  # (INSTALL_FAILED_DUPLICATE_PERMISSION, which is what happened to 2.0). "Rollback" must stay off, or a file
  # signed with the old key alone could replace the app.
  note=$("$tools/apksigner" lineage --in "$(get lineage)" --print-certs -v 2>/dev/null | sed '/^Signer #2/,$d')
  may() { grep -Eq "^Has $1 capability *: $2\$" <<<"$note" || { echo "The lineage's old key should have \"$1\" set to $2: Android would refuse the update, or trust the old key too far. See 'apksigner lineage --help'."; exit 1; }; }
  may "installed data" true; may permission true; may rollback false
  # Passwords go through the environment, so they never show in a list of running programs.
  export NEW_STORE="$(get storePassword)" NEW_KEY="$(get keyPassword)" OLD_STORE="$(get original.storePassword)" OLD_KEY="$(get original.keyPassword)"
  "$tools/apksigner" sign --v4-signing-enabled false --rotation-min-sdk-version 28 --lineage "$(get lineage)" \
    --ks "$(get original.storeFile)" --ks-key-alias "$(get original.keyAlias)" --ks-pass env:OLD_STORE --key-pass env:OLD_KEY \
    --next-signer --ks "$(get storeFile)" --ks-key-alias "$(get keyAlias)" --ks-pass env:NEW_STORE --key-pass env:NEW_KEY "$out"
fi
"$tools/apksigner" verify "$out"
echo "$out"
for level in 24 28 33 36; do
  echo "  Android API $level checks: $("$tools/apksigner" verify --min-sdk-version $level --max-sdk-version $level --print-certs "$out" 2>/dev/null | sed -n 's/.*certificate DN: //p' | head -1)"
done
