#!/usr/bin/env bash
# Builds one of the apps in this repo without the Android SDK: aapt2 (from apktool),
# android.jar API 29 stubs, javac and dx. Usage: build-app.sh <app dir> <Output.apk>
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
HERE="$(cd "${1:?usage: build-app.sh <app dir> <Output.apk>}" && pwd)"
NAME="${2:?usage: build-app.sh <app dir> <Output.apk>}"
TOOLS="$ROOT/tools"
OUT="$ROOT/out"
B="$(mktemp -d)"
trap 'rm -rf "$B"' EXIT
mkdir -p "$TOOLS" "$OUT"

[ -f "$TOOLS/apktool.jar" ] || curl -fsSL -o "$TOOLS/apktool.jar" \
  https://github.com/iBotPeaches/Apktool/releases/download/v2.10.0/apktool_2.10.0.jar
[ -f "$TOOLS/uber-apk-signer.jar" ] || curl -fsSL -o "$TOOLS/uber-apk-signer.jar" \
  https://github.com/patrickfav/uber-apk-signer/releases/download/v1.3.0/uber-apk-signer-1.3.0.jar
[ -f "$TOOLS/android-29.jar" ] || curl -fsSL -o "$TOOLS/android-29.jar" \
  https://raw.githubusercontent.com/Sable/android-platforms/master/android-29/android.jar
[ -f "$TOOLS/dx.jar" ] || curl -fsSL -o "$TOOLS/dx.jar" \
  https://repo1.maven.org/maven2/com/jakewharton/android/repackaged/dalvik-dx/16.0.1/dalvik-dx-16.0.1.jar
if [ ! -x "$TOOLS/aapt2_64" ]; then
  unzip -o -q -j "$TOOLS/apktool.jar" prebuilt/linux/aapt2_64 -d "$TOOLS" && chmod +x "$TOOLS/aapt2_64"
fi
AJ="$TOOLS/android-29.jar"
# Older phones: MIN_SDK=14 TARGET_SDK=19 build-app.sh ...
MIN_SDK="${MIN_SDK:-26}"
TARGET_SDK="${TARGET_SDK:-28}"

echo "[1/4] Resources"
"$TOOLS/aapt2_64" compile --dir "$HERE/res" -o "$B/res.zip"
ASSETS=""
[ -d "$HERE/assets" ] && ASSETS="-A $HERE/assets"
"$TOOLS/aapt2_64" link -o "$B/base.apk" -I "$AJ" --manifest "$HERE/AndroidManifest.xml" $ASSETS \
  --min-sdk-version "$MIN_SDK" --target-sdk-version "$TARGET_SDK" --java "$B/gen" "$B/res.zip"

echo "[2/4] Java"
# An app can pull in other apps' sources: one directory per line in <app dir>/sources.
EXTRA=""
if [ -f "$HERE/sources" ]; then
  while read -r d; do [ -n "$d" ] && EXTRA="$EXTRA $HERE/$d"; done < "$HERE/sources"
fi
mkdir -p "$B/classes"
javac -nowarn -source 8 -target 8 -bootclasspath "$AJ" -classpath "$AJ" -d "$B/classes" \
  $(find "$HERE/src" "$B/gen" $EXTRA -name '*.java') 2>&1 | grep -v -E 'bootstrap|options|^warning|^1 warning|^3 warnings' || true
[ -n "$(find "$B/classes" -name '*.class')" ] || { echo "javac failed"; exit 1; }

echo "[3/4] Dex"
java -cp "$TOOLS/dx.jar" com.android.dx.command.Main --dex --min-sdk-version="$MIN_SDK" \
  --output="$B/classes.dex" "$B/classes"
cp "$B/base.apk" "$B/unsigned.apk"
(cd "$B" && zip -q -j unsigned.apk classes.dex)
# Native executables or libraries: <app dir>/lib/<abi>/lib*.so
[ -d "$HERE/lib" ] && (cd "$HERE" && zip -q -r "$B/unsigned.apk" lib)

echo "[4/4] Sign"
java -jar "$TOOLS/uber-apk-signer.jar" -a "$B/unsigned.apk" -o "$B/signed" >/dev/null
mv "$B"/signed/*.apk "$OUT/$NAME"
echo "Done: $OUT/$NAME"
