#!/usr/bin/env bash
# Patch a Samsung Experience-era Samsung app so it installs and runs next to the
# One UI version on a Galaxy with Android 10.
#
#   ./patch-app.sh <input.apk> <new.package.name> [output.apk] [--light]
#
# Use "-" as the package name to keep the original one (for apps that aren't
# preinstalled on the phone, like Samsung Music). --light adds only the crash
# reporter and the service start/bind guards, and leaves other calls alone.
#
# OVERLAY=<dir> copies that folder's files over the decoded app before it is
# rebuilt (for example res/xml/default_workspace.xml for a home screen layout).
#
# See compat/clone.py for what gets renamed. The crash reporter's smali in
# compat/smali-app is generated from compat/appcrash/*.java.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
TOOLS="$HERE/tools"
IN="$1"; NEWPKG="$2"
OUT="${3:-$HERE/out/$NEWPKG.apk}"
LIGHT="${4:-}"
mkdir -p "$TOOLS" "$(dirname "$OUT")"
[ -f "$TOOLS/apktool.jar" ] || curl -fsSL -o "$TOOLS/apktool.jar" \
  https://github.com/iBotPeaches/Apktool/releases/download/v2.10.0/apktool_2.10.0.jar
[ -f "$TOOLS/uber-apk-signer.jar" ] || curl -fsSL -o "$TOOLS/uber-apk-signer.jar" \
  https://github.com/patrickfav/uber-apk-signer/releases/download/v1.3.0/uber-apk-signer-1.3.0.jar

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
D="$WORK/src"
echo "[1/4] Decode"
java -jar "$TOOLS/apktool.jar" d -q -f -o "$D" "$IN" 2>&1 | grep -v "^Picked up" || true

# Our code goes into a dex of its own so the app's dex files stay under the method limit.
n=2; while [ -d "$D/smali_classes$n" ]; do n=$((n+1)); done
DEX="smali_classes$n"

echo "[2/4] Rename package, add crash reporter and Android 10 compat wrappers"
python3 -I "$HERE/compat/clone.py" "$D" "$NEWPKG" "$HERE/compat/smali-app" "$DEX"
python3 -I "$HERE/compat/inject.py" "$D" --generic "$DEX" $LIGHT
if [ -n "${OVERLAY:-}" ]; then
  cp -r "$OVERLAY"/. "$D"/
  echo "      overlay: $(find "$OVERLAY" -type f | wc -l) file(s) from $OVERLAY"
fi

echo "[3/4] Build"
# Some apps point at framework resources that are private in the stock
# android.jar ("resource android:string/X is private"). Rewrite those
# references to the @*android: form, which aapt2 accepts, and build again.
for try in 1 2 3 4 5; do
  java -jar "$TOOLS/apktool.jar" b -o "$WORK/unsigned.apk" "$D" > "$WORK/build.log" 2>&1 || true
  [ -f "$WORK/unsigned.apk" ] && break
  grep -oE "resource android:[a-z]+/[A-Za-z0-9_.]+ is private" "$WORK/build.log" | sort -u > "$WORK/private.txt" || true
  [ -s "$WORK/private.txt" ] || break
  while read -r _ ref _; do
    ref="${ref#android:}"
    echo "      private framework resource: $ref"
    grep -rlF "@android:$ref" "$D/res" | while read -r f; do
      sed -i "s#@android:$ref\([^A-Za-z0-9_.]\)#@*android:$ref\1#g" "$f"
    done
  done < "$WORK/private.txt"
done
[ -f "$WORK/unsigned.apk" ] || { grep -E "error" "$WORK/build.log" | head -5; echo "build failed"; exit 1; }

echo "[4/4] Sign"
java -jar "$TOOLS/uber-apk-signer.jar" -a "$WORK/unsigned.apk" -o "$WORK/signed" 2>&1 | grep -v "^Picked up" >/dev/null
cp "$WORK"/signed/*.apk "$OUT"
echo "Done: $OUT"
