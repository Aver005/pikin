#!/usr/bin/env bash
# Тесты и APK: build.sh [задачи Gradle]. Готовое ложится в out/.
# Нужны JDK 17, Gradle 8.14 и Android SDK 36. Пути: JAVA_HOME, GRADLE, ANDROID_HOME.
set -euo pipefail
cd "$(dirname "$0")"
export JAVA_HOME=${JAVA_HOME:-"C:/Program Files/Eclipse Adoptium/jdk-17.0.18.8-hotspot"}
export ANDROID_HOME=${ANDROID_HOME:-I:/DevCache/android-sdk}
export GRADLE_USER_HOME=${GRADLE_USER_HOME:-I:/DevCache/gradle-home}
gradle=${GRADLE:-/i/DevCache/gradle-8.14.3/bin/gradle}
mkdir -p keystore out
[ -f keystore/debug.keystore ] || "$JAVA_HOME/bin/keytool" -genkeypair -keystore keystore/debug.keystore -storepass android \
  -keypass android -alias androiddebugkey -dname "CN=Pikin" -keyalg RSA -validity 10000
[ $# -gt 0 ] || set -- :pikin:testReleaseUnitTest :app:assembleRelease
"$gradle" --console=plain -q "$@"
case "$*" in *assembleRelease*) cp app/build/outputs/apk/release/app-release.apk out/pikin.apk ;; esac
