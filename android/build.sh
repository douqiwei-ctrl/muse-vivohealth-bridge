#!/usr/bin/env bash
# Build muse-vivohealth.apk with javac + aapt2 + d8 + zipalign + apksigner.
# No Gradle, no AndroidX, no third-party dependencies.
# Requires: JDK 17 (JAVA_HOME), Android platform 35 + build-tools 35 (ANDROID_HOME).
set -euo pipefail
cd "$(dirname "$0")"

JAVA_HOME="${JAVA_HOME:-$HOME/workspace/tools/jdk}"
ANDROID_HOME="${ANDROID_HOME:-$HOME/workspace/tools/android-sdk}"
BT="$ANDROID_HOME/build-tools/35.0.0"
ANDROID_JAR="$ANDROID_HOME/platforms/android-35/android.jar"
export JAVA_HOME
export PATH="$JAVA_HOME/bin:$PATH"

OUT=build
rm -rf "$OUT"
mkdir -p "$OUT/classes" "$OUT/dex"

# 1. Compile Java against android.jar (framework APIs only).
find src -name '*.java' > "$OUT/sources.txt"
javac -J-Xmx256m -source 11 -target 11 -encoding UTF-8 \
  -classpath "$ANDROID_JAR" -d "$OUT/classes" @"$OUT/sources.txt"

# 2. Dex.
"$BT/d8" --lib "$ANDROID_JAR" --min-api 28 --output "$OUT/dex" \
  $(find "$OUT/classes" -name '*.class')

# 3. Compile resources (launcher icon) and link into unsigned APK.
mkdir -p "$OUT/res"
"$BT/aapt2" compile --dir res -o "$OUT/res/compiled.zip"
"$BT/aapt2" link -o "$OUT/unsigned.apk" \
  --manifest AndroidManifest.xml \
  -I "$ANDROID_JAR" \
  -R "$OUT/res/compiled.zip" \
  --min-sdk-version 28 --target-sdk-version 35 \
  --version-code 10 --version-name 0.3.2

# 4. Add classes.dex, align, sign with a local debug key (generated once).
(cd "$OUT/dex" && zip -q ../unsigned.apk classes.dex)
"$BT/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

if [ ! -f debug.keystore ]; then
  keytool -genkeypair -keystore debug.keystore -storepass android -keypass android \
    -alias muse-debug -keyalg RSA -keysize 2048 -validity 3650 \
    -dname "CN=Muse VivoHealth Debug,O=Muse,C=CN" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks debug.keystore --ks-pass pass:android \
  --key-pass pass:android --out muse-vivohealth.apk "$OUT/aligned.apk"
"$BT/apksigner" verify --verbose --print-certs muse-vivohealth.apk
ls -l muse-vivohealth.apk
sha256sum muse-vivohealth.apk
