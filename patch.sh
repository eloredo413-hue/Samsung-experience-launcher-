#!/usr/bin/env bash
# Patches the App Cloner build of Samsung Experience Home 10.0.00.51
# (package com.sec.android.app.launches) so it can be installed as a normal
# third-party launcher on the Galaxy S9's final firmware (Android 10 / One UI 2.5).
#
# Usage: ./patch.sh <input.apk> [output.apk]
# Needs: java 11+, curl, python3. Tools are downloaded into ./tools on first run.
set -euo pipefail

IN="$(realpath "${1:?usage: $0 <input.apk> [output.apk]}")"
OUT="$(realpath -m "${2:-out/SamsungExperienceHome-10.0.00.51-android10.apk}")"
HERE="$(cd "$(dirname "$0")" && pwd)"
TOOLS="$HERE/tools"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

mkdir -p "$TOOLS" "$(dirname "$OUT")"
[ -f "$TOOLS/apktool.jar" ] || curl -fsSL -o "$TOOLS/apktool.jar" \
  https://github.com/iBotPeaches/Apktool/releases/download/v2.10.0/apktool_2.10.0.jar
[ -f "$TOOLS/uber-apk-signer.jar" ] || curl -fsSL -o "$TOOLS/uber-apk-signer.jar" \
  https://github.com/patrickfav/uber-apk-signer/releases/download/v1.3.0/uber-apk-signer-1.3.0.jar

echo "[1/5] Decoding"
java -jar "$TOOLS/apktool.jar" d -f -o "$WORK/src" "$IN" >/dev/null
D="$WORK/src"
grep -q 'package="com.sec.android.app.launches"' "$D/AndroidManifest.xml" \
  || { echo "This is not the expected App Cloner build (com.sec.android.app.launches)"; exit 1; }

echo "[2/5] Removing App Cloner / AndHook runtime hooks"
# AndHook (2018) patches ART method entry points natively; that ART layout
# changed in Android 10 and is the main reason the clone crashes on One UI 2.x.
# The launcher's own code never references these classes; they are only
# bootstrapped through the DefaultProvider entry in the manifest.
python3 -I - "$D/AndroidManifest.xml" <<'PY'
import re, sys
p = sys.argv[1]
s = open(p, encoding="utf-8").read()
n0 = len(s)
s = re.sub(r'\s*<meta-data android:name="com\.applisto\.appcloner\.[^"]*"[^>]*/>', '', s)
s = re.sub(r'\s*<(provider|receiver|activity)[^>]*android:name="com\.applisto\.appcloner\.[^"]*"[^>]*/>', '', s)
assert 'applisto' not in s, "App Cloner entries left in manifest"
open(p, "w", encoding="utf-8").write(s)
print(f"      manifest: removed {n0-len(s)} bytes of App Cloner entries")
PY
rm -rf "$D/smali_classes2/com/applisto" "$D/smali_classes2/andhook" "$D/lib"
rm -f "$D/unknown/cloneSettings.json"
# Drop now-empty lib and cloneSettings entries from apktool's bookkeeping.
python3 -I - "$D/apktool.yml" <<'PY'
import sys
p = sys.argv[1]
lines = [l for l in open(p, encoding="utf-8")
         if "cloneSettings.json" not in l and "lib/" not in l]
open(p, "w", encoding="utf-8").writelines(lines)
PY
if grep -rqE 'Lcom/applisto|Landhook' "$D"/smali*; then
  echo "Remaining references to App Cloner code; aborting"; exit 1
fi

echo "      Injecting Android 10 compatibility layer + crash reporter"
python3 -I "$HERE/compat/inject.py" "$D"

echo "[3/5] Rebuilding"
java -jar "$TOOLS/apktool.jar" b -o "$WORK/unsigned.apk" "$D" >/dev/null

echo "[4/5] Zipaligning + signing (v1/v2/v3, debug key)"
java -jar "$TOOLS/uber-apk-signer.jar" -a "$WORK/unsigned.apk" -o "$WORK/signed" >/dev/null
mv "$WORK"/signed/*.apk "$OUT"

echo "[5/5] Verifying"
java -jar "$TOOLS/uber-apk-signer.jar" -a "$OUT" --onlyVerify | grep -E 'VERIFY|signature|zipalign' | head -5 || true
echo "Done: $OUT"
