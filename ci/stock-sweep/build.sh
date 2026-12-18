#!/usr/bin/env bash
set -euo pipefail
export PATH="$ANDROID_HOME/build-tools/37.0.0:$PATH"
jar="$ANDROID_HOME/platforms/android-36/android.jar"
src=ci/stock-sweep
mkdir -p out/classes out/dex
# BinderContainer is the pinned API parcelable. Omit only the AndroidX annotation.
sed '/^import .*androidx.annotation/d;/^@RestrictTo/d' api/provider/src/main/java/moe/shizuku/api/BinderContainer.java > out/BinderContainer.java
javac --release 17 -cp "$jar" -d out/classes "$src"/*.java out/BinderContainer.java
jar cf out/client.jar -C out/classes .
d8 --min-api 33 --lib "$jar" --output out/dex out/client.jar
aapt2 link -I "$jar" --manifest "$src/AndroidManifest.xml" -o out/unsigned.apk
(cd out/dex && zip -q ../unsigned.apk classes.dex)
zipalign -f 4 out/unsigned.apk out/aligned.apk
keytool -genkeypair -keystore out/fixture.jks -alias test -storepass android -keypass android \
    -dname CN=Fixture -keyalg RSA -validity 2
apksigner sign --ks out/fixture.jks --ks-pass pass:android --out out/client.apk out/aligned.apk
apksigner verify out/client.apk
