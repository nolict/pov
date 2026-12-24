<p align="center">
  <a href="README.md"><strong>English</strong></a> · <a href="README.id.md">Bahasa Indonesia</a>
</p>

<p align="center">
  <img src=".agents/logo/pov-icon.svg" width="112" alt="Pov Browser">
</p>

<h1 align="center">Pov</h1>

<p align="center">
  Lightweight Android browser with adblock, segmented downloads, and separate profiles.<br>
  Jetpack Compose UI, Chromium engine from Android System WebView, Rust core logic via JNI.
</p>

<p align="center">
  <a href="https://github.com/nolict/pov/releases/latest"><strong>Download APK</strong></a> ·
  <a href="CONTRIBUTING.md">Contributing</a> ·
  <a href="#build-it-yourself">Build it yourself</a>
</p>

## Benchmark

![Benchmark Pov](.agents/benchmark.png)

## Install

| Platform | Download |
| --- | --- |
| Android 8.0+ (arm64-v8a) | [Latest APK](https://github.com/nolict/pov/releases/latest) |

Open the downloaded APK on your device and confirm the install prompt from your browser or file manager.

## Build it yourself

Prerequisites:

- JDK 17+
- Android SDK platform 37 and build-tools 37.0.0
- Android NDK r25c
- Rust stable with the `aarch64-linux-android` target (`rustup target add aarch64-linux-android`)

```bash
# test the Rust core
cd core
cargo fmt -- --check
cargo clippy --all-targets -- -D warnings
cargo test
cd ..

# build the Rust library for arm64-v8a
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android26-clang"
cargo build --release --target aarch64-linux-android --manifest-path core/Cargo.toml
mkdir -p app/src/main/jniLibs/arm64-v8a
cp core/target/aarch64-linux-android/release/libpov_core.so app/src/main/jniLibs/arm64-v8a/libpov_core.so

# build the release APK
./gradlew :app:assembleRelease
```

The release APK lands in `app/build/outputs/apk/release/`. To sign the APK, pass `-PRELEASE_STORE_FILE`, `-PRELEASE_STORE_PASSWORD`, `-PRELEASE_KEY_ALIAS`, and `-PRELEASE_KEY_PASSWORD` to `./gradlew`.

The app targets `minSdk 26`, `targetSdk 37`, ABI `arm64-v8a`, package `com.pov.browser`.

## Contributing

Read [CONTRIBUTING.md](CONTRIBUTING.md) for the full guide. In short: fork, branch from `main`, use Conventional Commits, make sure the Rust tests and the APK build pass, then open a pull request.

## License

Pov is released under the [GNU General Public License v3.0](LICENSE).
