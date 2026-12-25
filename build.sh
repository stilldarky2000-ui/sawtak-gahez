#!/usr/bin/env bash
# Reproducible debug build without Gradle: aapt2 + javac + d8 + zipalign + apksigner
set -euo pipefail
cd "$(dirname "$0")"
export JAVA_HOME="${JAVA_HOME:-$HOME/workspace/tools/jdk17}"
export PATH="$JAVA_HOME/bin:$PATH"
ANDROID_HOME="${ANDROID_HOME:-$HOME/workspace/tools/android-sdk}"
BT="$ANDROID_HOME/build-tools/34.0.0"
PLATFORM="$ANDROID_HOME/platforms/android-34/android.jar"
OUT="$HOME/workspace/your_files/sawtak-gahez"
mkdir -p build/compiled build/classes "$OUT"

"$BT/aapt2" compile --dir res -o build/compiled/res.zip
"$BT/aapt2" link -o build/base.apk -I "$PLATFORM" \
  --manifest AndroidManifest.xml \
  --min-sdk-version 26 --target-sdk-version 34 \
  --version-code 2 --version-name 0.2 \
  build/compiled/res.zip

find src -name '*.java' > build/sources.txt
"$JAVA_HOME/bin/javac" -encoding UTF-8 -source 17 -target 17 \
  -cp "$PLATFORM:libs/jump3r-core.jar" -d build/classes @build/sources.txt

"$BT/d8" --lib "$PLATFORM" --min-api 26 --output build \
  $(find build/classes -name '*.class') libs/jump3r-core.jar

cp build/base.apk build/unsigned.apk
cd build && zip -q unsigned.apk classes.dex && cd ..
"$BT/zipalign" -f 4 build/unsigned.apk build/aligned.apk

if [ ! -f debug.keystore ]; then
  "$JAVA_HOME/bin/keytool" -genkeypair -keystore debug.keystore \
    -storepass android -keypass android -alias androiddebugkey \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Android Debug,O=Sawtak,C=EG" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks debug.keystore --ks-pass pass:android \
  --key-pass pass:android --out "$OUT/sawtak-gahez-debug.apk" build/aligned.apk
echo "APK: $OUT/sawtak-gahez-debug.apk"
ls -lh "$OUT/sawtak-gahez-debug.apk"
