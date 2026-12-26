#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
tools=${BUILD_TOOLS:-${ANDROID_HOME:-}/build-tools/35.0.0}
platform=${ANDROID_JAR:-${ANDROID_HOME:-}/platforms/android-35/android.jar}
deps=${KOTLIN_DEPS:-"$PWD/.deps"}
src=../android/app/src/main
mkdir -p "$deps" out
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
fetch() {
    local path="$1/$2/$3/$2-$3.jar"
    if [[ ! -f "$deps/${path##*/}" ]]; then
        curl -fsSL --retry 3 "https://repo.maven.apache.org/maven2/$path" -o "$tmp/dep"
        mv "$tmp/dep" "$deps/${path##*/}"
    fi
}
for lib in kotlin-compiler-embeddable kotlin-stdlib kotlin-script-runtime; do
    fetch org/jetbrains/kotlin "$lib" 1.9.24
done
fetch org/jetbrains/kotlin kotlin-reflect 1.6.10
fetch org/jetbrains/intellij/deps trove4j 1.0.20200330
fetch org/jetbrains annotations 13.0
stdlib="$deps/kotlin-stdlib-1.9.24.jar"
java -cp "$deps/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect \
    -classpath "$platform:$stdlib" -jvm-target 1.8 -d "$tmp/app.jar" \
    src/*.kt "$src"/java/dev/nulldori/eamemu/{A,B,E}.kt
cp -r res "$tmp/res"
cp -r "$src"/res/{mipmap-*,xml} "$tmp/res/"
mkdir -p "$tmp/res/values"
cp "$src"/res/values/ic_launcher_background.xml "$tmp/res/values/"
cp "$src"/res/drawable/ic_launcher*.xml "$tmp/res/drawable/"
"$tools/aapt2" compile --dir "$tmp/res" -o "$tmp/res.zip"
"$tools/aapt2" link --manifest AndroidManifest.xml -I "$platform" -o "$tmp/base.apk" "$tmp/res.zip"
"$tools/d8" --min-api 24 --release --lib "$platform" --output "$tmp" "$tmp/app.jar" "$stdlib"
(cd "$tmp" && zip -q base.apk classes.dex)
"$tools/zipalign" -f 4 "$tmp/base.apk" "$tmp/aligned.apk"
if [[ -z "${KEYSTORE:-}" ]]; then
    KEYSTORE="$PWD/.deps/test.jks"
    mkdir -p .deps
    export STORE_PASS=android
    if [[ ! -f "$KEYSTORE" ]]; then
        keytool -genkeypair -keystore "$KEYSTORE" -storepass:env STORE_PASS -keypass:env STORE_PASS \
            -alias test -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=Studio Test"
    fi
fi
apk=out/eAMEMu-Studio.apk
"$tools/apksigner" sign --ks "$KEYSTORE" --ks-pass env:STORE_PASS --out "$apk" "$tmp/aligned.apk"
"$tools/apksigner" verify --verbose "$apk"
"$tools/aapt2" dump badging "$apk" | head -n 8 || true
