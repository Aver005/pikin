#!/usr/bin/env bash
# Сборка в контейнере с JDK и Android SDK: build.sh [задачи Gradle]. APK ложится в out/.
# Контейнер остаётся жить ради скорости. Убрать: docker rm -f pikin-build
set -euo pipefail
here=$(cd "$(dirname "$0")" && (pwd -W 2>/dev/null || pwd))
export MSYS_NO_PATHCONV=1
if [ -z "$(docker ps -q -f name=^pikin-build$)" ]; then
  docker rm -f pikin-build >/dev/null 2>&1 || true
  # Собираем в томе: на диске Windows Gradle в разы медленнее.
  docker run -d --name pikin-build -v "$here:/src" -v pikin_work:/work -v dashboard-mobile_gradle:/gradle \
    "${PIKIN_TOOLCHAIN:-dashboard-mobile-toolchain:local}" sleep infinity >/dev/null
fi
docker exec -e TASKS="${*:-:pikin:testReleaseUnitTest :app:assembleRelease}" pikin-build bash -euc '
  mkdir -p /src/keystore /src/out
  [ -f /src/keystore/debug.keystore ] || keytool -genkeypair -keystore /src/keystore/debug.keystore -storepass android \
    -keypass android -alias androiddebugkey -dname "CN=Pikin" -keyalg RSA -validity 10000 2>/dev/null
  rsync -a --delete --exclude build/ --exclude .gradle/ --exclude out/ /src/ /work/
  cd /work && /gradle/wrapper/dists/gradle-8.14.3-all/*/gradle-8.14.3/bin/gradle --console=plain -q $TASKS
  apk=app/build/outputs/apk/release/app-release.apk
  case "$TASKS" in *assembleRelease*) cp "$apk" /src/out/pikin.apk ;; esac'
