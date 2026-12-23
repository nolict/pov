#!/usr/bin/env bash
set -euo pipefail

SBX="${POV_SBX:-vps/abib}"
REMOTE="/home/agent/pov"
HERE="$(cd "$(dirname "$0")/.." && pwd)"

sync() {
  tar -C "$HERE" -czf - \
    --exclude=./.git \
    --exclude=./dist \
    --exclude=./.gradle \
    --exclude=./.kotlin \
    --exclude=./app/build \
    --exclude=./app/.gradle \
    --exclude=./app/src/main/jniLibs \
    --exclude=./core/target \
    --exclude=./local.properties \
    . | sbx --cloud exec "$SBX" bash -c "mkdir -p '$REMOTE' && tar -xzf - -C '$REMOTE'"
}

remote() {
  sbx --cloud exec "$SBX" bash -c "bash '$REMOTE/tools/remote.sh' $1"
}

pull_apk() {
  mkdir -p "$HERE/dist"
  sbx --cloud cp "$SBX:$REMOTE/dist/pov-browser-release.apk" "$HERE/dist/pov-browser-release.apk"
  echo "APK -> $HERE/dist/pov-browser-release.apk"
}

case "${1:-}" in
  setup)
    sync
    remote setup
    ;;
  test)
    sync
    remote test
    ;;
  build)
    sync
    remote build
    pull_apk
    if [ -d /mnt/sdcard ]; then
      cp "$HERE/dist/pov-browser-release.apk" /mnt/sdcard/pov-browser-release.apk
      echo "APK -> /mnt/sdcard/pov-browser-release.apk"
    fi
    ;;
  pull)
    pull_apk
    ;;
  *)
    echo "usage: $0 setup|test|build|pull" >&2
    exit 2
    ;;
esac
