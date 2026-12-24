<p align="center">
  <a href="README.md">English</a> · <a href="README.id.md"><strong>Bahasa Indonesia</strong></a>
</p>

<p align="center">
  <img src=".agents/logo/pov-icon.svg" width="112" alt="Pov Browser">
</p>

<h1 align="center">Pov</h1>

<p align="center">
  Browser Android ringan dengan adblock, unduhan tersegmentasi, dan profil terpisah.<br>
  UI Jetpack Compose, engine Chromium dari Android System WebView, logika inti Rust lewat JNI.
</p>

<p align="center">
  <a href="https://github.com/nolict/pov/releases/latest"><strong>Unduh APK</strong></a> ·
  <a href="CONTRIBUTING.md">Kontribusi</a> ·
  <a href="#build-sendiri">Build sendiri</a>
</p>

## Benchmark

![Benchmark Pov](.agents/benchmark.png)

## Install

| Platform | Unduhan |
| --- | --- |
| Android 8.0+ (arm64-v8a) | [APK terbaru](https://github.com/nolict/pov/releases/latest) |

Buka APK yang sudah diunduh di perangkat lalu konfirmasi prompt pemasangan dari browser atau file manager.

## Build sendiri

Prasyarat:

- JDK 17+
- Android SDK platform 37 dan build-tools 37.0.0
- Android NDK r25c
- Rust stable dengan target `aarch64-linux-android` (`rustup target add aarch64-linux-android`)

```bash
# uji logika inti Rust
cd core
cargo fmt -- --check
cargo clippy --all-targets -- -D warnings
cargo test
cd ..

# bangun library Rust untuk arm64-v8a
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android26-clang"
cargo build --release --target aarch64-linux-android --manifest-path core/Cargo.toml
mkdir -p app/src/main/jniLibs/arm64-v8a
cp core/target/aarch64-linux-android/release/libpov_core.so app/src/main/jniLibs/arm64-v8a/libpov_core.so

# bangun APK release
./gradlew :app:assembleRelease
```

APK release ada di `app/build/outputs/apk/release/`. Untuk menandatangani APK, kirim properti `-PRELEASE_STORE_FILE`, `-PRELEASE_STORE_PASSWORD`, `-PRELEASE_KEY_ALIAS`, dan `-PRELEASE_KEY_PASSWORD` ke `./gradlew`.

Aplikasi memakai `minSdk 26`, `targetSdk 37`, ABI `arm64-v8a`, dan package `com.pov.browser`.

## Kontribusi

Panduan lengkap ada di [CONTRIBUTING.md](CONTRIBUTING.md). Singkatnya: fork, buat branch dari `main`, commit gaya Conventional Commits, pastikan test Rust dan build APK lulus, lalu buka pull request.

## Lisensi

Pov dirilis di bawah [GNU General Public License v3.0](LICENSE).
