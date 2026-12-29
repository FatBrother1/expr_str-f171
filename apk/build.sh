#!/usr/bin/env bash
# Build ExprStr f171 APK (Linux; needs Android SDK 36 + JDK 17+).
# Usage: ./build.sh   -> dist/ExprStr-f171-v1.0.apk
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-/opt/android-sdk}}"
BT="$SDK/build-tools/36.0.0"
PLATFORM="$SDK/platforms/android-36/android.jar"
[ -d "$SDK" ] || { echo "error: Android SDK not found at $SDK"; exit 1; }
[ -f "$PLATFORM" ] || { echo "error: missing $PLATFORM"; exit 1; }
[ -x "$BT/aapt2" ] || { echo "error: missing $BT/aapt2"; exit 1; }
echo "== SDK: $SDK"
WORK="$ROOT/build/work"
rm -rf "$WORK"
mkdir -p "$WORK/classes" "$WORK/slib" "$WORK/dex" "$WORK/apk" "$ROOT/dist"
CP="$PLATFORM"
for j in api provider aidl shared annotation; do CP="$CP:$ROOT/libs/$j.jar"; done
# javac our sources
javac -source 8 -target 8 -Xlint:-options -encoding UTF-8 \
    -classpath "$CP" -d "$WORK/classes" $(find "$ROOT/app/src" -name '*.java')
# unpack Shizuku API classes into slib for dexing
for j in api provider aidl shared annotation; do
    (cd "$WORK/slib" && unzip -oq "$ROOT/libs/$j.jar")
done
# dex
"$BT/d8" --release --lib "$PLATFORM" --min-api 31 \
    --output "$WORK/dex" $(find "$WORK/classes" "$WORK/slib" -name '*.class')
# resources + manifest
"$BT/aapt2" compile --dir "$ROOT/app/res" -o "$WORK/compiled_res.zip"
"$BT/aapt2" link -o "$WORK/base.apk" \
    --manifest "$ROOT/app/AndroidManifest.xml" \
    -I "$PLATFORM" --min-sdk-version 31 --target-sdk-version 36 \
    --version-code 1 --version-name 1.0 "$WORK/compiled_res.zip"
# assemble
cp "$WORK/base.apk" "$WORK/unsigned.apk"
cp "$WORK/dex/classes.dex" "$WORK/classes.dex"
(cd "$WORK" && zip -q -j unsigned.apk classes.dex)
cp -r "$ROOT/app/assets" "$WORK/apk/assets"
(cd "$WORK/apk" && zip -q -r ../unsigned.apk assets)
"$BT/zipalign" -f 4 "$WORK/unsigned.apk" "$WORK/aligned.apk"
# sign
KS="$ROOT/tools/keystore.jks"
if [ ! -f "$KS" ]; then
  keytool -genkeypair -keystore "$KS" -alias dwroot -keyalg RSA -keysize 2048 \
      -validity 10000 -storepass dwroot-f171 -keypass dwroot-f171 \
      -dname "CN=ExprStr f171, O=ExprStr, C=CN"
fi
"$BT/apksigner" sign --ks "$KS" --ks-key-alias dwroot \
    --ks-pass pass:dwroot-f171 --key-pass pass:dwroot-f171 \
    --out "$ROOT/dist/ExprStr-f171-v1.0.apk" "$WORK/aligned.apk"
"$BT/apksigner" verify --verbose "$ROOT/dist/ExprStr-f171-v1.0.apk" | head -8
ls -l "$ROOT/dist/ExprStr-f171-v1.0.apk"
