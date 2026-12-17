#!/usr/bin/env bash
# Builds krypton.apk in Termux (arm64) without Gradle. It installs nothing.
# Override detection with: ANDROID_HOME=/path/to/sdk or ANDROID_JAR=/path/to/android.jar
set -euo pipefail
cd "$(dirname "$0")"
P=${PREFIX:-/data/data/com.termux/files/usr}
die() { echo "ERROR: $*" >&2; exit 1; }

[ "$(uname -m)" = aarch64 ] || die "arm64 Termux only"
missing=""
for c in aapt zipalign apksigner javac clang; do command -v $c >/dev/null || missing="$missing $c"; done
command -v d8 >/dev/null || command -v dx >/dev/null || missing="$missing d8"
[ -z "$missing" ] || die "missing tools:$missing   (pkg install aapt apksigner d8 openjdk-17 clang)"
for f in "$P/bin/proot" "$P/libexec/proot/loader" "$P/lib/libtalloc.so.2"; do
  [ -f "$f" ] || die "missing $f   (pkg install proot)"
done

# android.jar: newest platform up to 34 (older aapt cannot read newer ones)
AJ=${ANDROID_JAR:-}
if [ -z "$AJ" ]; then
  jars=$(find ${ANDROID_HOME:-} "$HOME" tools -maxdepth 5 -name android.jar 2>/dev/null || true)
  AJ=$(echo "$jars" | grep -E 'android-(2[4-9]|3[0-4])/' | sort -V | tail -n1 || true)
  [ -n "$AJ" ] || AJ=$(echo "$jars" | head -n1)
fi
[ -f "$AJ" ] || die "android.jar not found; run: ANDROID_JAR=/path/android.jar ./build.sh"
echo "android.jar: $AJ"

L=build/lib/arm64-v8a
rm -rf build && mkdir -p build/gen build/classes $L
cp "$P/bin/proot" $L/libproot.so
cp "$P/libexec/proot/loader" $L/libproot-loader.so
cp -L "$P/lib/libtalloc.so.2" $L/libtalloc.so
[ ! -f "$P/lib/libandroid-shmem.so" ] || cp -L "$P/lib/libandroid-shmem.so" $L/
clang -O2 -s app/jni/pty.c -o $L/libpty.so

KS=krypton.keystore
[ -f "$KS" ] || keytool -genkeypair -keystore "$KS" -storepass krypton -keypass krypton \
  -alias krypton -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Krypton, O=Justine Louise"

aapt package -f -m -J build/gen -M app/AndroidManifest.xml -S app/res -I "$AJ" \
  --min-sdk-version 24 --target-sdk-version 28 --version-code 8 --version-name 26.D.16 -F build/res.ap_
# targetSdk must stay 28: from 29 Android forbids running downloaded binaries.

javac -encoding UTF-8 --release 8 -Xlint:-options -cp "$AJ" -d build/classes \
  $(find app/src build/gen -name '*.java')
if command -v d8 >/dev/null; then
  d8 --min-api 24 --lib "$AJ" --output build $(find build/classes -name '*.class')
else
  dx --dex --min-sdk-version=24 --output=build/classes.dex build/classes
fi

cp build/res.ap_ build/unaligned.apk
(cd build && aapt add unaligned.apk classes.dex lib/arm64-v8a/*.so >/dev/null)
zipalign -f -p 4 build/unaligned.apk build/aligned.apk
apksigner sign --ks "$KS" --ks-pass pass:krypton --key-pass pass:krypton --out krypton.apk build/aligned.apk
apksigner verify krypton.apk
echo "OK -> $(pwd)/krypton.apk"
