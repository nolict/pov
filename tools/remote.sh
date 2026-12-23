#!/usr/bin/env bash
set -euo pipefail

cd /home/agent/pov

export JAVA_HOME="${JAVA_HOME:-/home/agent/jdk21}"
export ANDROID_HOME=/home/agent/Android/sdk
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export NDK=/home/agent/workspace/ndk/android-ndk-r25c
export PATH="$HOME/.cargo/bin:$JAVA_HOME/bin:$ANDROID_HOME/build-tools/37.0.0:$ANDROID_HOME/platform-tools:$PATH"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android26-clang"

ensure_rust() {
  if [ ! -x "$HOME/.cargo/bin/cargo" ]; then
    curl --proto '=https' --tlsv1.2 -sSf https://sh.rustup.rs | sh -s -- -y --profile minimal --default-toolchain stable
  fi
  rustup component add clippy rustfmt >/dev/null 2>&1 || true
  if ! rustup target list --installed | grep -qx aarch64-linux-android; then
    rustup target add aarch64-linux-android
  fi
}

case "${1:-}" in
  setup)
    ensure_rust
    rustc --version
    cargo --version
    rustup target list --installed
    ;;
  test)
    ensure_rust
    cd core
    cargo fmt -- --check
    cargo clippy --all-targets -- -D warnings
    cargo test
    ;;
  build)
    ensure_rust
    cd core
    cargo build --release --target aarch64-linux-android
    cd ..
    mkdir -p app/src/main/jniLibs/arm64-v8a
    cp core/target/aarch64-linux-android/release/libpov_core.so app/src/main/jniLibs/arm64-v8a/libpov_core.so
    keystore="${POV_KEYSTORE:-$HOME/pov-release.keystore}"
    if [ ! -f "$keystore" ]; then
      "$JAVA_HOME/bin/keytool" -genkeypair -keystore "$keystore" -alias pov -keyalg RSA -keysize 2048 -validity 10000 \
        -storepass povbrowser -keypass povbrowser -dname "CN=Pov Browser, O=Pov, C=ID" >/dev/null 2>&1
    fi
    ./gradlew :app:assembleRelease --console=plain \
      -PRELEASE_STORE_FILE="$keystore" \
      -PRELEASE_STORE_PASSWORD=povbrowser \
      -PRELEASE_KEY_ALIAS=pov \
      -PRELEASE_KEY_PASSWORD=povbrowser
    mkdir -p dist
    cp app/build/outputs/apk/release/app-release.apk dist/pov-browser-release.apk
    check="$(unzip -l dist/pov-browser-release.apk)"
    case "$check" in
      *lib/arm64-v8a/libpov_core.so*) ;;
      *) echo "libpov_core.so tidak ada di APK" >&2; exit 1 ;;
    esac
    echo "APK: /home/agent/pov/dist/pov-browser-release.apk"
    ;;
  *)
    echo "unknown command: ${1:-}" >&2
    exit 2
    ;;
esac
