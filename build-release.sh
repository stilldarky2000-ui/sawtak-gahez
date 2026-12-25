#!/usr/bin/env bash
# Release build without Gradle: aapt2 + javac + d8 + zipalign + apksigner + bundletool
# Signing (optional, NEVER commit the keystore or passwords):
#   SAWTAK_KEYSTORE=/path/outside/project/release.keystore \
#   SAWTAK_KS_PASS=... SAWTAK_KEY_ALIAS=sawtak SAWTAK_KEY_PASS=... ./build-release.sh
# Without those, falls back to local debug.keystore if present (update-compatible
# with the trial installs), otherwise leaves APK/AAB unsigned.
set -euo pipefail
cd "$(dirname "$0")"
export JAVA_HOME="${JAVA_HOME:-$HOME/workspace/tools/jdk17}"
export PATH="$JAVA_HOME/bin:$PATH"
ANDROID_HOME="${ANDROID_HOME:-$HOME/workspace/tools/android-sdk}"
BT="$ANDROID_HOME/build-tools/34.0.0"
PLATFORM="$ANDROID_HOME/platforms/android-34/android.jar"
OUT="$HOME/workspace/your_files/sawtak-gahez"
VERSION_CODE=3
VERSION_NAME=1.0
mkdir -p build/compiled build/classes "$OUT"

"$BT/aapt2" compile --dir res -o build/compiled/res.zip
"$BT/aapt2" link -o build/base.apk -I "$PLATFORM" \
  --manifest AndroidManifest.xml \
  --min-sdk-version 26 --target-sdk-version 34 \
  --version-code $VERSION_CODE --version-name $VERSION_NAME \
  build/compiled/res.zip
# proto-format variant for the App Bundle module
"$BT/aapt2" link --proto-format -o build/base-proto.apk -I "$PLATFORM" \
  --manifest AndroidManifest.xml \
  --min-sdk-version 26 --target-sdk-version 34 \
  --version-code $VERSION_CODE --version-name $VERSION_NAME \
  build/compiled/res.zip

find src -name '*.java' > build/sources.txt
"$JAVA_HOME/bin/javac" -encoding UTF-8 -source 17 -target 17 \
  -cp "$PLATFORM:libs/jump3r-core.jar" -d build/classes @build/sources.txt
"$BT/d8" --lib "$PLATFORM" --min-api 26 --output build \
  $(find build/classes -name '*.class') libs/jump3r-core.jar

cp build/base.apk build/unsigned.apk
cd build && zip -q unsigned.apk classes.dex && cd ..
"$BT/zipalign" -f 4 build/unsigned.apk build/aligned.apk
cp build/aligned.apk "$OUT/sawtak-gahez-release-unsigned.apk"

# ---- App Bundle module ----
rm -rf build/module build/proto && mkdir -p build/module/dex build/proto
(cd build/proto && unzip -q ../base-proto.apk)
mkdir -p build/module/manifest
cp build/proto/AndroidManifest.xml build/module/manifest/AndroidManifest.xml
cp build/proto/resources.pb build/module/resources.pb
[ -d build/proto/res ] && cp -r build/proto/res build/module/res
cp build/classes.dex build/module/dex/classes.dex
(cd build/module && zip -qr ../base-module.zip .)
BUNDLETOOL="${BUNDLETOOL:-/tmp/bundletool.jar}"
if [ -f "$BUNDLETOOL" ]; then
  "$JAVA_HOME/bin/java" -jar "$BUNDLETOOL" build-bundle \
    --modules=build/base-module.zip \
    --output="$OUT/sawtak-gahez-release-unsigned.aab" --overwrite
else
  echo "bundletool not found at $BUNDLETOOL - AAB skipped" >&2
fi

# ---- Signing ----
KS="${SAWTAK_KEYSTORE:-}"; KSP="${SAWTAK_KS_PASS:-}"; ALIAS="${SAWTAK_KEY_ALIAS:-}"; KP="${SAWTAK_KEY_PASS:-}"
if [ -z "$KS" ] && [ -f debug.keystore ]; then
  KS=debug.keystore; KSP=android; ALIAS=androiddebugkey; KP=android
  echo "WARNING: signing with local debug.keystore (same cert as trial installs)." >&2
  echo "For sale, create your own release keystore outside the project and re-run with SAWTAK_* env vars." >&2
fi
if [ -n "$KS" ]; then
  "$BT/apksigner" sign --ks "$KS" --ks-pass "pass:$KSP" --key-pass "pass:$KP" \
    --out "$OUT/sawtak-gahez-release.apk" build/aligned.apk
  if [ -f "$OUT/sawtak-gahez-release-unsigned.aab" ]; then
    "$JAVA_HOME/bin/jarsigner" -keystore "$KS" -storepass "$KSP" -keypass "$KP" \
      -signedjar "$OUT/sawtak-gahez-release.aab" \
      "$OUT/sawtak-gahez-release-unsigned.aab" "$ALIAS"
  fi
  echo "Signed release APK/AAB in $OUT"
else
  echo "No keystore: only unsigned APK/AAB produced." >&2
fi
ls -lh "$OUT"/sawtak-gahez-release*
